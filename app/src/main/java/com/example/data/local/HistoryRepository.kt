package com.example.data.local

import com.example.domain.model.OperationResult
import com.example.domain.model.VerificationStatus
import kotlinx.coroutines.flow.Flow

class HistoryRepository(private val dao: HistoryDao) {
    val allHistory: Flow<List<HistoryEntity>> = dao.observeAll()

    fun recentHistory(limit: Int = 5): Flow<List<HistoryEntity>> = dao.observeRecent(limit)

    fun searchHistory(query: String): Flow<List<HistoryEntity>> =
        if (query.isBlank()) dao.observeAll() else dao.search(query.trim())

    suspend fun recordResult(result: OperationResult): Long {
        val entry = HistoryEntity(
            originalFileName = result.originalFileName,
            outputFileName = result.outputFileName,
            operationType = result.operationType.label,
            fileCategory = result.category.displayName,
            status = if (result.succeeded) "Completed" else "Failed",
            verificationStatus = result.verificationReport?.status?.label
                ?: if (result.succeeded) VerificationStatus.VERIFIED.label else VerificationStatus.FAILED.label,
            timestampMillis = System.currentTimeMillis(),
            originalSizeBytes = result.originalSizeBytes,
            outputSizeBytes = result.outputSizeBytes,
            removedFieldCount = result.verificationReport?.removedFields?.size ?: 0,
            durationMillis = result.durationMillis,
            outputUriString = result.outputUriString.ifBlank { null },
            outputFilePath = result.outputFilePath,
            outputLocationLabel = result.outputDisplayLocation,
            errorSummary = result.errorMessage
        )
        return dao.insert(entry)
    }

    suspend fun deleteEntry(id: Long) = dao.deleteById(id)

    suspend fun clearAll() = dao.clearAll()
}
