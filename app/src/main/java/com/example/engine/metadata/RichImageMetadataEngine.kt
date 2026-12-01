package com.example.engine.metadata

import androidx.exifinterface.media.ExifInterface
import com.example.domain.model.MetadataEditRequest
import com.example.domain.model.MetadataField
import com.example.domain.model.MetadataGroup
import com.example.domain.model.MetadataSnapshot
import com.example.domain.model.MetadataSource
import com.example.domain.model.RemovalOptions
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

/**
 * Wraps [ImageMetadataEngine] (editing, removal and integrity checks are delegated unchanged) and makes the
 * *inspection* list richer, so the viewer shows what online EXIF viewers show:
 *  - every other EXIF tag ExifInterface can read (lens, flash, exposure program, GPS details, ...),
 *  - the readable parts of C2PA content credentials (creator software, AI-generated marker, actions, ...).
 *
 * The extra rows are display-only (not individually removable). They disappear when the file is cleaned,
 * because the delegate already removes whole EXIF blocks and, with the default options, C2PA blocks.
 */
class RichImageMetadataEngine(
    private val delegate: ImageMetadataEngine = ImageMetadataEngine()
) : FormatMetadataEngine {

    override fun supports(extension: String, mimeType: String): Boolean =
        delegate.supports(extension, mimeType)

    override suspend fun inspect(
        file: File,
        originalName: String,
        extension: String,
        mimeType: String
    ): MetadataSnapshot {
        val base = delegate.inspect(file, originalName, extension, mimeType)

        val c2pa = runCatching { readC2pa(file) }.getOrNull()
        val exifExtras = runCatching { readAllExifExtras(file) }.getOrDefault(emptyList())

        val knownKeys = base.fields.map { it.key }.toSet()
        val extras = ArrayList<MetadataField>()
        c2pa?.rows?.forEachIndexed { index, (label, value) ->
            extras += MetadataField(
                key = "c2pa.detail.$index",
                label = label,
                value = value,
                group = MetadataGroup.ADVANCED,
                source = MetadataSource.EMBEDDED,
                isExtended = true
            )
        }
        exifExtras.filter { it.key !in knownKeys }.forEach { extras += it }

        if (extras.isEmpty() && c2pa == null) return base

        val headline = c2pa?.headline
        val fields = base.fields.map { f ->
            if (f.key == "provenance.c2pa" && headline != null) f.copy(value = "Present: $headline") else f
        } + extras

        val warnings = base.warnings.map { w ->
            if (w.code == "C2PA_PRESENT") {
                w.copy(
                    message = "This file contains Content Credentials (C2PA) that record how it was made. " +
                        "Remove Metadata also removes them, which discards that authenticity proof. " +
                        "The readable details are listed below."
                )
            } else w
        }
        return base.copy(fields = fields, warnings = warnings)
    }

    override suspend fun edit(
        inputFile: File,
        outputFile: File,
        extension: String,
        request: MetadataEditRequest
    ) = delegate.edit(inputFile, outputFile, extension, request)

    override suspend fun remove(
        inputFile: File,
        outputFile: File,
        extension: String,
        options: RemovalOptions
    ) = delegate.remove(inputFile, outputFile, extension, options)

    override suspend fun verifyIntegrity(
        originalFile: File,
        outputFile: File,
        extension: String
    ): Boolean = delegate.verifyIntegrity(originalFile, outputFile, extension)

    // ==================== EXIF (everything ExifInterface knows) ====================

    private fun readAllExifExtras(file: File): List<MetadataField> {
        val exif = ExifInterface(file.absolutePath)
        val out = ArrayList<MetadataField>()
        for ((label, tag) in ALL_EXIF) {
            if (tag in SKIPPED_TAGS) continue
            val value = readable(exif.getAttribute(tag)) ?: continue
            if (tag in ZERO_NOISE_TAGS && value == "0") continue
            val isGps = tag.startsWith("GPS")
            out += MetadataField(
                key = "exif.tag.$tag",
                label = label,
                value = value,
                group = if (isGps) MetadataGroup.LOCATION else MetadataGroup.EMBEDDED,
                source = MetadataSource.EMBEDDED,
                isSensitive = isGps,
                isExtended = true
            )
        }
        return out
    }

    private fun readable(v: String?): String? {
        val t = v?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (t.any { it.code < 32 && it != '\n' && it != '\t' }) return "(binary data)"
        return t.take(300)
    }

    // ==================== C2PA ====================

    private class C2paInfo(val rows: List<Pair<String, String>>, val headline: String)

    private fun readC2pa(file: File): C2paInfo? {
        if (file.length() > MAX_SCAN_BYTES) return null
        val bytes = file.readBytes()
        val data = when {
            bytes.size > 8 && u(bytes, 0) == 0x89 && u(bytes, 1) == 0x50 -> pngC2pa(bytes)
            bytes.size > 12 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "RIFF" &&
                String(bytes, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> webpC2pa(bytes)
            bytes.size > 4 && u(bytes, 0) == 0xFF && u(bytes, 1) == 0xD8 -> jpegC2pa(bytes)
            else -> null
        } ?: return null
        val rows = C2paReader.fields(data)
        return C2paInfo(rows, C2paReader.summary(rows, data.size))
    }

    private fun u(b: ByteArray, i: Int): Int = b[i].toInt() and 0xFF

    private fun be32(b: ByteArray, i: Int): Int =
        (u(b, i) shl 24) or (u(b, i + 1) shl 16) or (u(b, i + 2) shl 8) or u(b, i + 3)

    private fun le32(b: ByteArray, i: Int): Int =
        u(b, i) or (u(b, i + 1) shl 8) or (u(b, i + 2) shl 16) or (u(b, i + 3) shl 24)

    private fun pngC2pa(b: ByteArray): ByteArray? {
        var pos = 8
        while (pos + 12 <= b.size) {
            val len = be32(b, pos)
            if (len < 0 || len > b.size - pos - 12) return null
            val type = String(b, pos + 4, 4, Charsets.ISO_8859_1)
            if (type == "caBX" || type == "c2pa") return b.copyOfRange(pos + 8, pos + 8 + len)
            if (type == "IEND") return null
            pos += 12 + len
        }
        return null
    }

    private fun webpC2pa(b: ByteArray): ByteArray? {
        var pos = 12
        while (pos + 8 <= b.size) {
            val size = le32(b, pos + 4)
            if (size < 0 || size > b.size - pos - 8) return null
            val fourCc = String(b, pos, 4, Charsets.ISO_8859_1)
            if (fourCc == "C2PA" || fourCc == "c2pa") return b.copyOfRange(pos + 8, pos + 8 + size)
            pos += 8 + size + (size and 1)
        }
        return null
    }

    /** Re-assembles the JUMBF box that C2PA spreads over one or more JPEG APP11 segments. */
    private fun jpegC2pa(b: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream()
        var found = false
        var pos = 2
        while (pos + 4 <= b.size) {
            if (u(b, pos) != 0xFF) break
            val marker = u(b, pos + 1)
            if (marker == 0xFF) { pos++; continue }
            if (marker == 0xDA || marker == 0xD9) break
            if (marker == 0x01 || marker in 0xD0..0xD8) { pos += 2; continue }
            val len = (u(b, pos + 2) shl 8) or u(b, pos + 3)
            if (len < 2 || pos + 2 + len > b.size) break
            val start = pos + 4
            val end = pos + 2 + len
            // APP11 "JP" segments: 2 bytes "JP", 2 bytes En, 4 bytes sequence number, then the JUMBF box bytes.
            // Continuation segments (sequence > 1) repeat the 8-byte box header, which must be skipped.
            if (marker == 0xEB && end - start >= 9 && u(b, start) == 0x4A && u(b, start + 1) == 0x50) {
                val sequence = be32(b, start + 4)
                val skip = if (sequence <= 1) 8 else 16
                if (end - start > skip) {
                    out.write(b, start + skip, end - start - skip)
                    found = true
                }
            }
            pos = end
        }
        return if (found) out.toByteArray() else null
    }

    companion object {
        private const val MAX_SCAN_BYTES = 48L * 1024 * 1024

        /** Tags the delegate engine already lists with its own friendly rows, plus tags that are never useful to show. */
        private val SKIPPED_TAGS: Set<String> = setOf(
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
            ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL,
            ExifInterface.TAG_BODY_SERIAL_NUMBER, ExifInterface.TAG_CAMERA_OWNER_NAME,
            ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
            ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
            ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_USER_COMMENT,
            ExifInterface.TAG_SOFTWARE, ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_ORIENTATION
        )

        /** ExifInterface reports "0" for these when the file has no real value; showing them adds only noise. */
        private val ZERO_NOISE_TAGS: Set<String> = setOf(
            ExifInterface.TAG_IMAGE_WIDTH, ExifInterface.TAG_IMAGE_LENGTH
        )

        /** Every EXIF tag ExifInterface knows (label to tag name), found from its public TAG_* constants. */
        private val ALL_EXIF: List<Pair<String, String>> by lazy {
            runCatching {
                ExifInterface::class.java.fields
                    .filter {
                        java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                            it.type == String::class.java && it.name.startsWith("TAG_")
                    }
                    .filter { it.name != "TAG_MAKER_NOTE" && it.name != "TAG_XMP" }
                    .mapNotNull { f ->
                        val tag = runCatching { f.get(null) as? String }.getOrNull() ?: return@mapNotNull null
                        val label = f.name.removePrefix("TAG_").lowercase(Locale.ROOT).replace('_', ' ')
                            .replaceFirstChar { it.titlecase(Locale.ROOT) }
                        label to tag
                    }
                    .distinctBy { it.second }
            }.getOrDefault(emptyList())
        }
    }
}
