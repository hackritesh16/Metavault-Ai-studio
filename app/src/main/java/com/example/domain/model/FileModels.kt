package com.example.domain.model

import android.net.Uri
import kotlinx.serialization.Serializable

@Serializable
enum class FileCategory(val displayName: String) {
    ALL("All Files"),
    IMAGE("Images"),
    VIDEO("Videos"),
    AUDIO("Audio"),
    PDF("PDF"),
    DOCUMENT("Documents"),
    OTHER("Other")
}

@Serializable
enum class SortOrder(val displayName: String) {
    DATE_DESC("Newest First"),
    DATE_ASC("Oldest First"),
    NAME_ASC("Name (A–Z)"),
    NAME_DESC("Name (Z–A)"),
    SIZE_DESC("Largest First"),
    SIZE_ASC("Smallest First")
}

@Serializable
enum class BrowserViewMode {
    LIST,
    GRID
}

data class FormatCapability(
    val formatLabel: String,
    val extension: String,
    val category: FileCategory,
    val canInspect: Boolean,
    val canEdit: Boolean,
    val canClean: Boolean,
    val canCompress: Boolean,
    val canConvert: Boolean,
    val losslessClean: Boolean,
    val notes: String
)

data class VaultFileItem(
    val uriString: String,
    val name: String,
    val extension: String,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val category: FileCategory,
    val sourceLabel: String = "Device",
    val capability: FormatCapability = FormatCapabilities.forExtension(extension, mimeType)
) {
    val uri: Uri get() = Uri.parse(uriString)
}

data class StorageOverview(
    val availableBytes: Long,
    val totalBytes: Long,
    val tempCacheBytes: Long,
    val vaultExportsBytes: Long,
    val connectedFolderCount: Int
)

object FormatCapabilities {
    val supportedMatrix: List<FormatCapability> = listOf(
        FormatCapability(
            formatLabel = "JPEG",
            extension = "jpg",
            category = FileCategory.IMAGE,
            canInspect = true,
            canEdit = true,
            canClean = true,
            canCompress = true,
            canConvert = true,
            losslessClean = true,
            notes = "Lossless EXIF, GPS, XMP, IPTC, COM & C2PA segment stripping without pixel recompression."
        ),
        FormatCapability(
            formatLabel = "PNG",
            extension = "png",
            category = FileCategory.IMAGE,
            canInspect = true,
            canEdit = true,
            canClean = true,
            canCompress = true,
            canConvert = true,
            losslessClean = true,
            notes = "Lossless tEXt, zTXt, iTXt, eXIf, tIME & C2PA chunk editing/removal preserving alpha transparency."
        ),
        FormatCapability(
            formatLabel = "WebP",
            extension = "webp",
            category = FileCategory.IMAGE,
            canInspect = true,
            canEdit = true,
            canClean = true,
            canCompress = true,
            canConvert = true,
            losslessClean = true,
            notes = "Lossless RIFF EXIF & XMP chunk editing/removal updating VP8X flags without re-encoding pixels."
        ),
        FormatCapability(
            formatLabel = "MP4",
            extension = "mp4",
            category = FileCategory.VIDEO,
            canInspect = true,
            canEdit = true,
            canClean = true,
            canCompress = true,
            canConvert = false,
            losslessClean = true,
            notes = "Lossless ISO-BMFF container metadata, GPS (©xyz) & timestamp cleaning preserving all tracks, subtitles & rotation. H.264/AAC compression supported."
        ),
        FormatCapability(
            formatLabel = "MOV",
            extension = "mov",
            category = FileCategory.VIDEO,
            canInspect = true,
            canEdit = true,
            canClean = true,
            canCompress = true,
            canConvert = false,
            losslessClean = true,
            notes = "Lossless QuickTime metadata, GPS & timestamp cleaning preserving tracks and rotation. Re-encodes to MP4 when compressed."
        ),
        FormatCapability(
            formatLabel = "MP3",
            extension = "mp3",
            category = FileCategory.AUDIO,
            canInspect = true,
            canEdit = true,
            canClean = true,
            canCompress = true,
            canConvert = false,
            losslessClean = true,
            notes = "Lossless ID3v2.3/2.4 and ID3v1 tag inspection, editing & removal without re-encoding MP3 audio frames. Compresses to AAC M4A."
        ),
        FormatCapability(
            formatLabel = "M4A",
            extension = "m4a",
            category = FileCategory.AUDIO,
            canInspect = true,
            canEdit = true,
            canClean = true,
            canCompress = true,
            canConvert = false,
            losslessClean = true,
            notes = "Lossless MP4/iTunes atom tag inspection, editing & removal preserving audio stream. AAC bitrate compression supported."
        ),
        FormatCapability(
            formatLabel = "FLAC",
            extension = "flac",
            category = FileCategory.AUDIO,
            canInspect = true,
            canEdit = true,
            canClean = true,
            canCompress = true,
            canConvert = false,
            losslessClean = true,
            notes = "Lossless VORBIS_COMMENT and PICTURE block editing/removal preserving FLAC audio frames bit-for-bit. Compresses to AAC M4A."
        ),
        FormatCapability(
            formatLabel = "OGG",
            extension = "ogg",
            category = FileCategory.AUDIO,
            canInspect = true,
            canEdit = true,
            canClean = true,
            canCompress = true,
            canConvert = false,
            losslessClean = true,
            notes = "Lossless VorbisComment/OpusTags inspection, editing & stripping with Ogg page CRC recalculation."
        ),
        FormatCapability(
            formatLabel = "PDF",
            extension = "pdf",
            category = FileCategory.PDF,
            canInspect = true,
            canEdit = true,
            canClean = true,
            canCompress = true,
            canConvert = false,
            losslessClean = true,
            notes = "Info dictionary & XMP inspection, editing & removal via PDFBox. Detects encryption & digital signatures. Lossless stream optimization available."
        ),
        FormatCapability(
            formatLabel = "DOCX",
            extension = "docx",
            category = FileCategory.DOCUMENT,
            canInspect = true,
            canEdit = true,
            canClean = true,
            canCompress = false,
            canConvert = false,
            losslessClean = true,
            notes = "Safe OOXML package editing of docProps/core.xml, app.xml & custom.xml while preserving text, styles, images & formatting."
        ),
        FormatCapability(
            formatLabel = "XLSX",
            extension = "xlsx",
            category = FileCategory.DOCUMENT,
            canInspect = true,
            canEdit = true,
            canClean = true,
            canCompress = false,
            canConvert = false,
            losslessClean = true,
            notes = "Safe OOXML package editing of core & app properties preserving sheets, formulas & charts."
        ),
        FormatCapability(
            formatLabel = "PPTX",
            extension = "pptx",
            category = FileCategory.DOCUMENT,
            canInspect = true,
            canEdit = true,
            canClean = true,
            canCompress = false,
            canConvert = false,
            losslessClean = true,
            notes = "Safe OOXML package editing of core & app properties preserving slides, layouts & media."
        )
    )

    fun detectCategory(extension: String, mimeType: String): FileCategory {
        val ext = extension.lowercase()
        val mime = mimeType.lowercase()
        return when {
            ext in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "tiff", "tif") || mime.startsWith("image/") -> FileCategory.IMAGE
            ext in setOf("mp4", "mov", "m4v", "mkv", "webm", "avi", "3gp") || mime.startsWith("video/") -> FileCategory.VIDEO
            ext in setOf("mp3", "m4a", "flac", "ogg", "oga", "opus", "wav", "aac") || mime.startsWith("audio/") -> FileCategory.AUDIO
            ext == "pdf" || mime == "application/pdf" -> FileCategory.PDF
            ext in setOf("docx", "xlsx", "pptx", "doc", "xls", "ppt", "odt", "ods", "odp", "txt", "rtf", "csv") ||
                mime.contains("officedocument") || mime.contains("msword") || mime.contains("ms-excel") || mime.contains("ms-powerpoint") -> FileCategory.DOCUMENT
            else -> FileCategory.OTHER
        }
    }

    fun forExtension(extension: String, mimeType: String = ""): FormatCapability {
        val ext = extension.lowercase()
        val normalized = when (ext) {
            "jpeg" -> "jpg"
            "m4v" -> "mp4"
            "oga", "opus" -> "ogg"
            else -> ext
        }
        supportedMatrix.find { it.extension == normalized }?.let { return it }

        // Fallback check via MIME type
        val mime = mimeType.lowercase()
        val byMime = when {
            mime == "image/jpeg" -> "jpg"
            mime == "image/png" -> "png"
            mime == "image/webp" -> "webp"
            mime == "video/mp4" -> "mp4"
            mime == "video/quicktime" -> "mov"
            mime == "audio/mpeg" -> "mp3"
            mime == "audio/mp4" || mime == "audio/x-m4a" -> "m4a"
            mime == "audio/flac" || mime == "audio/x-flac" -> "flac"
            mime == "audio/ogg" -> "ogg"
            mime == "application/pdf" -> "pdf"
            mime.contains("wordprocessingml") -> "docx"
            mime.contains("spreadsheetml") -> "xlsx"
            mime.contains("presentationml") -> "pptx"
            else -> null
        }
        if (byMime != null) {
            supportedMatrix.find { it.extension == byMime }?.let { return it }
        }

        val category = detectCategory(ext, mimeType)
        return FormatCapability(
            formatLabel = ext.uppercase().ifBlank { "FILE" },
            extension = ext,
            category = category,
            canInspect = false,
            canEdit = false,
            canClean = false,
            canCompress = false,
            canConvert = false,
            losslessClean = false,
            notes = "This format is not supported for metadata editing or cleaning. Basic file properties only."
        )
    }
}
