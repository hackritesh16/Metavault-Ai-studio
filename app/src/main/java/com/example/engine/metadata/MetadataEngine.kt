package com.example.engine.metadata

import com.example.domain.model.FileCategory
import com.example.domain.model.FormatCapabilities
import com.example.domain.model.MetadataEditRequest
import com.example.domain.model.MetadataField
import com.example.domain.model.MetadataGroup
import com.example.domain.model.MetadataSnapshot
import com.example.domain.model.MetadataSource
import com.example.domain.model.RemovalOptions
import com.example.domain.model.VerificationReport
import com.example.domain.model.VerificationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

interface FormatMetadataEngine {
    fun supports(extension: String, mimeType: String): Boolean

    suspend fun inspect(
        file: File,
        originalName: String,
        extension: String,
        mimeType: String
    ): MetadataSnapshot

    suspend fun edit(
        inputFile: File,
        outputFile: File,
        extension: String,
        request: MetadataEditRequest
    )

    suspend fun remove(
        inputFile: File,
        outputFile: File,
        extension: String,
        options: RemovalOptions
    )

    suspend fun verifyIntegrity(
        originalFile: File,
        outputFile: File,
        extension: String
    ): Boolean
}

class UniversalMetadataEngine(
    private val engines: List<FormatMetadataEngine>
) {
    fun findEngine(extension: String, mimeType: String): FormatMetadataEngine? =
        engines.firstOrNull { it.supports(extension, mimeType) }

    suspend fun inspect(
        file: File,
        originalName: String,
        extension: String,
        mimeType: String
    ): MetadataSnapshot = withContext(Dispatchers.IO) {
        if (!file.exists()) {
            throw IllegalStateException("Source file could not be accessed.")
        }
        val engine = findEngine(extension, mimeType)
        if (engine != null) {
            return@withContext engine.inspect(file, originalName, extension, mimeType)
        }

        val category = FormatCapabilities.detectCategory(extension, mimeType)
        MetadataSnapshot(
            fileName = originalName,
            formatLabel = extension.uppercase().ifBlank { "UNKNOWN" },
            category = category,
            fileSizeBytes = file.length(),
            fields = listOf(
                MetadataField(
                    key = "file.name",
                    label = "File Name",
                    value = originalName,
                    group = MetadataGroup.FILE_PROPERTIES,
                    source = MetadataSource.DERIVED
                ),
                MetadataField(
                    key = "file.size",
                    label = "File Size",
                    value = formatFileSize(file.length()),
                    group = MetadataGroup.FILE_PROPERTIES,
                    source = MetadataSource.DERIVED
                ),
                MetadataField(
                    key = "file.mime",
                    label = "MIME Type",
                    value = mimeType.ifBlank { "application/octet-stream" },
                    group = MetadataGroup.FILE_PROPERTIES,
                    source = MetadataSource.DERIVED
                )
            ),
            unsupportedReason = "Format '.${extension.lowercase()}' is not supported for deep metadata inspection or modification. Supported formats: JPG, PNG, WebP, MP4, MOV, MP3, M4A, FLAC, OGG, PDF, DOCX, XLSX, PPTX."
        )
    }

    suspend fun edit(
        inputFile: File,
        outputFile: File,
        extension: String,
        mimeType: String,
        request: MetadataEditRequest
    ) = withContext(Dispatchers.IO) {
        val engine = findEngine(extension, mimeType)
            ?: throw UnsupportedOperationException("Metadata editing is not supported for .$extension files.")
        engine.edit(inputFile, outputFile, extension, request)
    }

    suspend fun remove(
        inputFile: File,
        outputFile: File,
        extension: String,
        mimeType: String,
        options: RemovalOptions
    ) = withContext(Dispatchers.IO) {
        val engine = findEngine(extension, mimeType)
            ?: throw UnsupportedOperationException("Metadata removal is not supported for .$extension files.")
        engine.remove(inputFile, outputFile, extension, options)
    }

    suspend fun verifyIntegrity(
        originalFile: File,
        outputFile: File,
        extension: String,
        mimeType: String
    ): Boolean = withContext(Dispatchers.IO) {
        if (!outputFile.exists() || outputFile.length() == 0L) return@withContext false
        val engine = findEngine(extension, mimeType) ?: return@withContext false
        runCatching { engine.verifyIntegrity(originalFile, outputFile, extension) }.getOrDefault(false)
    }
}

class VerificationEngine(
    private val metadataEngine: UniversalMetadataEngine
) {
    /**
     * Reopens the saved output file, inspects its actual metadata, verifies file structure,
     * and computes a truthful VerificationReport comparing before vs after.
     */
    suspend fun verifyRemoval(
        originalFile: File,
        outputFile: File,
        originalName: String,
        extension: String,
        mimeType: String,
        beforeSnapshot: MetadataSnapshot,
        options: RemovalOptions
    ): Pair<MetadataSnapshot, VerificationReport> = withContext(Dispatchers.IO) {
        if (!outputFile.exists() || outputFile.length() == 0L) {
            throw IllegalStateException("Verification failed: output file was not written or is empty.")
        }

        val integrityOk = metadataEngine.verifyIntegrity(originalFile, outputFile, extension, mimeType)
        val afterSnapshot = metadataEngine.inspect(outputFile, outputFile.name, extension, mimeType)

        val beforeEmbedded = beforeSnapshot.embeddedFields
        val afterEmbedded = afterSnapshot.embeddedFields
        val afterMap = afterEmbedded.associateBy { it.key }

        val removed = beforeEmbedded.filter { before ->
            val after = afterMap[before.key]
            after == null || after.value.isBlank()
        }

        val modified = beforeEmbedded.mapNotNull { before ->
            val after = afterMap[before.key]
            if (after != null && after.value != before.value && after.value.isNotBlank()) {
                before to after
            } else null
        }

        // Check if any field the user explicitly asked to remove STILL remains
        val expectedRemovedRemaining = afterEmbedded.filter { afterField ->
            afterField.removable &&
                afterField.removalCategory != null &&
                options.includes(afterField.removalCategory) &&
                beforeEmbedded.any { it.key == afterField.key }
        }

        val status = when {
            !integrityOk -> VerificationStatus.FAILED
            expectedRemovedRemaining.isEmpty() -> VerificationStatus.VERIFIED
            removed.isNotEmpty() -> VerificationStatus.PARTIALLY_VERIFIED
            else -> VerificationStatus.FAILED
        }

        val summary = when (status) {
            VerificationStatus.VERIFIED -> {
                if (removed.isEmpty() && beforeEmbedded.isEmpty()) {
                    "Verified: File structure intact. No removable embedded metadata was present."
                } else {
                    "Verified: Reopened output confirmed ${removed.size} metadata field(s) removed and file integrity preserved."
                }
            }
            VerificationStatus.PARTIALLY_VERIFIED ->
                "Partially verified: ${removed.size} field(s) removed, but ${expectedRemovedRemaining.size} requested field(s) could not be stripped safely."
            VerificationStatus.FAILED ->
                if (!integrityOk) "Verification failed: Output file integrity check failed."
                else "Verification failed: Requested metadata fields remain in the output file."
            VerificationStatus.UNVERIFIED -> "Output could not be verified."
        }

        afterSnapshot to VerificationReport(
            status = status,
            removedFields = removed,
            modifiedFields = modified,
            remainingEmbeddedFields = afterEmbedded,
            unverifiedFields = expectedRemovedRemaining,
            structuralIntegrityOk = integrityOk,
            summaryMessage = summary
        )
    }

    suspend fun verifyEdit(
        originalFile: File,
        outputFile: File,
        extension: String,
        mimeType: String,
        beforeSnapshot: MetadataSnapshot,
        request: MetadataEditRequest
    ): Pair<MetadataSnapshot, VerificationReport> = withContext(Dispatchers.IO) {
        if (!outputFile.exists() || outputFile.length() == 0L) {
            throw IllegalStateException("Verification failed: edited output file is missing or empty.")
        }

        val integrityOk = metadataEngine.verifyIntegrity(originalFile, outputFile, extension, mimeType)
        val afterSnapshot = metadataEngine.inspect(outputFile, outputFile.name, extension, mimeType)

        val beforeMap = beforeSnapshot.embeddedFields.associateBy { it.key }
        val afterMap = afterSnapshot.embeddedFields.associateBy { it.key }

        val modified = mutableListOf<Pair<MetadataField, MetadataField>>()
        val removed = mutableListOf<MetadataField>()
        val unverified = mutableListOf<MetadataField>()

        for ((key, desiredRaw) in request.updates) {
            val desired = desiredRaw.trim()
            val beforeField = beforeMap[key]
            val afterField = afterMap[key]

            if (desired.isEmpty()) {
                if (afterField == null || afterField.value.isBlank()) {
                    if (beforeField != null) removed.add(beforeField)
                } else {
                    unverified.add(afterField)
                }
            } else {
                if (afterField != null && afterField.value.trim() == desired) {
                    val syntheticBefore = beforeField ?: afterField.copy(value = "(empty)")
                    modified.add(syntheticBefore to afterField)
                } else {
                    unverified.add(
                        afterField ?: MetadataField(
                            key = key,
                            label = key,
                            value = desired,
                            group = MetadataGroup.BASIC,
                            source = MetadataSource.EMBEDDED
                        )
                    )
                }
            }
        }

        val status = when {
            !integrityOk -> VerificationStatus.FAILED
            unverified.isEmpty() -> VerificationStatus.VERIFIED
            modified.isNotEmpty() || removed.isNotEmpty() -> VerificationStatus.PARTIALLY_VERIFIED
            else -> VerificationStatus.FAILED
        }

        val summary = when (status) {
            VerificationStatus.VERIFIED ->
                "Verified: Reopened output confirmed ${modified.size} updated and ${removed.size} cleared field(s)."
            VerificationStatus.PARTIALLY_VERIFIED ->
                "Partially verified: ${modified.size + removed.size} change(s) confirmed; ${unverified.size} field(s) did not match."
            else ->
                if (!integrityOk) "Verification failed: Edited file failed structural validation."
                else "Verification failed: Requested metadata edits were not persisted in the reopened output."
        }

        afterSnapshot to VerificationReport(
            status = status,
            removedFields = removed,
            modifiedFields = modified,
            remainingEmbeddedFields = afterSnapshot.embeddedFields,
            unverifiedFields = unverified,
            structuralIntegrityOk = integrityOk,
            summaryMessage = summary
        )
    }
}

fun formatFileSize(bytes: Long): String {
    if (bytes < 0L) return "0 B"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(java.util.Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(java.util.Locale.US, "%.2f MB", mb)
    val gb = mb / 1024.0
    return String.format(java.util.Locale.US, "%.2f GB", gb)
}
