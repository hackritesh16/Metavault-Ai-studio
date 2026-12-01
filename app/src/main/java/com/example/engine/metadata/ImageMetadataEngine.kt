package com.example.engine.metadata

import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import com.example.domain.model.FileCategory
import com.example.domain.model.MetadataEditRequest
import com.example.domain.model.MetadataField
import com.example.domain.model.MetadataGroup
import com.example.domain.model.MetadataSnapshot
import com.example.domain.model.MetadataSource
import com.example.domain.model.MetadataWarning
import com.example.domain.model.RemovalCategory
import com.example.domain.model.RemovalOptions
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.Inflater

/**
 * Lossless binary-level Image Metadata Engine supporting JPEG, PNG, and WebP.
 * - JPEG: EXIF, GPS, XMP, IPTC (APP13), COM comments, embedded thumbnail, C2PA (APP11 JUMBF).
 * - PNG: tEXt, zTXt, iTXt (including XMP), eXIf, tIME, C2PA (caBX), preserving IHDR/IDAT/alpha.
 * - WebP: RIFF EXIF, XMP, C2PA chunks with exact VP8X flag synchronization and zero pixel recompression.
 */
class ImageMetadataEngine : FormatMetadataEngine {

    override fun supports(extension: String, mimeType: String): Boolean {
        val ext = extension.lowercase()
        val mime = mimeType.lowercase()
        return ext in setOf("jpg", "jpeg", "png", "webp") ||
            mime in setOf("image/jpeg", "image/png", "image/webp")
    }

    private fun detectImageFormat(file: File, extension: String): String {
        val header = ByteArray(12)
        FileInputStream(file).use { it.read(header) }
        if (header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte()) return "jpg"
        if (header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
        ) return "png"
        if (String(header, 0, 4, StandardCharsets.US_ASCII) == "RIFF" &&
            String(header, 8, 4, StandardCharsets.US_ASCII) == "WEBP"
        ) return "webp"
        return when (extension.lowercase()) {
            "jpeg" -> "jpg"
            else -> extension.lowercase()
        }
    }

    override suspend fun inspect(
        file: File,
        originalName: String,
        extension: String,
        mimeType: String
    ): MetadataSnapshot {
        val format = detectImageFormat(file, extension)
        return when (format) {
            "jpg" -> inspectJpeg(file, originalName)
            "png" -> inspectPng(file, originalName)
            "webp" -> inspectWebp(file, originalName)
            else -> throw IOException("Corrupted or unrecognized image header for $originalName.")
        }
    }

    override suspend fun edit(
        inputFile: File,
        outputFile: File,
        extension: String,
        request: MetadataEditRequest
    ) {
        val format = detectImageFormat(inputFile, extension)
        when (format) {
            "jpg" -> editJpeg(inputFile, outputFile, request)
            "png" -> editPng(inputFile, outputFile, request)
            "webp" -> editWebp(inputFile, outputFile, request)
            else -> throw UnsupportedOperationException("Editing not supported for image format .$format")
        }
    }

    override suspend fun remove(
        inputFile: File,
        outputFile: File,
        extension: String,
        options: RemovalOptions
    ) {
        val format = detectImageFormat(inputFile, extension)
        when (format) {
            "jpg" -> removeJpeg(inputFile, outputFile, options)
            "png" -> removePng(inputFile, outputFile, options)
            "webp" -> removeWebp(inputFile, outputFile, options)
            else -> throw UnsupportedOperationException("Metadata removal not supported for image format .$format")
        }
    }

    override suspend fun verifyIntegrity(
        originalFile: File,
        outputFile: File,
        extension: String
    ): Boolean {
        if (!outputFile.exists() || outputFile.length() < 12) return false
        val format = detectImageFormat(outputFile, extension)
        val headerValid = when (format) {
            "jpg" -> hasValidJpegMarkers(outputFile)
            "png" -> hasValidPngStructure(outputFile)
            "webp" -> hasValidWebpStructure(outputFile)
            else -> false
        }
        if (!headerValid) return false

        // Also check Android BitmapFactory bounds when runtime decoder is available (graceful on JVM)
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(outputFile.absolutePath, opts) }
        if (opts.outWidth > 0 && opts.outHeight > 0) {
            val origOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            runCatching { BitmapFactory.decodeFile(originalFile.absolutePath, origOpts) }
            if (origOpts.outWidth > 0 && origOpts.outHeight > 0) {
                return (opts.outWidth == origOpts.outWidth && opts.outHeight == origOpts.outHeight) ||
                    (opts.outWidth == origOpts.outHeight && opts.outHeight == origOpts.outWidth)
            }
        }
        return true
    }

    // ==================== JPEG ====================

    private fun inspectJpeg(file: File, originalName: String): MetadataSnapshot {
        val fields = mutableListOf<MetadataField>()
        val warnings = mutableListOf<MetadataWarning>()
        val structural = mutableMapOf<String, String>()

        addBasicFileFields(fields, originalName, file.length(), "JPEG Image")

        // Technical dimensions
        val dims = readJpegDimensions(file)
        if (dims != null) {
            structural["dimensions"] = "${dims.first}x${dims.second}"
            fields.add(
                MetadataField(
                    key = "tech.dimensions",
                    label = "Dimensions",
                    value = "${dims.first} × ${dims.second} px",
                    group = MetadataGroup.TECHNICAL,
                    source = MetadataSource.DERIVED
                )
            )
        }

        // EXIF extraction via AndroidX ExifInterface
        val exif = runCatching { ExifInterface(file.absolutePath) }.getOrNull()
        if (exif != null) {
            extractExifFields(exif, fields)
        }

        // Raw JPEG segment scan for XMP, IPTC, COM, C2PA (APP11 JUMBF)
        var hasC2pa = false
        scanJpegSegments(file) { marker, payload ->
            when (marker) {
                0xFE -> { // COM
                    val comment = String(payload, StandardCharsets.UTF_8).trim('\u0000', ' ', '\n', '\r')
                    if (comment.isNotBlank()) {
                        fields.add(
                            MetadataField(
                                key = "jpeg.comment",
                                label = "JPEG Comment (COM)",
                                value = comment,
                                group = MetadataGroup.EMBEDDED,
                                source = MetadataSource.EMBEDDED,
                                editable = true,
                                removable = true,
                                removalCategory = RemovalCategory.COMMENTS_TEXT
                            )
                        )
                    }
                }
                0xE1 -> { // APP1 (XMP)
                    val xmpPrefix = "http://ns.adobe.com/xap/1.0/\u0000"
                    if (payload.size > xmpPrefix.length &&
                        String(payload, 0, xmpPrefix.length, StandardCharsets.ISO_8859_1) == xmpPrefix
                    ) {
                        val xml = String(payload, xmpPrefix.length, payload.size - xmpPrefix.length, StandardCharsets.UTF_8)
                        parseXmpXml(xml, fields)
                    }
                }
                0xED -> { // APP13 (IPTC / Photoshop 8BIM)
                    val psPrefix = "Photoshop 3.0\u0000"
                    if (payload.size > psPrefix.length &&
                        String(payload, 0, psPrefix.length, StandardCharsets.ISO_8859_1) == psPrefix
                    ) {
                        parseIptc8Bim(payload, psPrefix.length, fields)
                    }
                }
                0xEB -> { // APP11 (JUMBF / C2PA)
                    val payloadAscii = String(payload, 0, minOf(payload.size, 256), StandardCharsets.ISO_8859_1)
                    if (payloadAscii.contains("c2pa", ignoreCase = true) ||
                        payloadAscii.contains("jumb", ignoreCase = true)
                    ) {
                        hasC2pa = true
                    }
                }
            }
        }

        if (hasC2pa) {
            fields.add(
                MetadataField(
                    key = "provenance.c2pa",
                    label = "C2PA Content Credentials",
                    value = "Present (APP11 JUMBF provenance manifest)",
                    group = MetadataGroup.ADVANCED,
                    source = MetadataSource.EMBEDDED,
                    editable = false,
                    removable = true,
                    removalCategory = RemovalCategory.PROVENANCE_C2PA,
                    isSensitive = false,
                    isExtended = true
                )
            )
            warnings.add(
                MetadataWarning(
                    title = "C2PA Provenance Detected",
                    message = "This image contains Content Credentials (C2PA) verifying its origin and edit history. Removing C2PA strips cryptographic authenticity proof and is off by default unless you explicitly enable it.",
                    requiresExplicitConsent = true,
                    code = "C2PA_PRESENT"
                )
            )
        }

        return MetadataSnapshot(
            fileName = originalName,
            formatLabel = "JPEG",
            category = FileCategory.IMAGE,
            fileSizeBytes = file.length(),
            fields = deduplicateFields(fields),
            warnings = warnings,
            hasC2paProvenance = hasC2pa,
            structuralSummary = structural
        )
    }

    private fun extractExifFields(exif: ExifInterface, fields: MutableList<MetadataField>) {
        // GPS
        val latLong = exif.latLong
        if (latLong != null) {
            fields.add(
                MetadataField(
                    key = "exif.gps_coordinates",
                    label = "GPS Coordinates",
                    value = String.format(java.util.Locale.US, "%.6f, %.6f", latLong[0], latLong[1]),
                    group = MetadataGroup.LOCATION,
                    source = MetadataSource.EMBEDDED,
                    removable = true,
                    removalCategory = RemovalCategory.GPS_LOCATION,
                    isSensitive = true
                )
            )
        }
        val alt = exif.getAltitude(Double.NaN)
        if (!alt.isNaN()) {
            fields.add(
                MetadataField(
                    key = "exif.gps_altitude",
                    label = "GPS Altitude",
                    value = String.format(java.util.Locale.US, "%.1f m", alt),
                    group = MetadataGroup.LOCATION,
                    source = MetadataSource.EMBEDDED,
                    removable = true,
                    removalCategory = RemovalCategory.GPS_LOCATION,
                    isSensitive = true
                )
            )
        }
        exif.getAttribute(ExifInterface.TAG_GPS_DATESTAMP)?.takeIf { it.isNotBlank() }?.let {
            fields.add(
                MetadataField(
                    key = "exif.gps_datestamp",
                    label = "GPS Date Stamp",
                    value = it,
                    group = MetadataGroup.LOCATION,
                    source = MetadataSource.EMBEDDED,
                    removable = true,
                    removalCategory = RemovalCategory.GPS_LOCATION,
                    isSensitive = true,
                    isExtended = true
                )
            )
        }

        // Device & Camera
        addExifTag(exif, ExifInterface.TAG_MAKE, "exif.make", "Camera Make", MetadataGroup.DEVICE, RemovalCategory.DEVICE_CAMERA, editable = true, sensitive = true, fields = fields)
        addExifTag(exif, ExifInterface.TAG_MODEL, "exif.model", "Camera Model", MetadataGroup.DEVICE, RemovalCategory.DEVICE_CAMERA, editable = true, sensitive = true, fields = fields)
        addExifTag(exif, ExifInterface.TAG_LENS_MAKE, "exif.lens_make", "Lens Make", MetadataGroup.DEVICE, RemovalCategory.DEVICE_CAMERA, isExtended = true, fields = fields)
        addExifTag(exif, ExifInterface.TAG_LENS_MODEL, "exif.lens_model", "Lens Model", MetadataGroup.DEVICE, RemovalCategory.DEVICE_CAMERA, isExtended = true, fields = fields)
        addExifTag(exif, ExifInterface.TAG_BODY_SERIAL_NUMBER, "exif.serial", "Camera Serial", MetadataGroup.DEVICE, RemovalCategory.DEVICE_CAMERA, sensitive = true, isExtended = true, fields = fields)
        addExifTag(exif, ExifInterface.TAG_CAMERA_OWNER_NAME, "exif.owner", "Camera Owner", MetadataGroup.AUTHOR, RemovalCategory.AUTHOR_OWNERSHIP, sensitive = true, isExtended = true, fields = fields)

        // Timestamps
        addExifTag(exif, ExifInterface.TAG_DATETIME_ORIGINAL, "exif.datetime_original", "Date Taken", MetadataGroup.CREATION, RemovalCategory.TIMESTAMPS, editable = true, sensitive = true, fields = fields)
        addExifTag(exif, ExifInterface.TAG_DATETIME, "exif.datetime", "Modified Timestamp", MetadataGroup.CREATION, RemovalCategory.TIMESTAMPS, isExtended = true, fields = fields)
        addExifTag(exif, ExifInterface.TAG_DATETIME_DIGITIZED, "exif.datetime_digitized", "Date Digitized", MetadataGroup.CREATION, RemovalCategory.TIMESTAMPS, isExtended = true, fields = fields)
        addExifTag(exif, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, "exif.offset_time", "Timezone Offset", MetadataGroup.CREATION, RemovalCategory.TIMESTAMPS, isExtended = true, fields = fields)

        // Author, Description, Copyright, Comments
        addExifTag(exif, ExifInterface.TAG_ARTIST, "exif.artist", "Author / Artist", MetadataGroup.AUTHOR, RemovalCategory.AUTHOR_OWNERSHIP, editable = true, sensitive = true, fields = fields)
        addExifTag(exif, ExifInterface.TAG_COPYRIGHT, "exif.copyright", "Copyright", MetadataGroup.AUTHOR, RemovalCategory.AUTHOR_OWNERSHIP, editable = true, fields = fields)
        addExifTag(exif, ExifInterface.TAG_IMAGE_DESCRIPTION, "exif.description", "Description / Title", MetadataGroup.BASIC, RemovalCategory.COMMENTS_TEXT, editable = true, fields = fields)
        addExifTag(exif, ExifInterface.TAG_USER_COMMENT, "exif.user_comment", "User Comment", MetadataGroup.EMBEDDED, RemovalCategory.COMMENTS_TEXT, editable = true, fields = fields)

        // Software
        addExifTag(exif, ExifInterface.TAG_SOFTWARE, "exif.software", "Software", MetadataGroup.SOFTWARE, RemovalCategory.SOFTWARE_ENCODER, editable = true, sensitive = true, fields = fields)

        // Camera shooting parameters (extended)
        addExifTag(exif, ExifInterface.TAG_FOCAL_LENGTH, "exif.focal_length", "Focal Length", MetadataGroup.DEVICE, RemovalCategory.DEVICE_CAMERA, isExtended = true, fields = fields)
        addExifTag(exif, ExifInterface.TAG_F_NUMBER, "exif.aperture", "Aperture (F-Number)", MetadataGroup.DEVICE, RemovalCategory.DEVICE_CAMERA, isExtended = true, fields = fields)
        addExifTag(exif, ExifInterface.TAG_EXPOSURE_TIME, "exif.exposure", "Exposure Time", MetadataGroup.DEVICE, RemovalCategory.DEVICE_CAMERA, isExtended = true, fields = fields)
        addExifTag(exif, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, "exif.iso", "ISO Speed", MetadataGroup.DEVICE, RemovalCategory.DEVICE_CAMERA, isExtended = true, fields = fields)

        // Orientation (non-removable by default because removing it breaks image display rotation!)
        val orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
        if (orientation != ExifInterface.ORIENTATION_UNDEFINED && orientation != ExifInterface.ORIENTATION_NORMAL) {
            fields.add(
                MetadataField(
                    key = "exif.orientation",
                    label = "Orientation",
                    value = orientationLabel(orientation),
                    group = MetadataGroup.TECHNICAL,
                    source = MetadataSource.DERIVED,
                    editable = false,
                    removable = false,
                    nonRemovableReason = "Preserved to prevent rotated/upside-down image display."
                )
            )
        }

        // Embedded EXIF Thumbnail
        if (exif.hasThumbnail()) {
            fields.add(
                MetadataField(
                    key = "exif.thumbnail",
                    label = "Embedded EXIF Thumbnail",
                    value = "Present (${exif.thumbnailBytes?.size ?: 0} bytes)",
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

    private fun addExifTag(
        exif: ExifInterface,
        tag: String,
        key: String,
        label: String,
        group: MetadataGroup,
        removalCategory: RemovalCategory,
        editable: Boolean = false,
        sensitive: Boolean = false,
        isExtended: Boolean = false,
        fields: MutableList<MetadataField>
    ) {
        val value = exif.getAttribute(tag)?.trim('\u0000', ' ')
        if (!value.isNullOrBlank()) {
            fields.add(
                MetadataField(
                    key = key,
                    label = label,
                    value = value,
                    group = group,
                    source = MetadataSource.EMBEDDED,
                    editable = editable,
                    removable = true,
                    removalCategory = removalCategory,
                    isSensitive = sensitive,
                    isExtended = isExtended
                )
            )
        }
    }

    private fun editJpeg(inputFile: File, outputFile: File, request: MetadataEditRequest) {
        inputFile.copyTo(outputFile, overwrite = true)

        // Handle EXIF writable keys via ExifInterface (lossless segment rewrite!)
        val exif = ExifInterface(outputFile.absolutePath)
        val exifKeyMap = mapOf(
            "exif.description" to ExifInterface.TAG_IMAGE_DESCRIPTION,
            "exif.artist" to ExifInterface.TAG_ARTIST,
            "exif.copyright" to ExifInterface.TAG_COPYRIGHT,
            "exif.user_comment" to ExifInterface.TAG_USER_COMMENT,
            "exif.software" to ExifInterface.TAG_SOFTWARE,
            "exif.datetime_original" to ExifInterface.TAG_DATETIME_ORIGINAL,
            "exif.make" to ExifInterface.TAG_MAKE,
            "exif.model" to ExifInterface.TAG_MODEL
        )
        var exifDirty = false
        for ((key, value) in request.updates) {
            val tag = exifKeyMap[key]
            if (tag != null) {
                exif.setAttribute(tag, value.trim().ifEmpty { null })
                exifDirty = true
            }
        }
        if (exifDirty) {
            exif.saveAttributes()
        }

        // Handle JPEG COM comment update if present in updates
        if (request.updates.containsKey("jpeg.comment")) {
            val desiredComment = request.updates["jpeg.comment"]?.trim().orEmpty()
            val temp = File(outputFile.parentFile, "${outputFile.name}.comtmp")
            try {
                rewriteJpegSegments(
                    input = outputFile,
                    output = temp,
                    stripExif = false,
                    stripXmp = false,
                    stripIptc = false,
                    stripCom = true,
                    stripC2pa = false,
                    injectCom = desiredComment.ifBlank { null }
                )
                temp.copyTo(outputFile, overwrite = true)
            } finally {
                temp.delete()
            }
        }
    }

    private fun removeJpeg(inputFile: File, outputFile: File, options: RemovalOptions) {
        val originalOrientation = runCatching {
            ExifInterface(inputFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val stripAllCore = options.removeAllSupported || (
            options.includes(RemovalCategory.GPS_LOCATION) &&
                options.includes(RemovalCategory.TIMESTAMPS) &&
                options.includes(RemovalCategory.DEVICE_CAMERA) &&
                options.includes(RemovalCategory.AUTHOR_OWNERSHIP) &&
                options.includes(RemovalCategory.SOFTWARE_ENCODER) &&
                options.includes(RemovalCategory.COMMENTS_TEXT) &&
                options.includes(RemovalCategory.EMBEDDED_BLOCKS)
            )

        if (stripAllCore) {
            // Lossless raw segment stripping — removes EXIF, embedded thumbnail, XMP, IPTC, COM!
            rewriteJpegSegments(
                input = inputFile,
                output = outputFile,
                stripExif = true,
                stripXmp = true,
                stripIptc = true,
                stripCom = true,
                stripC2pa = options.removeC2paProvenance,
                injectCom = null
            )
            // Restore ONLY orientation tag if image was rotated so display stays upright
            if (options.preserveOrientation &&
                originalOrientation != ExifInterface.ORIENTATION_NORMAL &&
                originalOrientation != ExifInterface.ORIENTATION_UNDEFINED
            ) {
                runCatching {
                    val cleanExif = ExifInterface(outputFile.absolutePath)
                    cleanExif.setAttribute(ExifInterface.TAG_ORIENTATION, originalOrientation.toString())
                    cleanExif.saveAttributes()
                }
            }
            return
        }

        // Selective removal: strip selected non-EXIF segments first, then clear selected EXIF tags
        val stripBlocks = options.includes(RemovalCategory.EMBEDDED_BLOCKS)
        val stripCom = options.includes(RemovalCategory.COMMENTS_TEXT)
        rewriteJpegSegments(
            input = inputFile,
            output = outputFile,
            stripExif = false,
            stripXmp = stripBlocks,
            stripIptc = stripBlocks,
            stripCom = stripCom,
            stripC2pa = options.removeC2paProvenance,
            injectCom = null
        )

        val exif = ExifInterface(outputFile.absolutePath)
        if (options.includes(RemovalCategory.GPS_LOCATION)) {
            listOf(
                ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
                ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
                ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
                ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
                ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_SPEED,
                ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_AREA_INFORMATION
            ).forEach { exif.setAttribute(it, null) }
        }
        if (options.includes(RemovalCategory.TIMESTAMPS)) {
            listOf(
                ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL,
                ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_SUBSEC_TIME,
                ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
                ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
                ExifInterface.TAG_OFFSET_TIME_DIGITIZED
            ).forEach { exif.setAttribute(it, null) }
        }
        if (options.includes(RemovalCategory.DEVICE_CAMERA)) {
            listOf(
                ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
                ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL,
                ExifInterface.TAG_LENS_SERIAL_NUMBER, ExifInterface.TAG_BODY_SERIAL_NUMBER,
                ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
                ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME,
                ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_MAKER_NOTE
            ).forEach { exif.setAttribute(it, null) }
        }
        if (options.includes(RemovalCategory.AUTHOR_OWNERSHIP)) {
            listOf(
                ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
                ExifInterface.TAG_CAMERA_OWNER_NAME
            ).forEach { exif.setAttribute(it, null) }
        }
        if (options.includes(RemovalCategory.SOFTWARE_ENCODER)) {
            exif.setAttribute(ExifInterface.TAG_SOFTWARE, null)
        }
        if (options.includes(RemovalCategory.COMMENTS_TEXT)) {
            exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, null)
            exif.setAttribute(ExifInterface.TAG_USER_COMMENT, null)
        }
        exif.saveAttributes()
    }

    private fun scanJpegSegments(file: File, onSegment: (marker: Int, payload: ByteArray) -> Unit) {
        BufferedInputStream(FileInputStream(file), 32 * 1024).use { input ->
            if (input.read() != 0xFF || input.read() != 0xD8) return
            while (true) {
                var prefix = input.read()
                if (prefix == -1) break
                while (prefix == 0xFF) {
                    val next = input.read()
                    if (next == -1) return
                    if (next != 0xFF) {
                        prefix = next
                        break
                    }
                }
                val marker = prefix
                if (marker == 0xDA || marker == 0xD9) break // SOS or EOI
                if (marker in 0xD0..0xD7 || marker == 0x01) continue // Standalone markers

                val hi = input.read()
                val lo = input.read()
                if (hi == -1 || lo == -1) break
                val length = (hi shl 8) or lo
                if (length < 2) break
                val payloadLen = length - 2
                // Guard against excessive single-segment allocation (> 16 MB)
                if (payloadLen > 16 * 1024 * 1024) {
                    skipFully(input, payloadLen.toLong())
                    continue
                }
                val payload = readExactBytes(input, payloadLen) ?: break
                onSegment(marker, payload)
            }
        }
    }

    private fun rewriteJpegSegments(
        input: File,
        output: File,
        stripExif: Boolean,
        stripXmp: Boolean,
        stripIptc: Boolean,
        stripCom: Boolean,
        stripC2pa: Boolean,
        injectCom: String?
    ) {
        BufferedInputStream(FileInputStream(input), 32 * 1024).use { bis ->
            BufferedOutputStream(FileOutputStream(output), 32 * 1024).use { bos ->
                val b0 = bis.read()
                val b1 = bis.read()
                if (b0 != 0xFF || b1 != 0xD8) {
                    throw IOException("Invalid JPEG file: missing SOI header.")
                }
                bos.write(0xFF)
                bos.write(0xD8)

                var comInjected = injectCom == null

                while (true) {
                    var b = bis.read()
                    if (b == -1) break
                    if (b != 0xFF) continue
                    var marker = bis.read()
                    while (marker == 0xFF) {
                        marker = bis.read()
                    }
                    if (marker == -1) break

                    if (marker == 0xDA) { // Start of Scan: copy rest of file verbatim!
                        if (!comInjected && injectCom != null) {
                            writeJpegCom(bos, injectCom)
                            comInjected = true
                        }
                        bos.write(0xFF)
                        bos.write(0xDA)
                        val buf = ByteArray(32 * 1024)
                        var read: Int
                        while (bis.read(buf).also { read = it } != -1) {
                            bos.write(buf, 0, read)
                        }
                        break
                    }

                    if (marker == 0xD9) { // EOI
                        bos.write(0xFF)
                        bos.write(0xD9)
                        break
                    }

                    if (marker in 0xD0..0xD7 || marker == 0x01) {
                        bos.write(0xFF)
                        bos.write(marker)
                        continue
                    }

                    val hi = bis.read()
                    val lo = bis.read()
                    if (hi == -1 || lo == -1) break
                    val length = (hi shl 8) or lo
                    if (length < 2) break
                    val payloadLen = length - 2
                    val payload = readExactBytes(bis, payloadLen) ?: break

                    val shouldDrop = when (marker) {
                        0xFE -> stripCom
                        0xED -> stripIptc
                        0xE1 -> {
                            val isExif = payload.size >= 6 &&
                                String(payload, 0, 6, StandardCharsets.ISO_8859_1) == "Exif\u0000\u0000"
                            val isXmp = payload.size >= 29 &&
                                String(payload, 0, 29, StandardCharsets.ISO_8859_1) == "http://ns.adobe.com/xap/1.0/\u0000"
                            val isExtXmp = payload.size >= 35 &&
                                String(payload, 0, 35, StandardCharsets.ISO_8859_1) == "http://ns.adobe.com/xmp/extension/\u0000"
                            (isExif && stripExif) || ((isXmp || isExtXmp) && stripXmp)
                        }
                        0xEB -> {
                            val head = String(payload, 0, minOf(payload.size, 256), StandardCharsets.ISO_8859_1)
                            val isC2pa = head.contains("c2pa", ignoreCase = true) || head.contains("jumb", ignoreCase = true)
                            isC2pa && stripC2pa
                        }
                        else -> false
                    }

                    if (!shouldDrop) {
                        bos.write(0xFF)
                        bos.write(marker)
                        bos.write(hi)
                        bos.write(lo)
                        bos.write(payload)
                    }
                }
                bos.flush()
            }
        }
    }

    private fun writeJpegCom(bos: BufferedOutputStream, comment: String) {
        val bytes = comment.toByteArray(StandardCharsets.UTF_8)
        val trimmed = if (bytes.size > 65000) bytes.copyOf(65000) else bytes
        val len = trimmed.size + 2
        bos.write(0xFF)
        bos.write(0xFE)
        bos.write((len shr 8) and 0xFF)
        bos.write(len and 0xFF)
        bos.write(trimmed)
    }

    private fun readJpegDimensions(file: File): Pair<Int, Int>? {
        var dims: Pair<Int, Int>? = null
        scanJpegSegments(file) { marker, payload ->
            if (dims == null && marker in setOf(0xC0, 0xC1, 0xC2, 0xC3) && payload.size >= 5) {
                val height = ((payload[1].toInt() and 0xFF) shl 8) or (payload[2].toInt() and 0xFF)
                val width = ((payload[3].toInt() and 0xFF) shl 8) or (payload[4].toInt() and 0xFF)
                if (width > 0 && height > 0) dims = width to height
            }
        }
        return dims
    }

    private fun hasValidJpegMarkers(file: File): Boolean {
        return runCatching {
            val bytes = ByteArray(2)
            FileInputStream(file).use {
                if (it.read(bytes) != 2) return false
            }
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && readJpegDimensions(file) != null
        }.getOrDefault(false)
    }

    // ==================== PNG ====================

    private fun inspectPng(file: File, originalName: String): MetadataSnapshot {
        val fields = mutableListOf<MetadataField>()
        val warnings = mutableListOf<MetadataWarning>()
        val structural = mutableMapOf<String, String>()
        var hasC2pa = false

        addBasicFileFields(fields, originalName, file.length(), "PNG Image")

        readPngChunks(file) { type, data ->
            when (type) {
                "IHDR" -> {
                    if (data.size >= 13) {
                        val bb = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
                        val w = bb.int
                        val h = bb.int
                        val bitDepth = data[8].toInt() and 0xFF
                        val colorType = data[9].toInt() and 0xFF
                        val hasAlpha = colorType == 4 || colorType == 6
                        structural["dimensions"] = "${w}x${h}"
                        structural["alpha"] = hasAlpha.toString()
                        fields.add(
                            MetadataField(
                                key = "tech.dimensions",
                                label = "Dimensions",
                                value = "$w × $h px",
                                group = MetadataGroup.TECHNICAL,
                                source = MetadataSource.DERIVED
                            )
                        )
                        fields.add(
                            MetadataField(
                                key = "tech.png_color",
                                label = "Color Profile",
                                value = "${bitDepth}-bit, ${pngColorTypeLabel(colorType)}",
                                group = MetadataGroup.TECHNICAL,
                                source = MetadataSource.DERIVED
                            )
                        )
                    }
                }
                "tEXt" -> {
                    val nul = data.indexOf(0.toByte())
                    if (nul > 0 && nul < data.size - 1) {
                        val keyword = String(data, 0, nul, StandardCharsets.ISO_8859_1).trim()
                        val value = String(data, nul + 1, data.size - nul - 1, StandardCharsets.ISO_8859_1).trim()
                        if (keyword.isNotBlank() && value.isNotBlank()) {
                            fields.add(buildPngTextField(keyword, value))
                        }
                    }
                }
                "zTXt" -> {
                    val nul = data.indexOf(0.toByte())
                    if (nul > 0 && nul + 2 < data.size) {
                        val keyword = String(data, 0, nul, StandardCharsets.ISO_8859_1).trim()
                        val compressed = data.copyOfRange(nul + 2, data.size)
                        val value = inflateZlibSafely(compressed)?.trim()
                        if (!value.isNullOrBlank()) {
                            fields.add(buildPngTextField(keyword, value))
                        }
                    }
                }
                "iTXt" -> {
                    parsePngITxt(data, fields)
                }
                "tIME" -> {
                    if (data.size >= 7) {
                        val year = ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
                        val month = data[2].toInt() and 0xFF
                        val day = data[3].toInt() and 0xFF
                        val hour = data[4].toInt() and 0xFF
                        val min = data[5].toInt() and 0xFF
                        val sec = data[6].toInt() and 0xFF
                        fields.add(
                            MetadataField(
                                key = "png.time",
                                label = "PNG Modification Time (tIME)",
                                value = String.format(java.util.Locale.US, "%04d-%02d-%02d %02d:%02d:%02d UTC", year, month, day, hour, min, sec),
                                group = MetadataGroup.CREATION,
                                source = MetadataSource.EMBEDDED,
                                removable = true,
                                removalCategory = RemovalCategory.TIMESTAMPS,
                                isSensitive = true
                            )
                        )
                    }
                }
                "eXIf" -> {
                    fields.add(
                        MetadataField(
                            key = "png.exif_chunk",
                            label = "Embedded EXIF Chunk (eXIf)",
                            value = "Present (${data.size} bytes)",
                            group = MetadataGroup.EMBEDDED,
                            source = MetadataSource.EMBEDDED,
                            removable = true,
                            removalCategory = RemovalCategory.EMBEDDED_BLOCKS,
                            isSensitive = true
                        )
                    )
                }
                "caBX", "c2pa" -> {
                    hasC2pa = true
                }
            }
        }

        // Also try ExifInterface for PNG eXIf details
        runCatching { ExifInterface(file.absolutePath) }.getOrNull()?.let { exif ->
            extractExifFields(exif, fields)
        }

        if (hasC2pa) {
            fields.add(
                MetadataField(
                    key = "provenance.c2pa",
                    label = "C2PA Content Credentials",
                    value = "Present (PNG caBX provenance chunk)",
                    group = MetadataGroup.ADVANCED,
                    source = MetadataSource.EMBEDDED,
                    removable = true,
                    removalCategory = RemovalCategory.PROVENANCE_C2PA,
                    isExtended = true
                )
            )
            warnings.add(
                MetadataWarning(
                    title = "C2PA Provenance Detected",
                    message = "This PNG contains Content Credentials (C2PA). Removing it discards authenticity verification.",
                    requiresExplicitConsent = true,
                    code = "C2PA_PRESENT"
                )
            )
        }

        return MetadataSnapshot(
            fileName = originalName,
            formatLabel = "PNG",
            category = FileCategory.IMAGE,
            fileSizeBytes = file.length(),
            fields = deduplicateFields(fields),
            warnings = warnings,
            hasC2paProvenance = hasC2pa,
            structuralSummary = structural
        )
    }

    private fun buildPngTextField(keyword: String, value: String): MetadataField {
        val lower = keyword.lowercase()
        val (group, removalCat, sensitive) = when (lower) {
            "author", "artist", "copyright" -> Triple(MetadataGroup.AUTHOR, RemovalCategory.AUTHOR_OWNERSHIP, true)
            "software", "source" -> Triple(MetadataGroup.SOFTWARE, RemovalCategory.SOFTWARE_ENCODER, true)
            "creation time" -> Triple(MetadataGroup.CREATION, RemovalCategory.TIMESTAMPS, true)
            "title", "description" -> Triple(MetadataGroup.BASIC, RemovalCategory.COMMENTS_TEXT, false)
            else -> Triple(MetadataGroup.EMBEDDED, RemovalCategory.COMMENTS_TEXT, false)
        }
        val editable = lower in setOf("title", "author", "description", "comment", "copyright", "software", "creation time")
        return MetadataField(
            key = "png.text.$lower",
            label = keyword,
            value = value,
            group = group,
            source = MetadataSource.EMBEDDED,
            editable = editable,
            removable = true,
            removalCategory = removalCat,
            isSensitive = sensitive,
            isExtended = !editable
        )
    }

    private fun parsePngITxt(data: ByteArray, fields: MutableList<MetadataField>) {
        val nul1 = data.indexOf(0.toByte())
        if (nul1 <= 0 || nul1 + 3 >= data.size) return
        val keyword = String(data, 0, nul1, StandardCharsets.ISO_8859_1).trim()
        val compressionFlag = data[nul1 + 1].toInt() and 0xFF
        var idx = nul1 + 3 // skip compression flag & method
        // language tag (null-terminated)
        while (idx < data.size && data[idx] != 0.toByte()) idx++
        idx++
        // translated keyword (null-terminated)
        while (idx < data.size && data[idx] != 0.toByte()) idx++
        idx++
        if (idx >= data.size) return
        val rawTextBytes = data.copyOfRange(idx, data.size)
        val text = if (compressionFlag == 1) {
            inflateZlibSafely(rawTextBytes)
        } else {
            String(rawTextBytes, StandardCharsets.UTF_8)
        }?.trim() ?: return

        if (keyword.equals("XML:com.adobe.xmp", ignoreCase = true)) {
            parseXmpXml(text, fields)
        } else if (text.isNotBlank()) {
            fields.add(buildPngTextField(keyword, text))
        }
    }

    private fun editPng(inputFile: File, outputFile: File, request: MetadataEditRequest) {
        val normalizedUpdates = LinkedHashMap<String, String>()
        val keyToPngKeyword = mapOf(
            "png.text.title" to "Title",
            "png.text.author" to "Author",
            "png.text.description" to "Description",
            "png.text.comment" to "Comment",
            "png.text.copyright" to "Copyright",
            "png.text.software" to "Software",
            "png.text.creation time" to "Creation Time"
        )
        for ((k, v) in request.updates) {
            val kw = keyToPngKeyword[k.lowercase()]
                ?: if (k.startsWith("png.text.")) k.removePrefix("png.text.").replaceFirstChar { it.uppercase() } else null
            if (kw != null) {
                normalizedUpdates[kw.lowercase()] = v.trim()
            }
        }

        val keywordsToReplace = normalizedUpdates.keys
        DataOutputStream(BufferedOutputStream(FileOutputStream(outputFile), 32 * 1024)).use { out ->
            out.write(PNG_SIGNATURE)
            var insertedNew = false
            readPngChunks(inputFile) { type, data ->
                if (type == "IDAT" && !insertedNew) {
                    // Insert updated text chunks cleanly right before IDAT
                    for ((lowerKey, newValue) in normalizedUpdates) {
                        if (newValue.isNotBlank()) {
                            val displayKw = keyToPngKeyword["png.text.$lowerKey"]
                                ?: lowerKey.replaceFirstChar { it.uppercase() }
                            val payload = buildPngTextPayload(displayKw, newValue)
                            writePngChunk(out, "tEXt", payload)
                        }
                    }
                    insertedNew = true
                }

                val dropExisting = if (type == "tEXt" || type == "zTXt" || type == "iTXt") {
                    val nul = data.indexOf(0.toByte())
                    if (nul > 0) {
                        val kw = String(data, 0, nul, StandardCharsets.ISO_8859_1).trim().lowercase()
                        kw in keywordsToReplace
                    } else false
                } else false

                if (!dropExisting) {
                    writePngChunk(out, type, data)
                }
            }
            out.flush()
        }
    }

    private fun removePng(inputFile: File, outputFile: File, options: RemovalOptions) {
        DataOutputStream(BufferedOutputStream(FileOutputStream(outputFile), 32 * 1024)).use { out ->
            out.write(PNG_SIGNATURE)
            readPngChunks(inputFile) { type, data ->
                val drop = when (type) {
                    "tIME" -> options.includes(RemovalCategory.TIMESTAMPS)
                    "eXIf" -> options.removeAllSupported ||
                        options.includes(RemovalCategory.EMBEDDED_BLOCKS) ||
                        options.includes(RemovalCategory.GPS_LOCATION) ||
                        options.includes(RemovalCategory.DEVICE_CAMERA)
                    "caBX", "c2pa" -> options.removeC2paProvenance
                    "tEXt", "zTXt", "iTXt" -> {
                        if (options.removeAllSupported) {
                            true
                        } else {
                            val nul = data.indexOf(0.toByte())
                            val kw = if (nul > 0) String(data, 0, nul, StandardCharsets.ISO_8859_1).trim().lowercase() else ""
                            when {
                                kw == "xml:com.adobe.xmp" -> options.includes(RemovalCategory.EMBEDDED_BLOCKS)
                                kw in setOf("author", "artist", "copyright") -> options.includes(RemovalCategory.AUTHOR_OWNERSHIP)
                                kw in setOf("software", "source") -> options.includes(RemovalCategory.SOFTWARE_ENCODER)
                                kw == "creation time" -> options.includes(RemovalCategory.TIMESTAMPS)
                                else -> options.includes(RemovalCategory.COMMENTS_TEXT)
                            }
                        }
                    }
                    else -> false
                }
                if (!drop) {
                    writePngChunk(out, type, data)
                }
            }
            out.flush()
        }
    }

    private fun readPngChunks(file: File, onChunk: (type: String, data: ByteArray) -> Unit) {
        DataInputStream(BufferedInputStream(FileInputStream(file), 32 * 1024)).use { dis ->
            val sig = ByteArray(8)
            dis.readFully(sig)
            if (!sig.contentEquals(PNG_SIGNATURE)) {
                throw IOException("Invalid PNG signature.")
            }
            while (true) {
                val length = try {
                    dis.readInt()
                } catch (_: EOFException) {
                    break
                }
                if (length < 0 || length > 64 * 1024 * 1024) {
                    throw IOException("Invalid or oversized PNG chunk length: $length")
                }
                val typeBytes = ByteArray(4)
                dis.readFully(typeBytes)
                val type = String(typeBytes, StandardCharsets.US_ASCII)
                val data = ByteArray(length)
                if (length > 0) dis.readFully(data)
                dis.readInt() // CRC
                onChunk(type, data)
                if (type == "IEND") break
            }
        }
    }

    private fun writePngChunk(out: DataOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(StandardCharsets.US_ASCII)
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }
        out.writeInt(data.size)
        out.write(typeBytes)
        out.write(data)
        out.writeInt(crc.value.toInt())
    }

    private fun buildPngTextPayload(keyword: String, value: String): ByteArray {
        val kwBytes = keyword.toByteArray(StandardCharsets.ISO_8859_1)
        val valBytes = value.toByteArray(StandardCharsets.ISO_8859_1)
        return ByteArray(kwBytes.size + 1 + valBytes.size).apply {
            System.arraycopy(kwBytes, 0, this, 0, kwBytes.size)
            this[kwBytes.size] = 0
            System.arraycopy(valBytes, 0, this, kwBytes.size + 1, valBytes.size)
        }
    }

    private fun hasValidPngStructure(file: File): Boolean {
        return runCatching {
            var hasIhdr = false
            var hasIdat = false
            var hasIend = false
            readPngChunks(file) { type, _ ->
                if (type == "IHDR") hasIhdr = true
                if (type == "IDAT") hasIdat = true
                if (type == "IEND") hasIend = true
            }
            hasIhdr && hasIdat && hasIend
        }.getOrDefault(false)
    }

    // ==================== WEBP ====================

    private fun inspectWebp(file: File, originalName: String): MetadataSnapshot {
        val fields = mutableListOf<MetadataField>()
        val warnings = mutableListOf<MetadataWarning>()
        val structural = mutableMapOf<String, String>()
        var hasC2pa = false

        addBasicFileFields(fields, originalName, file.length(), "WebP Image")

        readWebpChunks(file) { fourCc, data ->
            when (fourCc) {
                "VP8X" -> {
                    if (data.size >= 10) {
                        val flags = data[0].toInt() and 0xFF
                        val w = 1 + ((data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8) or ((data[6].toInt() and 0xFF) shl 16))
                        val h = 1 + ((data[7].toInt() and 0xFF) or ((data[8].toInt() and 0xFF) shl 8) or ((data[9].toInt() and 0xFF) shl 16))
                        val hasAlpha = (flags and 0x10) != 0
                        val hasAnim = (flags and 0x02) != 0
                        structural["dimensions"] = "${w}x${h}"
                        structural["alpha"] = hasAlpha.toString()
                        fields.add(
                            MetadataField(
                                key = "tech.dimensions",
                                label = "Dimensions",
                                value = "$w × $h px",
                                group = MetadataGroup.TECHNICAL,
                                source = MetadataSource.DERIVED
                            )
                        )
                        fields.add(
                            MetadataField(
                                key = "tech.webp_features",
                                label = "WebP Features",
                                value = buildList {
                                    if (hasAlpha) add("Alpha Transparency")
                                    if (hasAnim) add("Animated")
                                    if (isEmpty()) add("Standard")
                                }.joinToString(", "),
                                group = MetadataGroup.TECHNICAL,
                                source = MetadataSource.DERIVED
                            )
                        )
                    }
                }
                "EXIF" -> {
                    fields.add(
                        MetadataField(
                            key = "webp.exif_chunk",
                            label = "WebP EXIF Chunk",
                            value = "Present (${data.size} bytes)",
                            group = MetadataGroup.EMBEDDED,
                            source = MetadataSource.EMBEDDED,
                            removable = true,
                            removalCategory = RemovalCategory.EMBEDDED_BLOCKS,
                            isSensitive = true
                        )
                    )
                }
                "XMP " -> {
                    val xml = String(data, StandardCharsets.UTF_8)
                    parseXmpXml(xml, fields)
                }
                "C2PA", "c2pa" -> {
                    hasC2pa = true
                }
            }
        }

        // Enrich with AndroidX ExifInterface for WebP EXIF tags
        runCatching { ExifInterface(file.absolutePath) }.getOrNull()?.let { exif ->
            extractExifFields(exif, fields)
        }

        if (hasC2pa) {
            fields.add(
                MetadataField(
                    key = "provenance.c2pa",
                    label = "C2PA Content Credentials",
                    value = "Present (WebP C2PA chunk)",
                    group = MetadataGroup.ADVANCED,
                    source = MetadataSource.EMBEDDED,
                    removable = true,
                    removalCategory = RemovalCategory.PROVENANCE_C2PA,
                    isExtended = true
                )
            )
            warnings.add(
                MetadataWarning(
                    title = "C2PA Provenance Detected",
                    message = "This WebP contains Content Credentials (C2PA). Removing it discards provenance proof.",
                    requiresExplicitConsent = true,
                    code = "C2PA_PRESENT"
                )
            )
        }

        return MetadataSnapshot(
            fileName = originalName,
            formatLabel = "WebP",
            category = FileCategory.IMAGE,
            fileSizeBytes = file.length(),
            fields = deduplicateFields(fields),
            warnings = warnings,
            hasC2paProvenance = hasC2pa,
            structuralSummary = structural
        )
    }

    private fun editWebp(inputFile: File, outputFile: File, request: MetadataEditRequest) {
        val chunks = mutableListOf<Pair<String, ByteArray>>()
        var existingXmp: String? = null
        readWebpChunks(inputFile) { fourCc, data ->
            if (fourCc == "XMP ") {
                existingXmp = String(data, StandardCharsets.UTF_8)
            } else {
                chunks.add(fourCc to data)
            }
        }

        // Build/merge clean XMP packet for supported fields
        val mergedValues = mutableMapOf<String, String>()
        if (existingXmp != null) {
            val existingFields = mutableListOf<MetadataField>()
            parseXmpXml(existingXmp!!, existingFields)
            existingFields.forEach { mergedValues[it.key] = it.value }
        }
        for ((key, value) in request.updates) {
            val trimmed = value.trim()
            if (trimmed.isEmpty()) mergedValues.remove(key) else mergedValues[key] = trimmed
        }

        val xmpBytes = buildXmpPacket(mergedValues).toByteArray(StandardCharsets.UTF_8)
        val hasXmpData = mergedValues.isNotEmpty()

        // Ensure VP8X chunk exists if we're adding XMP to a simple VP8/VP8L WebP
        val vp8xIdx = chunks.indexOfFirst { it.first == "VP8X" }
        if (hasXmpData) {
            if (vp8xIdx >= 0) {
                val updated = chunks[vp8xIdx].second.copyOf()
                updated[0] = (updated[0].toInt() or 0x04).toByte() // Set XMP flag bit
                chunks[vp8xIdx] = "VP8X" to updated
            } else {
                val dims = extractSimpleWebpDimensions(chunks)
                if (dims != null) {
                    val vp8x = ByteArray(10)
                    var flags = 0x04 // XMP
                    if (dims.third) flags = flags or 0x10 // Alpha
                    vp8x[0] = flags.toByte()
                    val wm1 = dims.first - 1
                    val hm1 = dims.second - 1
                    vp8x[4] = (wm1 and 0xFF).toByte()
                    vp8x[5] = ((wm1 shr 8) and 0xFF).toByte()
                    vp8x[6] = ((wm1 shr 16) and 0xFF).toByte()
                    vp8x[7] = (hm1 and 0xFF).toByte()
                    vp8x[8] = ((hm1 shr 8) and 0xFF).toByte()
                    vp8x[9] = ((hm1 shr 16) and 0xFF).toByte()
                    chunks.add(0, "VP8X" to vp8x)
                }
            }
            chunks.add("XMP " to xmpBytes)
        } else if (vp8xIdx >= 0) {
            val updated = chunks[vp8xIdx].second.copyOf()
            updated[0] = (updated[0].toInt() and 0x04.inv()).toByte()
            chunks[vp8xIdx] = "VP8X" to updated
        }

        writeWebpChunks(outputFile, chunks)
    }

    private fun removeWebp(inputFile: File, outputFile: File, options: RemovalOptions) {
        val stripExif = options.removeAllSupported ||
            options.includes(RemovalCategory.EMBEDDED_BLOCKS) ||
            options.includes(RemovalCategory.GPS_LOCATION) ||
            options.includes(RemovalCategory.DEVICE_CAMERA) ||
            options.includes(RemovalCategory.TIMESTAMPS)
        val stripXmp = options.removeAllSupported ||
            options.includes(RemovalCategory.EMBEDDED_BLOCKS) ||
            options.includes(RemovalCategory.AUTHOR_OWNERSHIP) ||
            options.includes(RemovalCategory.COMMENTS_TEXT) ||
            options.includes(RemovalCategory.SOFTWARE_ENCODER)
        val stripC2pa = options.removeC2paProvenance

        val kept = mutableListOf<Pair<String, ByteArray>>()
        readWebpChunks(inputFile) { fourCc, data ->
            val drop = when (fourCc) {
                "EXIF" -> stripExif
                "XMP " -> stripXmp
                "C2PA", "c2pa" -> stripC2pa
                else -> false
            }
            if (!drop) kept.add(fourCc to data)
        }

        // Update VP8X feature flags accurately
        val vp8xIdx = kept.indexOfFirst { it.first == "VP8X" }
        if (vp8xIdx >= 0) {
            val updated = kept[vp8xIdx].second.copyOf()
            if (stripExif) updated[0] = (updated[0].toInt() and 0x08.inv()).toByte()
            if (stripXmp) updated[0] = (updated[0].toInt() and 0x04.inv()).toByte()
            kept[vp8xIdx] = "VP8X" to updated
        }

        writeWebpChunks(outputFile, kept)
    }

    private fun readWebpChunks(file: File, onChunk: (fourCc: String, data: ByteArray) -> Unit) {
        BufferedInputStream(FileInputStream(file), 32 * 1024).use { bis ->
            val header = readExactBytes(bis, 12) ?: throw IOException("Truncated WebP file.")
            if (String(header, 0, 4, StandardCharsets.US_ASCII) != "RIFF" ||
                String(header, 8, 4, StandardCharsets.US_ASCII) != "WEBP"
            ) {
                throw IOException("Invalid WebP RIFF container.")
            }
            while (true) {
                val chunkHeader = readExactBytes(bis, 8) ?: break
                val fourCc = String(chunkHeader, 0, 4, StandardCharsets.US_ASCII)
                val size = ByteBuffer.wrap(chunkHeader, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (size < 0 || size > 64 * 1024 * 1024) {
                    throw IOException("Invalid WebP chunk size: $size")
                }
                val data = readExactBytes(bis, size) ?: break
                if (size % 2 == 1) bis.read() // RIFF padding byte
                onChunk(fourCc, data)
            }
        }
    }

    private fun writeWebpChunks(outputFile: File, chunks: List<Pair<String, ByteArray>>) {
        var totalPayloadSize = 4L // "WEBP"
        for ((_, data) in chunks) {
            totalPayloadSize += 8L + data.size + (data.size % 2)
        }
        BufferedOutputStream(FileOutputStream(outputFile), 32 * 1024).use { bos ->
            bos.write("RIFF".toByteArray(StandardCharsets.US_ASCII))
            bos.write(intToLeBytes(totalPayloadSize.toInt()))
            bos.write("WEBP".toByteArray(StandardCharsets.US_ASCII))
            for ((fourCc, data) in chunks) {
                bos.write(fourCc.toByteArray(StandardCharsets.US_ASCII))
                bos.write(intToLeBytes(data.size))
                bos.write(data)
                if (data.size % 2 == 1) bos.write(0)
            }
            bos.flush()
        }
    }

    private fun extractSimpleWebpDimensions(chunks: List<Pair<String, ByteArray>>): Triple<Int, Int, Boolean>? {
        chunks.firstOrNull { it.first == "VP8L" }?.second?.let { d ->
            if (d.size >= 5 && d[0] == 0x2F.toByte()) {
                val bits = (d[1].toInt() and 0xFF) or
                    ((d[2].toInt() and 0xFF) shl 8) or
                    ((d[3].toInt() and 0xFF) shl 16) or
                    ((d[4].toInt() and 0xFF) shl 24)
                val w = (bits and 0x3FFF) + 1
                val h = ((bits shr 14) and 0x3FFF) + 1
                val alpha = ((bits shr 28) and 1) == 1
                return Triple(w, h, alpha)
            }
        }
        chunks.firstOrNull { it.first == "VP8 " }?.second?.let { d ->
            if (d.size >= 10 && d[3] == 0x9D.toByte() && d[4] == 0x01.toByte() && d[5] == 0x2A.toByte()) {
                val w = ((d[6].toInt() and 0xFF) or ((d[7].toInt() and 0xFF) shl 8)) and 0x3FFF
                val h = ((d[8].toInt() and 0xFF) or ((d[9].toInt() and 0xFF) shl 8)) and 0x3FFF
                return Triple(w, h, false)
            }
        }
        return null
    }

    private fun hasValidWebpStructure(file: File): Boolean {
        return runCatching {
            var hasImageChunk = false
            readWebpChunks(file) { fourCc, _ ->
                if (fourCc in setOf("VP8 ", "VP8L", "ANMF")) hasImageChunk = true
            }
            hasImageChunk
        }.getOrDefault(false)
    }

    // ==================== SHARED XMP / IPTC / HELPERS ====================

    private fun parseXmpXml(xml: String, fields: MutableList<MetadataField>) {
        val xmpPatterns = listOf(
            Triple("xmp.title", "Title (XMP)", Regex("<dc:title[^>]*>.*?<rdf:li[^>]*>([^<]+)</rdf:li>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))),
            Triple("xmp.creator", "Author / Creator (XMP)", Regex("<dc:creator[^>]*>.*?<rdf:li[^>]*>([^<]+)</rdf:li>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))),
            Triple("xmp.description", "Description (XMP)", Regex("<dc:description[^>]*>.*?<rdf:li[^>]*>([^<]+)</rdf:li>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))),
            Triple("xmp.rights", "Copyright / Rights (XMP)", Regex("<dc:rights[^>]*>.*?<rdf:li[^>]*>([^<]+)</rdf:li>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))),
            Triple("xmp.creator_tool", "Creator Tool (XMP)", Regex("<xmp:CreatorTool>([^<]+)</xmp:CreatorTool>|xmp:CreatorTool=\"([^\"]+)\"", RegexOption.IGNORE_CASE)),
            Triple("xmp.create_date", "Create Date (XMP)", Regex("<xmp:CreateDate>([^<]+)</xmp:CreateDate>|xmp:CreateDate=\"([^\"]+)\"", RegexOption.IGNORE_CASE)),
            Triple("xmp.keywords", "Keywords (XMP)", Regex("<dc:subject[^>]*>.*?<rdf:li[^>]*>([^<]+)</rdf:li>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)))
        )

        var foundAny = false
        for ((key, label, regex) in xmpPatterns) {
            val match = regex.find(xml) ?: continue
            val value = (match.groupValues.drop(1).firstOrNull { it.isNotBlank() } ?: "").trim()
            if (value.isNotBlank()) {
                foundAny = true
                val (group, removalCat, sensitive) = when (key) {
                    "xmp.creator", "xmp.rights" -> Triple(MetadataGroup.AUTHOR, RemovalCategory.AUTHOR_OWNERSHIP, true)
                    "xmp.creator_tool" -> Triple(MetadataGroup.SOFTWARE, RemovalCategory.SOFTWARE_ENCODER, true)
                    "xmp.create_date" -> Triple(MetadataGroup.CREATION, RemovalCategory.TIMESTAMPS, true)
                    else -> Triple(MetadataGroup.BASIC, RemovalCategory.COMMENTS_TEXT, false)
                }
                fields.add(
                    MetadataField(
                        key = key,
                        label = label,
                        value = unescapeXml(value),
                        group = group,
                        source = MetadataSource.EMBEDDED,
                        editable = key in setOf("xmp.title", "xmp.creator", "xmp.description", "xmp.rights", "xmp.creator_tool", "xmp.keywords"),
                        removable = true,
                        removalCategory = removalCat,
                        isSensitive = sensitive
                    )
                )
            }
        }
        if (!foundAny && xml.isNotBlank()) {
            fields.add(
                MetadataField(
                    key = "xmp.raw_packet",
                    label = "Embedded XMP Packet",
                    value = "Present (${xml.length} chars)",
                    group = MetadataGroup.EMBEDDED,
                    source = MetadataSource.EMBEDDED,
                    removable = true,
                    removalCategory = RemovalCategory.EMBEDDED_BLOCKS,
                    isExtended = true
                )
            )
        }
    }

    private fun buildXmpPacket(values: Map<String, String>): String {
        val sb = StringBuilder()
        sb.append("<?xpacket begin=\"\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>")
        sb.append("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">")
        sb.append("<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">")
        sb.append("<rdf:Description rdf:about=\"\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:xmp=\"http://ns.adobe.com/xap/1.0/\">")
        values["xmp.title"]?.takeIf { it.isNotBlank() }?.let {
            sb.append("<dc:title><rdf:Alt><rdf:li xml:lang=\"x-default\">${escapeXml(it)}</rdf:li></rdf:Alt></dc:title>")
        }
        values["xmp.creator"]?.takeIf { it.isNotBlank() }?.let {
            sb.append("<dc:creator><rdf:Seq><rdf:li>${escapeXml(it)}</rdf:li></rdf:Seq></dc:creator>")
        }
        values["xmp.description"]?.takeIf { it.isNotBlank() }?.let {
            sb.append("<dc:description><rdf:Alt><rdf:li xml:lang=\"x-default\">${escapeXml(it)}</rdf:li></rdf:Alt></dc:description>")
        }
        values["xmp.rights"]?.takeIf { it.isNotBlank() }?.let {
            sb.append("<dc:rights><rdf:Alt><rdf:li xml:lang=\"x-default\">${escapeXml(it)}</rdf:li></rdf:Alt></dc:rights>")
        }
        values["xmp.keywords"]?.takeIf { it.isNotBlank() }?.let {
            sb.append("<dc:subject><rdf:Bag><rdf:li>${escapeXml(it)}</rdf:li></rdf:Bag></dc:subject>")
        }
        values["xmp.creator_tool"]?.takeIf { it.isNotBlank() }?.let {
            sb.append("<xmp:CreatorTool>${escapeXml(it)}</xmp:CreatorTool>")
        }
        sb.append("</rdf:Description></rdf:RDF></x:xmpmeta><?xpacket end=\"w\"?>")
        return sb.toString()
    }

    private fun parseIptc8Bim(payload: ByteArray, startOffset: Int, fields: MutableList<MetadataField>) {
        var idx = startOffset
        var foundIptc = false
        while (idx + 12 <= payload.size) {
            if (String(payload, idx, 4, StandardCharsets.US_ASCII) != "8BIM") break
            idx += 4
            val resourceId = ((payload[idx].toInt() and 0xFF) shl 8) or (payload[idx + 1].toInt() and 0xFF)
            idx += 2
            val nameLen = payload[idx].toInt() and 0xFF
            idx += 1 + nameLen
            if ((1 + nameLen) % 2 == 1) idx++ // pad to even
            if (idx + 4 > payload.size) break
            val blockSize = ByteBuffer.wrap(payload, idx, 4).order(ByteOrder.BIG_ENDIAN).int
            idx += 4
            if (blockSize < 0 || idx + blockSize > payload.size) break
            if (resourceId == 0x0404) { // IPTC-NAA record
                foundIptc = true
                parseIptcDatasets(payload, idx, idx + blockSize, fields)
            }
            idx += blockSize
            if (blockSize % 2 == 1) idx++
        }
        if (foundIptc && fields.none { it.key.startsWith("iptc.") }) {
            fields.add(
                MetadataField(
                    key = "iptc.block",
                    label = "IPTC Metadata Block",
                    value = "Present (APP13)",
                    group = MetadataGroup.EMBEDDED,
                    source = MetadataSource.EMBEDDED,
                    removable = true,
                    removalCategory = RemovalCategory.EMBEDDED_BLOCKS,
                    isExtended = true
                )
            )
        }
    }

    private fun parseIptcDatasets(data: ByteArray, start: Int, end: Int, fields: MutableList<MetadataField>) {
        var i = start
        while (i + 5 <= end) {
            if (data[i] != 0x1C.toByte()) {
                i++
                continue
            }
            val record = data[i + 1].toInt() and 0xFF
            val dataset = data[i + 2].toInt() and 0xFF
            val size = ((data[i + 3].toInt() and 0xFF) shl 8) or (data[i + 4].toInt() and 0xFF)
            i += 5
            if (i + size > end) break
            if (record == 2 && size > 0) {
                val value = String(data, i, size, StandardCharsets.UTF_8).trim()
                val label = when (dataset) {
                    5 -> "IPTC Object Name"
                    25 -> "IPTC Keyword"
                    80 -> "IPTC Byline (Author)"
                    90 -> "IPTC City"
                    101 -> "IPTC Country"
                    116 -> "IPTC Copyright"
                    120 -> "IPTC Caption"
                    else -> null
                }
                if (label != null && value.isNotBlank()) {
                    val isLoc = dataset in setOf(90, 101)
                    fields.add(
                        MetadataField(
                            key = "iptc.$dataset",
                            label = label,
                            value = value,
                            group = if (isLoc) MetadataGroup.LOCATION else MetadataGroup.EMBEDDED,
                            source = MetadataSource.EMBEDDED,
                            removable = true,
                            removalCategory = if (isLoc) RemovalCategory.GPS_LOCATION else RemovalCategory.EMBEDDED_BLOCKS,
                            isSensitive = isLoc || dataset == 80,
                            isExtended = true
                        )
                    )
                }
            }
            i += size
        }
    }

    private fun addBasicFileFields(fields: MutableList<MetadataField>, name: String, size: Long, format: String) {
        fields.add(MetadataField("file.name", "File Name", name, MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
        fields.add(MetadataField("file.format", "Format", format, MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
        fields.add(MetadataField("file.size", "File Size", formatFileSize(size), MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
    }

    private fun deduplicateFields(fields: List<MetadataField>): List<MetadataField> {
        val seen = LinkedHashMap<String, MetadataField>()
        for (f in fields) {
            if (!seen.containsKey(f.key)) seen[f.key] = f
        }
        return seen.values.toList()
    }

    private fun inflateZlibSafely(compressed: ByteArray): String? {
        return runCatching {
            val inflater = Inflater()
            inflater.setInput(compressed)
            val baos = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var total = 0
            while (!inflater.finished() && total < 512 * 1024) {
                val count = inflater.inflate(buf)
                if (count == 0) break
                baos.write(buf, 0, count)
                total += count
            }
            inflater.end()
            baos.toString(StandardCharsets.ISO_8859_1.name())
        }.getOrNull()
    }

    private fun pngColorTypeLabel(colorType: Int): String = when (colorType) {
        0 -> "Grayscale"
        2 -> "RGB"
        3 -> "Indexed Palette"
        4 -> "Grayscale + Alpha"
        6 -> "RGBA (Transparency)"
        else -> "Color Type $colorType"
    }

    private fun orientationLabel(orientation: Int): String = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> "Rotated 90° CW"
        ExifInterface.ORIENTATION_ROTATE_180 -> "Rotated 180°"
        ExifInterface.ORIENTATION_ROTATE_270 -> "Rotated 270° CW"
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> "Flipped Horizontally"
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> "Flipped Vertically"
        else -> "Normal"
    }

    companion object {
        private val PNG_SIGNATURE = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )

        internal fun readExactBytes(input: java.io.InputStream, count: Int): ByteArray? {
            val out = ByteArray(count)
            var offset = 0
            while (offset < count) {
                val r = input.read(out, offset, count - offset)
                if (r == -1) return null
                offset += r
            }
            return out
        }

        internal fun skipFully(input: java.io.InputStream, bytes: Long) {
            var remaining = bytes
            while (remaining > 0) {
                val skipped = input.skip(remaining)
                if (skipped <= 0) {
                    if (input.read() == -1) break
                    remaining--
                } else {
                    remaining -= skipped
                }
            }
        }

        internal fun intToLeBytes(v: Int): ByteArray = byteArrayOf(
            (v and 0xFF).toByte(),
            ((v shr 8) and 0xFF).toByte(),
            ((v shr 16) and 0xFF).toByte(),
            ((v shr 24) and 0xFF).toByte()
        )

        internal fun escapeXml(s: String): String = s
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

        internal fun unescapeXml(s: String): String = s
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
    }
}
