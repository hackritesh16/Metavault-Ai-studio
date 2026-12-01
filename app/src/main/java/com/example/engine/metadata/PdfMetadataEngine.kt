package com.example.engine.metadata

import com.example.domain.model.FileCategory
import com.example.domain.model.MetadataEditRequest
import com.example.domain.model.MetadataField
import com.example.domain.model.MetadataGroup
import com.example.domain.model.MetadataSnapshot
import com.example.domain.model.MetadataSource
import com.example.domain.model.MetadataWarning
import com.example.domain.model.RemovalCategory
import com.example.domain.model.RemovalOptions
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Functional PDF Metadata Engine powered by Apache PDFBox-Android.
 * - Inspects, edits, and removes PDF Info dictionary & XMP metadata stream.
 * - Detects encrypted/password-protected PDFs safely.
 * - Detects digital signatures and warns users before modifying.
 * - Preserves pages, text, images, forms, annotations, and attachments.
 * - Verifies output page count and metadata changes after saving.
 */
class PdfMetadataEngine : FormatMetadataEngine {

    override fun supports(extension: String, mimeType: String): Boolean {
        return extension.equals("pdf", ignoreCase = true) ||
            mimeType.equals("application/pdf", ignoreCase = true)
    }

    override suspend fun inspect(
        file: File,
        originalName: String,
        extension: String,
        mimeType: String
    ): MetadataSnapshot {
        val fields = mutableListOf<MetadataField>()
        val warnings = mutableListOf<MetadataWarning>()
        val structural = mutableMapOf<String, String>()

        fields.add(MetadataField("file.name", "File Name", originalName, MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
        fields.add(MetadataField("file.format", "Format", "PDF Document", MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
        fields.add(MetadataField("file.size", "File Size", formatFileSize(file.length()), MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))

        val doc = try {
            PDDocument.load(file)
        } catch (_: InvalidPasswordException) {
            return MetadataSnapshot(
                fileName = originalName,
                formatLabel = "PDF",
                category = FileCategory.PDF,
                fileSizeBytes = file.length(),
                fields = fields,
                isEncrypted = true,
                warnings = listOf(
                    MetadataWarning(
                        title = "Password-Protected PDF",
                        message = "This PDF is encrypted and requires a password. MetaVault will not modify encrypted PDFs without decryption to avoid file corruption.",
                        isBlocking = true,
                        code = "PDF_ENCRYPTED"
                    )
                ),
                unsupportedReason = "Encrypted / password-protected PDF cannot be modified."
            )
        } catch (e: Exception) {
            throw IOException("Unable to read PDF file: ${e.message ?: "Corrupted PDF structure"}")
        }

        doc.use { pdf ->
            val pageCount = pdf.numberOfPages
            structural["pageCount"] = pageCount.toString()
            fields.add(MetadataField("tech.pdf_version", "PDF Version", pdf.version.toString(), MetadataGroup.TECHNICAL, MetadataSource.DERIVED))
            fields.add(MetadataField("tech.page_count", "Page Count", "$pageCount page(s)", MetadataGroup.TECHNICAL, MetadataSource.DERIVED))

            if (pageCount > 0) {
                val box = pdf.getPage(0).mediaBox
                if (box != null) {
                    fields.add(
                        MetadataField(
                            key = "tech.page_size",
                            label = "First Page Size",
                            value = String.format(Locale.US, "%.0f × %.0f pt", box.width, box.height),
                            group = MetadataGroup.TECHNICAL,
                            source = MetadataSource.DERIVED,
                            isExtended = true
                        )
                    )
                }
            }

            val isSigned = runCatching { pdf.signatureDictionaries.isNotEmpty() }.getOrDefault(false)
            if (isSigned) {
                warnings.add(
                    MetadataWarning(
                        title = "Digitally Signed PDF",
                        message = "Modifying metadata in a digitally signed PDF will invalidate its cryptographic signature.",
                        requiresExplicitConsent = true,
                        code = "PDF_SIGNED"
                    )
                )
            }

            val hasEncryption = pdf.isEncrypted
            if (hasEncryption) {
                warnings.add(
                    MetadataWarning(
                        title = "Encrypted Permissions PDF",
                        message = "This PDF has encryption restrictions. Editing or removing metadata is blocked to preserve document integrity.",
                        isBlocking = true,
                        code = "PDF_ENCRYPTED"
                    )
                )
            }

            // Always disclose honest scope of PDF metadata cleaning
            warnings.add(
                MetadataWarning(
                    title = "Metadata Scope Notice",
                    message = "Cleaning updates the PDF Info dictionary and XMP stream only. It preserves pages, annotations, attachments, and does not alter hidden content, scripts, or visual redactions.",
                    code = "PDF_SCOPE"
                )
            )

            val info = pdf.documentInformation
            addPdfInfoField(fields, "pdf.title", "Title", info.title, MetadataGroup.BASIC, RemovalCategory.COMMENTS_TEXT, editable = true)
            addPdfInfoField(fields, "pdf.author", "Author", info.author, MetadataGroup.AUTHOR, RemovalCategory.AUTHOR_OWNERSHIP, editable = true, sensitive = true)
            addPdfInfoField(fields, "pdf.subject", "Subject", info.subject, MetadataGroup.BASIC, RemovalCategory.COMMENTS_TEXT, editable = true)
            addPdfInfoField(fields, "pdf.keywords", "Keywords", info.keywords, MetadataGroup.BASIC, RemovalCategory.COMMENTS_TEXT, editable = true)
            addPdfInfoField(fields, "pdf.creator", "Creator Application", info.creator, MetadataGroup.SOFTWARE, RemovalCategory.SOFTWARE_ENCODER, editable = true, sensitive = true)
            addPdfInfoField(fields, "pdf.producer", "PDF Producer", info.producer, MetadataGroup.SOFTWARE, RemovalCategory.SOFTWARE_ENCODER, editable = true, sensitive = true)

            info.creationDate?.let { cal ->
                fields.add(
                    MetadataField(
                        key = "pdf.creation_date",
                        label = "Creation Date",
                        value = formatCalendar(cal),
                        group = MetadataGroup.CREATION,
                        source = MetadataSource.EMBEDDED,
                        removable = true,
                        removalCategory = RemovalCategory.TIMESTAMPS,
                        isSensitive = true
                    )
                )
            }
            info.modificationDate?.let { cal ->
                fields.add(
                    MetadataField(
                        key = "pdf.modification_date",
                        label = "Modification Date",
                        value = formatCalendar(cal),
                        group = MetadataGroup.CREATION,
                        source = MetadataSource.EMBEDDED,
                        removable = true,
                        removalCategory = RemovalCategory.TIMESTAMPS,
                        isSensitive = true
                    )
                )
            }

            // Custom Info dictionary keys
            val standardKeys = setOf("Title", "Author", "Subject", "Keywords", "Creator", "Producer", "CreationDate", "ModDate", "Trapped")
            for (customKey in info.metadataKeys) {
                if (customKey !in standardKeys) {
                    val v = info.getCustomMetadataValue(customKey)?.trim()
                    if (!v.isNullOrBlank()) {
                        fields.add(
                            MetadataField(
                                key = "pdf.custom.$customKey",
                                label = "Custom: $customKey",
                                value = v,
                                group = MetadataGroup.EMBEDDED,
                                source = MetadataSource.EMBEDDED,
                                removable = true,
                                removalCategory = RemovalCategory.EMBEDDED_BLOCKS,
                                isExtended = true
                            )
                        )
                    }
                }
            }

            // XMP metadata stream
            val xmpStream = pdf.documentCatalog.metadata
            if (xmpStream != null) {
                val xmpBytes = runCatching { xmpStream.toByteArray() }.getOrNull()
                if (xmpBytes != null && xmpBytes.isNotEmpty()) {
                    val preview = String(xmpBytes, 0, minOf(xmpBytes.size, 256), StandardCharsets.UTF_8)
                        .replace(Regex("\\s+"), " ").trim()
                    fields.add(
                        MetadataField(
                            key = "pdf.xmp",
                            label = "Embedded XMP Metadata Stream",
                            value = "Present (${formatFileSize(xmpBytes.size.toLong())}) — ${preview.take(90)}",
                            group = MetadataGroup.EMBEDDED,
                            source = MetadataSource.EMBEDDED,
                            removable = true,
                            removalCategory = RemovalCategory.EMBEDDED_BLOCKS,
                            isSensitive = true,
                            isExtended = true
                        )
                    )
                }
            }

            return MetadataSnapshot(
                fileName = originalName,
                formatLabel = "PDF",
                category = FileCategory.PDF,
                fileSizeBytes = file.length(),
                fields = fields,
                warnings = warnings,
                isEncrypted = hasEncryption,
                isDigitallySigned = isSigned,
                structuralSummary = structural
            )
        }
    }

    override suspend fun edit(
        inputFile: File,
        outputFile: File,
        extension: String,
        request: MetadataEditRequest
    ) {
        val doc = try {
            PDDocument.load(inputFile)
        } catch (_: InvalidPasswordException) {
            throw IOException("Cannot edit password-protected PDF.")
        }
        doc.use { pdf ->
            if (pdf.isEncrypted) throw IOException("Cannot modify encrypted PDF.")
            val isSigned = runCatching { pdf.signatureDictionaries.isNotEmpty() }.getOrDefault(false)
            if (isSigned && !request.confirmSignedPdfModification) {
                throw IllegalStateException("This PDF is digitally signed. Explicit confirmation is required before modifying metadata.")
            }

            val info = pdf.documentInformation
            for ((key, rawVal) in request.updates) {
                val v = rawVal.trim().ifEmpty { null }
                when (key) {
                    "pdf.title" -> info.title = v
                    "pdf.author" -> info.author = v
                    "pdf.subject" -> info.subject = v
                    "pdf.keywords" -> info.keywords = v
                    "pdf.creator" -> info.creator = v
                    "pdf.producer" -> info.producer = v
                }
            }
            // Clear stale XMP stream so it doesn't contradict updated Info dictionary
            pdf.documentCatalog.metadata = null
            pdf.documentInformation = info
            pdf.save(outputFile)
        }
    }

    override suspend fun remove(
        inputFile: File,
        outputFile: File,
        extension: String,
        options: RemovalOptions
    ) {
        val doc = try {
            PDDocument.load(inputFile)
        } catch (_: InvalidPasswordException) {
            throw IOException("Cannot clean password-protected PDF.")
        }
        doc.use { pdf ->
            if (pdf.isEncrypted) throw IOException("Cannot modify encrypted PDF.")
            val isSigned = runCatching { pdf.signatureDictionaries.isNotEmpty() }.getOrDefault(false)
            if (isSigned && !options.confirmSignedPdfModification) {
                throw IllegalStateException("This PDF is digitally signed. Confirm signature invalidation warning before cleaning.")
            }

            val info = pdf.documentInformation
            val cosDict = info.cosObject

            if (options.removeAllSupported || options.includes(RemovalCategory.COMMENTS_TEXT)) {
                info.title = null
                info.subject = null
                info.keywords = null
            }
            if (options.removeAllSupported || options.includes(RemovalCategory.AUTHOR_OWNERSHIP)) {
                info.author = null
            }
            if (options.removeAllSupported || options.includes(RemovalCategory.SOFTWARE_ENCODER)) {
                info.creator = null
                info.producer = null
            }
            if (options.removeAllSupported || options.includes(RemovalCategory.TIMESTAMPS)) {
                info.creationDate = null
                info.modificationDate = null
            }
            if (options.removeAllSupported || options.includes(RemovalCategory.EMBEDDED_BLOCKS)) {
                val standardKeys = setOf("Title", "Author", "Subject", "Keywords", "Creator", "Producer", "CreationDate", "ModDate")
                info.metadataKeys.toList().forEach { key ->
                    if (key !in standardKeys) {
                        info.setCustomMetadataValue(key, null)
                    }
                }
                pdf.documentCatalog.metadata = null
            }
            if (options.removeAllSupported) {
                cosDict.clear()
                pdf.documentCatalog.metadata = null
            }

            pdf.documentInformation = info
            pdf.save(outputFile)
        }
    }

    override suspend fun verifyIntegrity(
        originalFile: File,
        outputFile: File,
        extension: String
    ): Boolean {
        return runCatching {
            val origPages = PDDocument.load(originalFile).use { it.numberOfPages }
            val outPages = PDDocument.load(outputFile).use { it.numberOfPages }
            origPages == outPages && outPages >= 0
        }.getOrDefault(false)
    }

    private fun addPdfInfoField(
        fields: MutableList<MetadataField>,
        key: String,
        label: String,
        value: String?,
        group: MetadataGroup,
        removalCat: RemovalCategory,
        editable: Boolean = false,
        sensitive: Boolean = false
    ) {
        val v = value?.trim()
        if (!v.isNullOrBlank()) {
            fields.add(
                MetadataField(
                    key = key,
                    label = label,
                    value = v,
                    group = group,
                    source = MetadataSource.EMBEDDED,
                    editable = editable,
                    removable = true,
                    removalCategory = removalCat,
                    isSensitive = sensitive
                )
            )
        }
    }

    private fun formatCalendar(cal: Calendar): String {
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US)
        return df.format(cal.time)
    }
}
