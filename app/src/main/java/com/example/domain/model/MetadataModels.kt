package com.example.domain.model

enum class MetadataGroup(val displayName: String, val sortIndex: Int) {
    BASIC("Basic Information", 0),
    FILE_PROPERTIES("File Properties", 1),
    LOCATION("Location & GPS", 2),
    DEVICE("Device & Camera", 3),
    CREATION("Creation & Timestamps", 4),
    AUTHOR("Author & Ownership", 5),
    SOFTWARE("Software & Encoder", 6),
    EMBEDDED("Embedded Properties", 7),
    TECHNICAL("Technical Media Info", 8),
    ADVANCED("Advanced & Provenance", 9)
}

enum class MetadataSource(val badgeLabel: String) {
    EMBEDDED("Embedded"),
    DERIVED("Technical")
}

enum class RemovalCategory(val displayName: String, val description: String) {
    GPS_LOCATION("GPS & Location", "Coordinates, altitude, GPS timestamps, location tags"),
    TIMESTAMPS("Timestamps", "Date taken, creation date, modification date where safe"),
    DEVICE_CAMERA("Device & Camera", "Make, model, serial numbers, lens, exposure settings"),
    AUTHOR_OWNERSHIP("Author & Ownership", "Author, artist, creator, company, manager, copyright"),
    SOFTWARE_ENCODER("Software & Encoder", "Editing apps, encoder strings, producer, OS identifiers"),
    COMMENTS_TEXT("Comments & Notes", "User comments, descriptions, keywords, lyrics, custom tags"),
    EMBEDDED_BLOCKS("Embedded Blocks", "XMP, IPTC, thumbnails, artwork, custom metadata streams"),
    PROVENANCE_C2PA("C2PA Provenance", "Cryptographic content authenticity credentials (requires explicit opt-in)")
}

data class MetadataField(
    val key: String,
    val label: String,
    val value: String,
    val group: MetadataGroup,
    val source: MetadataSource,
    val editable: Boolean = false,
    val removable: Boolean = false,
    val removalCategory: RemovalCategory? = null,
    val isSensitive: Boolean = false,
    val isExtended: Boolean = false,
    val nonRemovableReason: String? = null
)

data class MetadataWarning(
    val title: String,
    val message: String,
    val isBlocking: Boolean = false,
    val requiresExplicitConsent: Boolean = false,
    val code: String = ""
)

data class MetadataSnapshot(
    val fileName: String,
    val formatLabel: String,
    val category: FileCategory,
    val fileSizeBytes: Long,
    val fields: List<MetadataField>,
    val warnings: List<MetadataWarning> = emptyList(),
    val isEncrypted: Boolean = false,
    val isDigitallySigned: Boolean = false,
    val hasC2paProvenance: Boolean = false,
    val structuralSummary: Map<String, String> = emptyMap(),
    val unsupportedReason: String? = null
) {
    val embeddedFields: List<MetadataField>
        get() = fields.filter { it.source == MetadataSource.EMBEDDED }

    val removableFields: List<MetadataField>
        get() = fields.filter { it.removable }

    val editableFields: List<MetadataField>
        get() = fields.filter { it.editable }

    val sensitiveCount: Int
        get() = fields.count { it.isSensitive && it.source == MetadataSource.EMBEDDED }

    val hasLocationData: Boolean
        get() = fields.any { it.removalCategory == RemovalCategory.GPS_LOCATION && it.source == MetadataSource.EMBEDDED }
}

data class RemovalOptions(
    val removeAllSupported: Boolean = true,
    val categories: Set<RemovalCategory> = setOf(
        RemovalCategory.GPS_LOCATION,
        RemovalCategory.TIMESTAMPS,
        RemovalCategory.DEVICE_CAMERA,
        RemovalCategory.AUTHOR_OWNERSHIP,
        RemovalCategory.SOFTWARE_ENCODER,
        RemovalCategory.COMMENTS_TEXT,
        RemovalCategory.EMBEDDED_BLOCKS
    ),
    val removeC2paProvenance: Boolean = false,
    val confirmSignedPdfModification: Boolean = false,
    val preserveOrientation: Boolean = true
) {
    fun includes(category: RemovalCategory): Boolean {
        if (category == RemovalCategory.PROVENANCE_C2PA) return removeC2paProvenance
        return removeAllSupported || category in categories
    }
}

data class MetadataEditRequest(
    val updates: Map<String, String>,
    val confirmSignedPdfModification: Boolean = false
)

enum class VerificationStatus(val label: String) {
    VERIFIED("Verified"),
    PARTIALLY_VERIFIED("Partially Verified"),
    FAILED("Verification Failed"),
    UNVERIFIED("Unverified")
}

data class VerificationReport(
    val status: VerificationStatus,
    val removedFields: List<MetadataField>,
    val modifiedFields: List<Pair<MetadataField, MetadataField>>,
    val remainingEmbeddedFields: List<MetadataField>,
    val unverifiedFields: List<MetadataField>,
    val structuralIntegrityOk: Boolean,
    val summaryMessage: String
)

enum class OperationType(val label: String) {
    CLEAN_METADATA("Clean Metadata"),
    EDIT_METADATA("Edit Metadata"),
    COMPRESS("Compress"),
    CONVERT("Convert Format"),
    BATCH_CLEAN("Batch Clean"),
    BATCH_COMPRESS("Batch Compress")
}

data class OperationResult(
    val id: String = java.util.UUID.randomUUID().toString(),
    val operationType: OperationType,
    val originalFileName: String,
    val originalUriString: String,
    val outputFileName: String,
    val outputUriString: String,
    val outputFilePath: String?,
    val outputDisplayLocation: String,
    val originalSizeBytes: Long,
    val outputSizeBytes: Long,
    val durationMillis: Long,
    val category: FileCategory,
    val verificationReport: VerificationReport?,
    val beforeSnapshot: MetadataSnapshot? = null,
    val afterSnapshot: MetadataSnapshot? = null,
    val notes: List<String> = emptyList(),
    val succeeded: Boolean = true,
    val errorMessage: String? = null
) {
    val sizeDeltaBytes: Long get() = outputSizeBytes - originalSizeBytes
    val savingsPercent: Float
        get() = if (originalSizeBytes > 0L) {
            ((originalSizeBytes - outputSizeBytes).toFloat() / originalSizeBytes.toFloat()) * 100f
        } else 0f
}
