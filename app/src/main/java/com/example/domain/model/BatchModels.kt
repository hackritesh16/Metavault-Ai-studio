package com.example.domain.model

enum class BatchOperationMode(val label: String) {
    INSPECT("Inspect Batch"),
    CLEAN_METADATA("Clean Metadata"),
    COMPRESS("Compress Files")
}

enum class BatchItemStatus(val label: String) {
    PENDING("Queued"),
    PROCESSING("Processing"),
    VERIFYING("Verifying"),
    VERIFIED("Verified"),
    FAILED("Failed"),
    CANCELLED("Cancelled")
}

data class BatchItemState(
    val file: VaultFileItem,
    val status: BatchItemStatus = BatchItemStatus.PENDING,
    val progress: Float = 0f,
    val result: OperationResult? = null,
    val snapshot: MetadataSnapshot? = null,
    val errorMessage: String? = null
)

data class BatchSessionState(
    val mode: BatchOperationMode = BatchOperationMode.CLEAN_METADATA,
    val items: List<BatchItemState> = emptyList(),
    val isRunning: Boolean = false,
    val isCancelled: Boolean = false,
    val startedAtMillis: Long = 0L,
    val finishedAtMillis: Long? = null
) {
    val totalCount: Int get() = items.size
    val completedCount: Int get() = items.count { it.status == BatchItemStatus.VERIFIED }
    val failedCount: Int get() = items.count { it.status == BatchItemStatus.FAILED }
    val processedCount: Int
        get() = items.count {
            it.status == BatchItemStatus.VERIFIED ||
                it.status == BatchItemStatus.FAILED ||
                it.status == BatchItemStatus.CANCELLED
        }
    val overallProgress: Float
        get() = if (items.isEmpty()) 0f else items.map { it.progress }.average().toFloat().coerceIn(0f, 1f)
}
