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
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/**
 * Security-hardened OOXML Document Metadata Engine for DOCX, XLSX, and PPTX.
 * - Prevents ZIP path traversal & oversized XML memory bombs.
 * - Inspects, edits, and strips docProps/core.xml, docProps/app.xml, and docProps/custom.xml.
 * - Preserves all document XML, styles, formatting, tables, formulas, sheets, slides & media verbatim.
 * - Transparently reports remaining document elements (e.g. inline comments/revisions) not modified.
 */
class OfficeMetadataEngine : FormatMetadataEngine {

    companion object {
        private const val MAX_ZIP_ENTRIES = 10_000
        private const val MAX_XML_PART_BYTES = 2 * 1024 * 1024 // 2 MB cap on metadata XML parts

        private const val NS_CP = "http://schemas.openxmlformats.org/package/2006/metadata/core-properties"
        private const val NS_DC = "http://purl.org/dc/elements/1.1/"
        private const val NS_DCTERMS = "http://purl.org/dc/terms/"
        private const val NS_XSI = "http://www.w3.org/2001/XMLSchema-instance"
        private const val NS_EP = "http://schemas.openxmlformats.org/officeDocument/2006/extended-properties"
    }

    override fun supports(extension: String, mimeType: String): Boolean {
        val ext = extension.lowercase()
        val mime = mimeType.lowercase()
        return ext in setOf("docx", "xlsx", "pptx") ||
            mime.contains("wordprocessingml") ||
            mime.contains("spreadsheetml") ||
            mime.contains("presentationml")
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
        val formatLabel = extension.uppercase().ifBlank { "OFFICE" }

        fields.add(MetadataField("file.name", "File Name", originalName, MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
        fields.add(MetadataField("file.format", "Document Format", "$formatLabel (OOXML)", MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
        fields.add(MetadataField("file.size", "File Size", formatFileSize(file.length()), MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))

        ZipFile(file).use { zip ->
            validateZipSafety(zip)

            val entries = zip.entries().toList()
            val entryNames = entries.map { it.name }.toSet()
            structural["entryCount"] = entries.size.toString()

            val mainPart = detectMainPart(extension, entryNames)
                ?: throw IOException("Corrupted or invalid $formatLabel archive: main document part missing.")
            structural["mainPart"] = mainPart

            // Parse docProps/core.xml
            zip.getEntry("docProps/core.xml")?.let { coreEntry ->
                val xmlBytes = readEntrySafely(zip, coreEntry)
                parseCoreXml(xmlBytes, fields)
            }

            // Parse docProps/app.xml
            zip.getEntry("docProps/app.xml")?.let { appEntry ->
                val xmlBytes = readEntrySafely(zip, appEntry)
                parseAppXml(xmlBytes, fields)
            }

            // Parse docProps/custom.xml
            zip.getEntry("docProps/custom.xml")?.let { customEntry ->
                val xmlBytes = readEntrySafely(zip, customEntry)
                parseCustomXml(xmlBytes, fields)
            }

            // Detect non-covered document history elements and report transparently
            val extraElements = mutableListOf<String>()
            if (entryNames.any { it.contains("comments", ignoreCase = true) && it.endsWith(".xml") }) {
                extraElements.add("inline comments")
            }
            if (entryNames.any { it.startsWith("word/media/") || it.startsWith("xl/media/") || it.startsWith("ppt/media/") }) {
                extraElements.add("embedded media files")
            }
            if (extraElements.isNotEmpty()) {
                warnings.add(
                    MetadataWarning(
                        title = "Document Elements Preserved",
                        message = "This document contains ${extraElements.joinToString(" and ")}. Metadata cleaning only removes package properties (core, app, custom) so document layout and content remain intact.",
                        code = "OFFICE_REMAINING_ELEMENTS"
                    )
                )
            }
        }

        return MetadataSnapshot(
            fileName = originalName,
            formatLabel = formatLabel,
            category = FileCategory.DOCUMENT,
            fileSizeBytes = file.length(),
            fields = fields,
            warnings = warnings,
            structuralSummary = structural
        )
    }

    override suspend fun edit(
        inputFile: File,
        outputFile: File,
        extension: String,
        request: MetadataEditRequest
    ) {
        rewriteOfficePackage(
            inputFile = inputFile,
            outputFile = outputFile,
            transformCore = { existingDoc ->
                val doc = existingDoc ?: createEmptyCoreDoc()
                applyCoreUpdates(doc, request.updates)
                serializeDom(doc)
            },
            transformApp = { existingDoc ->
                val doc = existingDoc ?: createEmptyAppDoc()
                applyAppUpdates(doc, request.updates)
                serializeDom(doc)
            },
            removeCustomProps = false
        )
    }

    override suspend fun remove(
        inputFile: File,
        outputFile: File,
        extension: String,
        options: RemovalOptions
    ) {
        val stripCustom = options.removeAllSupported || options.includes(RemovalCategory.EMBEDDED_BLOCKS)
        rewriteOfficePackage(
            inputFile = inputFile,
            outputFile = outputFile,
            transformCore = { existingDoc ->
                if (existingDoc == null) null
                else {
                    stripCoreProperties(existingDoc, options)
                    serializeDom(existingDoc)
                }
            },
            transformApp = { existingDoc ->
                if (existingDoc == null) null
                else {
                    stripAppProperties(existingDoc, options)
                    serializeDom(existingDoc)
                }
            },
            removeCustomProps = stripCustom
        )
    }

    override suspend fun verifyIntegrity(
        originalFile: File,
        outputFile: File,
        extension: String
    ): Boolean {
        return runCatching {
            ZipFile(outputFile).use { zip ->
                validateZipSafety(zip)
                val names = zip.entries().toList().map { it.name }.toSet()
                detectMainPart(extension, names) != null && names.contains("[Content_Types].xml")
            }
        }.getOrDefault(false)
    }

    private fun rewriteOfficePackage(
        inputFile: File,
        outputFile: File,
        transformCore: (Document?) -> ByteArray?,
        transformApp: (Document?) -> ByteArray?,
        removeCustomProps: Boolean
    ) {
        ZipFile(inputFile).use { zip ->
            validateZipSafety(zip)
            val entries = zip.entries().toList()
            val hasCore = entries.any { it.name == "docProps/core.xml" }
            val hasApp = entries.any { it.name == "docProps/app.xml" }

            val newCoreBytes = if (hasCore) {
                val doc = parseXmlSafely(readEntrySafely(zip, zip.getEntry("docProps/core.xml")))
                transformCore(doc)
            } else {
                transformCore(null)
            }

            val newAppBytes = if (hasApp) {
                val doc = parseXmlSafely(readEntrySafely(zip, zip.getEntry("docProps/app.xml")))
                transformApp(doc)
            } else {
                null
            }

            ZipOutputStream(FileOutputStream(outputFile)).use { zos ->
                for (entry in entries) {
                    val name = entry.name
                    if (removeCustomProps && name == "docProps/custom.xml") {
                        continue
                    }

                    val outEntry = ZipEntry(name)
                    zos.putNextEntry(outEntry)
                    when {
                        name == "docProps/core.xml" && newCoreBytes != null -> {
                            zos.write(newCoreBytes)
                        }
                        name == "docProps/app.xml" && newAppBytes != null -> {
                            zos.write(newAppBytes)
                        }
                        removeCustomProps && name == "[Content_Types].xml" -> {
                            val raw = String(readEntrySafely(zip, entry), StandardCharsets.UTF_8)
                            val cleaned = raw.replace(Regex("<Override[^>]*PartName=\"/docProps/custom\\.xml\"[^>]*/>"), "")
                            zos.write(cleaned.toByteArray(StandardCharsets.UTF_8))
                        }
                        removeCustomProps && name == "_rels/.rels" -> {
                            val raw = String(readEntrySafely(zip, entry), StandardCharsets.UTF_8)
                            val cleaned = raw.replace(Regex("<Relationship[^>]*Target=\"docProps/custom\\.xml\"[^>]*/>"), "")
                            zos.write(cleaned.toByteArray(StandardCharsets.UTF_8))
                        }
                        else -> {
                            // Stream every content part untouched!
                            zip.getInputStream(entry).use { input ->
                                val buf = ByteArray(32 * 1024)
                                var r: Int
                                while (input.read(buf).also { r = it } != -1) {
                                    zos.write(buf, 0, r)
                                }
                            }
                        }
                    }
                    zos.closeEntry()
                }
                zos.finish()
            }
        }
    }

    private fun parseCoreXml(bytes: ByteArray, fields: MutableList<MetadataField>) {
        val doc = parseXmlSafely(bytes) ?: return
        val root = doc.documentElement ?: return
        val children = root.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i) as? Element ?: continue
            val local = node.localName ?: node.tagName.substringAfter(':')
            val value = node.textContent?.trim().orEmpty()
            if (value.isBlank()) continue
            when (local) {
                "title" -> fields.add(MetadataField("office.title", "Title", value, MetadataGroup.BASIC, MetadataSource.EMBEDDED, editable = true, removable = true, removalCategory = RemovalCategory.COMMENTS_TEXT))
                "creator" -> fields.add(MetadataField("office.author", "Author", value, MetadataGroup.AUTHOR, MetadataSource.EMBEDDED, editable = true, removable = true, removalCategory = RemovalCategory.AUTHOR_OWNERSHIP, isSensitive = true))
                "lastModifiedBy" -> fields.add(MetadataField("office.last_modified_by", "Last Modified By", value, MetadataGroup.AUTHOR, MetadataSource.EMBEDDED, editable = true, removable = true, removalCategory = RemovalCategory.AUTHOR_OWNERSHIP, isSensitive = true))
                "subject" -> fields.add(MetadataField("office.subject", "Subject", value, MetadataGroup.BASIC, MetadataSource.EMBEDDED, editable = true, removable = true, removalCategory = RemovalCategory.COMMENTS_TEXT))
                "keywords" -> fields.add(MetadataField("office.keywords", "Keywords", value, MetadataGroup.BASIC, MetadataSource.EMBEDDED, editable = true, removable = true, removalCategory = RemovalCategory.COMMENTS_TEXT))
                "description" -> fields.add(MetadataField("office.description", "Description", value, MetadataGroup.BASIC, MetadataSource.EMBEDDED, editable = true, removable = true, removalCategory = RemovalCategory.COMMENTS_TEXT))
                "category" -> fields.add(MetadataField("office.category", "Category", value, MetadataGroup.EMBEDDED, MetadataSource.EMBEDDED, editable = true, removable = true, removalCategory = RemovalCategory.COMMENTS_TEXT, isExtended = true))
                "revision" -> fields.add(MetadataField("office.revision", "Revision Number", value, MetadataGroup.EMBEDDED, MetadataSource.EMBEDDED, removable = true, removalCategory = RemovalCategory.EMBEDDED_BLOCKS, isExtended = true))
                "created" -> fields.add(MetadataField("office.created", "Created Timestamp", value, MetadataGroup.CREATION, MetadataSource.EMBEDDED, removable = true, removalCategory = RemovalCategory.TIMESTAMPS, isSensitive = true))
                "modified" -> fields.add(MetadataField("office.modified", "Modified Timestamp", value, MetadataGroup.CREATION, MetadataSource.EMBEDDED, removable = true, removalCategory = RemovalCategory.TIMESTAMPS, isSensitive = true))
            }
        }
    }

    private fun parseAppXml(bytes: ByteArray, fields: MutableList<MetadataField>) {
        val doc = parseXmlSafely(bytes) ?: return
        val root = doc.documentElement ?: return
        val children = root.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i) as? Element ?: continue
            val local = node.localName ?: node.tagName.substringAfter(':')
            val value = node.textContent?.trim().orEmpty()
            if (value.isBlank()) continue
            when (local) {
                "Application" -> fields.add(MetadataField("office.application", "Application", value, MetadataGroup.SOFTWARE, MetadataSource.EMBEDDED, removable = true, removalCategory = RemovalCategory.SOFTWARE_ENCODER, isSensitive = true))
                "AppVersion" -> fields.add(MetadataField("office.app_version", "App Version", value, MetadataGroup.SOFTWARE, MetadataSource.EMBEDDED, removable = true, removalCategory = RemovalCategory.SOFTWARE_ENCODER, isExtended = true))
                "Company" -> fields.add(MetadataField("office.company", "Company", value, MetadataGroup.AUTHOR, MetadataSource.EMBEDDED, editable = true, removable = true, removalCategory = RemovalCategory.AUTHOR_OWNERSHIP, isSensitive = true))
                "Manager" -> fields.add(MetadataField("office.manager", "Manager", value, MetadataGroup.AUTHOR, MetadataSource.EMBEDDED, editable = true, removable = true, removalCategory = RemovalCategory.AUTHOR_OWNERSHIP, isSensitive = true))
                "Template" -> fields.add(MetadataField("office.template", "Template", value, MetadataGroup.SOFTWARE, MetadataSource.EMBEDDED, removable = true, removalCategory = RemovalCategory.SOFTWARE_ENCODER, isExtended = true))
                "TotalTime" -> fields.add(MetadataField("office.total_time", "Total Editing Time (min)", value, MetadataGroup.CREATION, MetadataSource.EMBEDDED, removable = true, removalCategory = RemovalCategory.TIMESTAMPS, isExtended = true))
                "Pages", "Slides", "Words", "Characters" -> fields.add(MetadataField("tech.office_${local.lowercase()}", local, value, MetadataGroup.TECHNICAL, MetadataSource.DERIVED, isExtended = true))
            }
        }
    }

    private fun parseCustomXml(bytes: ByteArray, fields: MutableList<MetadataField>) {
        val doc = parseXmlSafely(bytes) ?: return
        val root = doc.documentElement ?: return
        val children = root.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i) as? Element ?: continue
            val propName = node.getAttribute("name").takeIf { it.isNotBlank() } ?: continue
            val value = node.textContent?.trim().orEmpty()
            if (value.isNotBlank()) {
                fields.add(
                    MetadataField(
                        key = "office.custom.$propName",
                        label = "Custom: $propName",
                        value = value,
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

    private fun applyCoreUpdates(doc: Document, updates: Map<String, String>) {
        val mapping = mapOf(
            "office.title" to Triple(NS_DC, "dc:title", "title"),
            "office.author" to Triple(NS_DC, "dc:creator", "creator"),
            "office.last_modified_by" to Triple(NS_CP, "cp:lastModifiedBy", "lastModifiedBy"),
            "office.subject" to Triple(NS_DC, "dc:subject", "subject"),
            "office.keywords" to Triple(NS_CP, "cp:keywords", "keywords"),
            "office.description" to Triple(NS_DC, "dc:description", "description"),
            "office.category" to Triple(NS_CP, "cp:category", "category")
        )
        for ((key, rawVal) in updates) {
            val spec = mapping[key] ?: continue
            setOrRemoveChildElement(doc, spec.first, spec.second, spec.third, rawVal.trim())
        }
    }

    private fun applyAppUpdates(doc: Document, updates: Map<String, String>) {
        val mapping = mapOf(
            "office.company" to "Company",
            "office.manager" to "Manager"
        )
        for ((key, rawVal) in updates) {
            val localName = mapping[key] ?: continue
            setOrRemoveChildElement(doc, NS_EP, localName, localName, rawVal.trim())
        }
    }

    private fun stripCoreProperties(doc: Document, options: RemovalOptions) {
        val toStrip = mutableSetOf<String>()
        if (options.removeAllSupported || options.includes(RemovalCategory.COMMENTS_TEXT)) {
            toStrip.addAll(listOf("title", "subject", "keywords", "description", "category"))
        }
        if (options.removeAllSupported || options.includes(RemovalCategory.AUTHOR_OWNERSHIP)) {
            toStrip.addAll(listOf("creator", "lastModifiedBy"))
        }
        if (options.removeAllSupported || options.includes(RemovalCategory.TIMESTAMPS)) {
            toStrip.addAll(listOf("created", "modified", "lastPrinted"))
        }
        if (options.removeAllSupported || options.includes(RemovalCategory.EMBEDDED_BLOCKS)) {
            toStrip.addAll(listOf("revision", "contentStatus", "identifier"))
        }
        removeMatchingChildren(doc, toStrip)
    }

    private fun stripAppProperties(doc: Document, options: RemovalOptions) {
        val toStrip = mutableSetOf<String>()
        if (options.removeAllSupported || options.includes(RemovalCategory.SOFTWARE_ENCODER)) {
            toStrip.addAll(listOf("Application", "AppVersion", "Template"))
        }
        if (options.removeAllSupported || options.includes(RemovalCategory.AUTHOR_OWNERSHIP)) {
            toStrip.addAll(listOf("Company", "Manager"))
        }
        if (options.removeAllSupported || options.includes(RemovalCategory.TIMESTAMPS)) {
            toStrip.add("TotalTime")
        }
        removeMatchingChildren(doc, toStrip)
    }

    private fun setOrRemoveChildElement(
        doc: Document,
        ns: String,
        qualifiedName: String,
        localName: String,
        value: String
    ) {
        val root = doc.documentElement
        var existing: Element? = null
        val children = root.childNodes
        for (i in 0 until children.length) {
            val el = children.item(i) as? Element ?: continue
            val ln = el.localName ?: el.tagName.substringAfter(':')
            if (ln == localName) {
                existing = el
                break
            }
        }
        if (value.isEmpty()) {
            if (existing != null) root.removeChild(existing)
        } else {
            if (existing != null) {
                existing.textContent = value
            } else {
                val created = doc.createElementNS(ns, qualifiedName)
                created.textContent = value
                root.appendChild(created)
            }
        }
    }

    private fun removeMatchingChildren(doc: Document, localNames: Set<String>) {
        val root = doc.documentElement ?: return
        val toRemove = mutableListOf<Element>()
        val children = root.childNodes
        for (i in 0 until children.length) {
            val el = children.item(i) as? Element ?: continue
            val ln = el.localName ?: el.tagName.substringAfter(':')
            if (ln in localNames) toRemove.add(el)
        }
        toRemove.forEach { root.removeChild(it) }
    }

    private fun createEmptyCoreDoc(): Document {
        val builder = newSecureDomBuilder()
        val xml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<cp:coreProperties xmlns:cp="$NS_CP" xmlns:dc="$NS_DC" xmlns:dcterms="$NS_DCTERMS" xmlns:xsi="$NS_XSI"/>"""
        return builder.parse(ByteArrayInputStream(xml.toByteArray(StandardCharsets.UTF_8)))
    }

    private fun createEmptyAppDoc(): Document {
        val builder = newSecureDomBuilder()
        val xml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Properties xmlns="$NS_EP"/>"""
        return builder.parse(ByteArrayInputStream(xml.toByteArray(StandardCharsets.UTF_8)))
    }

    private fun parseXmlSafely(bytes: ByteArray): Document? {
        return runCatching {
            newSecureDomBuilder().parse(ByteArrayInputStream(bytes))
        }.getOrNull()
    }

    private fun newSecureDomBuilder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        isExpandEntityReferences = false
    }.newDocumentBuilder()

    private fun serializeDom(doc: Document): ByteArray {
        val tf = TransformerFactory.newInstance()
        val transformer = tf.newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty(OutputKeys.STANDALONE, "yes")
        }
        val baos = ByteArrayOutputStream()
        transformer.transform(DOMSource(doc), StreamResult(baos))
        return baos.toByteArray()
    }

    private fun validateZipSafety(zip: ZipFile) {
        var count = 0
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            count++
            if (count > MAX_ZIP_ENTRIES) {
                throw IOException("Archive exceeds safe entry limit.")
            }
            val name = e.name
            if (name.startsWith("/") || name.startsWith("\\") || name.contains("..")) {
                throw SecurityException("Rejected unsafe archive entry path: $name")
            }
        }
    }

    private fun readEntrySafely(zip: ZipFile, entry: ZipEntry): ByteArray {
        val baos = ByteArrayOutputStream()
        zip.getInputStream(entry).use { input ->
            val buf = ByteArray(8192)
            var total = 0
            var r: Int
            while (input.read(buf).also { r = it } != -1) {
                total += r
                if (total > MAX_XML_PART_BYTES) {
                    throw IOException("Metadata XML part exceeds safe memory limit.")
                }
                baos.write(buf, 0, r)
            }
        }
        return baos.toByteArray()
    }

    private fun detectMainPart(extension: String, entryNames: Set<String>): String? {
        val expected = when (extension.lowercase()) {
            "docx" -> "word/document.xml"
            "xlsx" -> "xl/workbook.xml"
            "pptx" -> "ppt/presentation.xml"
            else -> null
        }
        if (expected != null && expected in entryNames) return expected
        return listOf("word/document.xml", "xl/workbook.xml", "ppt/presentation.xml").firstOrNull { it in entryNames }
    }
}
