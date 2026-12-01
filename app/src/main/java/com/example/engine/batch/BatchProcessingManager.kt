package com.example.engine.batch

import android.content.Context
import com.example.data.files.FileBrowserRepository
import com.example.data.files.OutputExportManager
import com.example.data.local.HistoryRepository
import com.example.domain.model.BatchItemState
import com.example.domain.model.BatchItemStatus
import com.example.domain.model.BatchOperationMode
import com.example.domain.model.BatchSessionState
import com.example.domain.model.CompressionConfig
import com.example.domain.model.OperationResult
import com.example.domain.model.OperationType
import com.example.domain.model.RemovalOptions
import com.example.domain.model.VaultFileItem
import com.example.domain.model.VerificationStatus
import com.example.engine.compression.CompressionEngine
import com.example.engine.metadata.UniversalMetadataEngine
import com.example.engine.metadata.VerificationEngine
import com.example.service.ProcessingForegroundService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import java.io.File

class BatchProcessingManager(
    private val context: Context,
    private val fileBrowserRepository: FileBrowserRepository,
    private val outputExportManager: OutputExportManager,
    private val metadataEngine: UniversalMetadataEngine,
    private val verificationEngine: VerificationEngine,
    private val compressionEngine: CompressionEngine,
    private val historyRepository: HistoryRepository
) {
    private val _session = MutableStateFlow(BatchSessionState())
    val session: StateFlow<BatchSessionState> = _session.asStateFlow()

    private var activeJob: Job? = null
    private var lastRemovalOptions: RemovalOptions = RemovalOptions()
    private var lastImageCompressionConfig: CompressionConfig.Image = CompressionConfig.Image()
    private var lastFolderPreference: String = "Downloads/MetaVault"

    fun startBatch(
        scope: CoroutineScope,
        files: List<VaultFileItem>,
        mode: BatchOperationMode,
        removalOptions: RemovalOptions = RemovalOptions(),
        imageCompressionConfig: CompressionConfig.Image = CompressionConfig.Image(),
        folderPreference: String = "Downloads/MetaVault"
    ) {
        activeJob?.cancel()
        lastRemovalOptions = removalOptions
        lastImageCompressionConfig = imageCompressionConfig
        lastFolderPreference = folderPreference

        _session.value = BatchSessionState(
            mode = mode,
            items = files.map { BatchItemState(file = it) },
            isRunning = true,
            isCancelled = false,
            startedAtMillis = System.currentTimeMillis(),
            finishedAtMillis = null
        )

        activeJob = scope.launch {
            runIndices(files.indices.toList())
        }
    }

    fun retryFailed(scope: CoroutineScope) {
        val current = _session.value
        if (current.isRunning) return
        val failedIndices = current.items.mapIndexedNotNull { idx, item ->
            if (item.status == BatchItemStatus.FAILED || item.status == BatchItemStatus.CANCELLED) idx else null
        }
        if (failedIndices.isEmpty()) return

        _session.update { state ->
            state.copy(
                isRunning = true,
                isCancelled = false,
                finishedAtMillis = null,
                items = state.items.mapIndexed { idx, item ->
                    if (idx in failedIndices) item.copy(status = BatchItemStatus.PENDING, progress = 0f, errorMessage = null)
                    else item
                }
            )
        }

        activeJob = scope.launch {
            runIndices(failedIndices)
        }
    }

    fun cancelBatch() {
        activeJob?.cancel()
        _session.update { state ->
            state.copy(
                isRunning = false,
                isCancelled = true,
                finishedAtMillis = System.currentTimeMillis(),
                items = state.items.map { item ->
                    if (item.status == BatchItemStatus.PENDING ||
                        item.status == BatchItemStatus.PROCESSING ||
                        item.status == BatchItemStatus.VERIFYING
                    ) {
                        item.copy(status = BatchItemStatus.CANCELLED, errorMessage = "Cancelled by user")
                    } else item
                }
            )
        }
        ProcessingForegroundService.stop(context)
    }

    private suspend fun runIndices(indices: List<Int>) {
        val mode = _session.value.mode
        try {
            ProcessingForegroundService.startOrUpdate(
                context,
                "MetaVault ${mode.label}",
                "Processing ${indices.size} file(s)…",
                0
            )

            for ((stepIdx, itemIdx) in indices.withIndex()) {
                coroutineContext.ensureActive()
                val item = _session.value.items.getOrNull(itemIdx) ?: continue
                val pct = ((stepIdx.toFloat() / indices.size.coerceAtLeast(1)) * 100).toInt()
                ProcessingForegroundService.startOrUpdate(
                    context,
                    "MetaVault ${mode.label} (${stepIdx + 1}/${indices.size})",
                    item.file.name,
                    pct
                )
                processSingleItem(itemIdx, item.file, mode)
            }
        } catch (_: CancellationException) {
            // Marked cancelled in cancelBatch()
        } finally {
            _session.update { it.copy(isRunning = false, finishedAtMillis = System.currentTimeMillis()) }
            ProcessingForegroundService.stop(context)
        }
    }

    private suspend fun processSingleItem(index: Int, file: VaultFileItem, mode: BatchOperationMode) {
        updateItem(index) { it.copy(status = BatchItemStatus.PROCESSING, progress = 0.15f, errorMessage = null) }
        val startMs = System.currentTimeMillis()
        var stagedInput: File? = null
        var tempOut: File? = null

        try {
            stagedInput = fileBrowserRepository.stageToTempFile(file.uri, file.extension)
            val beforeSnapshot = metadataEngine.inspect(stagedInput, file.name, file.extension, file.mimeType)

            when (mode) {
                BatchOperationMode.INSPECT -> {
                    updateItem(index) {
                        it.copy(
                            status = BatchItemStatus.VERIFIED,
                            progress = 1f,
                            snapshot = beforeSnapshot
                        )
                    }
                }
                BatchOperationMode.CLEAN_METADATA -> {
                    if (!file.capability.canClean) {
                        throw UnsupportedOperationException("Metadata cleaning not supported for .${file.extension}")
                    }
                    if (beforeSnapshot.isEncrypted) {
                        throw IllegalStateException("Password-protected file skipped for safety.")
                    }
                    if (beforeSnapshot.isDigitallySigned && !lastRemovalOptions.confirmSignedPdfModification) {
                        throw IllegalStateException("Digitally signed PDF requires individual confirmation.")
                    }

                    tempOut = fileBrowserRepository.createTempOutputFile("batch_clean", file.extension)
                    updateItem(index) { it.copy(progress = 0.45f) }
                    metadataEngine.remove(stagedInput, tempOut, file.extension, file.mimeType, lastRemovalOptions)

                    updateItem(index) { it.copy(status = BatchItemStatus.VERIFYING, progress = 0.78f) }
                    val (afterSnapshot, report) = verificationEngine.verifyRemoval(
                        originalFile = stagedInput,
                        outputFile = tempOut,
                        originalName = file.name,
                        extension = file.extension,
                        mimeType = file.mimeType,
                        beforeSnapshot = beforeSnapshot,
                        options = lastRemovalOptions
                    )

                    if (report.status == VerificationStatus.FAILED) {
                        throw IllegalStateException(report.summaryMessage)
                    }

                    val exported = outputExportManager.exportProcessedFile(
                        tempVerifiedFile = tempOut,
                        originalFileName = file.name,
                        outputSuffix = "cleaned",
                        targetExtension = file.extension,
                        mimeType = file.mimeType,
                        folderPreference = lastFolderPreference
                    )
                    val opResult = OperationResult(
                        operationType = OperationType.BATCH_CLEAN,
                        originalFileName = file.name,
                        originalUriString = file.uriString,
                        outputFileName = exported.outputFileName,
                        outputUriString = exported.contentUriString,
                        outputFilePath = exported.localFilePath,
                        outputDisplayLocation = exported.displayLocation,
                        originalSizeBytes = stagedInput.length(),
                        outputSizeBytes = exported.sizeBytes,
                        durationMillis = System.currentTimeMillis() - startMs,
                        category = file.category,
                        verificationReport = report,
                        beforeSnapshot = beforeSnapshot,
                        afterSnapshot = afterSnapshot,
                        succeeded = true
                    )
                    historyRepository.recordResult(opResult)
                    updateItem(index) {
                        it.copy(status = BatchItemStatus.VERIFIED, progress = 1f, result = opResult, snapshot = afterSnapshot)
                    }
                }
                BatchOperationMode.COMPRESS -> {
                    if (!file.capability.canCompress) {
                        throw UnsupportedOperationException("Compression not supported for .${file.extension}")
                    }
                    val config: CompressionConfig = when (file.category) {
                        com.example.domain.model.FileCategory.IMAGE -> lastImageCompressionConfig
                        com.example.domain.model.FileCategory.VIDEO -> CompressionConfig.Video()
                        com.example.domain.model.FileCategory.AUDIO -> CompressionConfig.Audio()
                        com.example.domain.model.FileCategory.PDF -> CompressionConfig.Pdf()
                        else -> throw UnsupportedOperationException("Compression not supported for ${file.category.displayName}")
                    }
                    val output = compressionEngine.compress(
                        inputFile = stagedInput,
                        tempOutputFactory = { ext ->
                            fileBrowserRepository.createTempOutputFile("batch_cmp", ext).also { tempOut = it }
                        },
                        inputExtension = file.extension,
                        config = config
                    ) { _, frac, _ ->
                        if (frac != null) {
                            updateItem(index) { it.copy(progress = (0.15f + frac * 0.70f).coerceIn(0f, 0.90f)) }
                        }
                    }

                    updateItem(index) { it.copy(status = BatchItemStatus.VERIFYING, progress = 0.92f) }
                    if (!output.outputFile.exists() || output.outputFile.length() == 0L) {
                        throw IllegalStateException("Compressed output verification failed.")
                    }

                    val exported = outputExportManager.exportProcessedFile(
                        tempVerifiedFile = output.outputFile,
                        originalFileName = file.name,
                        outputSuffix = "compressed",
                        targetExtension = output.outputExtension,
                        mimeType = output.outputMimeType,
                        folderPreference = lastFolderPreference
                    )
                    val opResult = OperationResult(
                        operationType = OperationType.BATCH_COMPRESS,
                        originalFileName = file.name,
                        originalUriString = file.uriString,
                        outputFileName = exported.outputFileName,
                        outputUriString = exported.contentUriString,
                        outputFilePath = exported.localFilePath,
                        outputDisplayLocation = exported.displayLocation,
                        originalSizeBytes = stagedInput.length(),
                        outputSizeBytes = exported.sizeBytes,
                        durationMillis = System.currentTimeMillis() - startMs,
                        category = file.category,
                        verificationReport = null,
                        notes = output.notes,
                        succeeded = true
                    )
                    historyRepository.recordResult(opResult)
                    updateItem(index) { it.copy(status = BatchItemStatus.VERIFIED, progress = 1f, result = opResult) }
                }
            }
        } catch (ce: CancellationException) {
            updateItem(index) { it.copy(status = BatchItemStatus.CANCELLED, errorMessage = "Cancelled") }
            throw ce
        } catch (t: Throwable) {
            updateItem(index) {
                it.copy(
                    status = BatchItemStatus.FAILED,
                    progress = 1f,
                    errorMessage = t.message ?: "Processing failed"
                )
            }
        } finally {
            stagedInput?.delete()
            tempOut?.delete()
        }
    }

    private fun updateItem(index: Int, transform: (BatchItemState) -> BatchItemState) {
        _session.update { state ->
            if (index !in state.items.indices) return@update state
            val mutable = state.items.toMutableList()
            mutable[index] = transform(mutable[index])
            state.copy(items = mutable)
        }
    }
}
