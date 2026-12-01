package com.example.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.files.PermissionSummary
import com.example.data.local.HistoryEntity
import com.example.di.AppContainer
import com.example.domain.model.AppFontStyle
import com.example.domain.model.BatchOperationMode
import com.example.domain.model.BatchSessionState
import com.example.domain.model.BrowserViewMode
import com.example.domain.model.CompressionConfig
import com.example.domain.model.FileCategory
import com.example.domain.model.MetadataEditRequest
import com.example.domain.model.MetadataSnapshot
import com.example.domain.model.OperationResult
import com.example.domain.model.OperationType
import com.example.domain.model.ProcessingProgress
import com.example.domain.model.RemovalOptions
import com.example.domain.model.SortOrder
import com.example.domain.model.StorageOverview
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserSettings
import com.example.domain.model.VaultFileItem
import com.example.domain.model.VerificationStatus
import com.example.domain.model.WallpaperPreset
import com.example.service.ProcessingForegroundService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class BrowserUiState(
    val files: List<VaultFileItem> = emptyList(),
    val isScanning: Boolean = false,
    val selectedCategory: FileCategory = FileCategory.ALL,
    val searchQuery: String = "",
    val sortOrder: SortOrder = SortOrder.DATE_DESC,
    val viewMode: BrowserViewMode = BrowserViewMode.LIST,
    val selectedUris: Set<String> = emptySet(),
    val lastScanError: String? = null
) {
    val filteredFiles: List<VaultFileItem>
        get() {
            val base = files.filter { item ->
                val catMatch = selectedCategory == FileCategory.ALL || item.category == selectedCategory
                val queryMatch = searchQuery.isBlank() ||
                    item.name.contains(searchQuery, ignoreCase = true) ||
                    item.extension.contains(searchQuery, ignoreCase = true)
                catMatch && queryMatch
            }
            return when (sortOrder) {
                SortOrder.DATE_DESC -> base.sortedByDescending { it.lastModifiedMillis }
                SortOrder.DATE_ASC -> base.sortedBy { it.lastModifiedMillis }
                SortOrder.NAME_ASC -> base.sortedBy { it.name.lowercase() }
                SortOrder.NAME_DESC -> base.sortedByDescending { it.name.lowercase() }
                SortOrder.SIZE_DESC -> base.sortedByDescending { it.sizeBytes }
                SortOrder.SIZE_ASC -> base.sortedBy { it.sizeBytes }
            }
        }

    val categoryCounts: Map<FileCategory, Int>
        get() = mapOf(
            FileCategory.IMAGE to files.count { it.category == FileCategory.IMAGE },
            FileCategory.VIDEO to files.count { it.category == FileCategory.VIDEO },
            FileCategory.AUDIO to files.count { it.category == FileCategory.AUDIO },
            FileCategory.PDF to files.count { it.category == FileCategory.PDF },
            FileCategory.DOCUMENT to files.count { it.category == FileCategory.DOCUMENT }
        )

    val selectedFiles: List<VaultFileItem>
        get() = files.filter { it.uriString in selectedUris }
}

data class InspectorUiState(
    val activeFile: VaultFileItem? = null,
    val isLoading: Boolean = false,
    val snapshot: MetadataSnapshot? = null,
    val errorMessage: String? = null,
    val showExtendedData: Boolean = false
)

sealed interface UiNavigationEvent {
    data object OpenMetadataInspector : UiNavigationEvent
    data object OpenCompressionSettings : UiNavigationEvent
    data class OpenProcessingWindow(val isCompression: Boolean) : UiNavigationEvent
    data object OpenResultComparison : UiNavigationEvent
    data object OpenBatchProcessing : UiNavigationEvent
    data class SwitchTab(val tabIndex: Int) : UiNavigationEvent
    data class ShowMessage(val message: String) : UiNavigationEvent
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MetaVaultViewModel(
    private val appContext: Context,
    private val container: AppContainer
) : ViewModel() {

    val settings: StateFlow<UserSettings> = container.settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    private val _historySearch = MutableStateFlow("")
    val historySearch: StateFlow<String> = _historySearch.asStateFlow()

    val historyItems: StateFlow<List<HistoryEntity>> = _historySearch
        .flatMapLatest { q -> container.historyRepository.searchHistory(q) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentHistory: StateFlow<List<HistoryEntity>> = container.historyRepository.recentHistory(4)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val batchSession: StateFlow<BatchSessionState> = container.batchProcessingManager.session

    private val _browserState = MutableStateFlow(BrowserUiState())
    val browserState: StateFlow<BrowserUiState> = _browserState.asStateFlow()

    private val _inspectorState = MutableStateFlow(InspectorUiState())
    val inspectorState: StateFlow<InspectorUiState> = _inspectorState.asStateFlow()

    private val _compressionTarget = MutableStateFlow<VaultFileItem?>(null)
    val compressionTarget: StateFlow<VaultFileItem?> = _compressionTarget.asStateFlow()

    private val _processingProgress = MutableStateFlow<ProcessingProgress?>(null)
    val processingProgress: StateFlow<ProcessingProgress?> = _processingProgress.asStateFlow()

    private val _activeResult = MutableStateFlow<OperationResult?>(null)
    val activeResult: StateFlow<OperationResult?> = _activeResult.asStateFlow()

    private val _storageOverview = MutableStateFlow(StorageOverview(0L, 0L, 0L, 0L, 0))
    val storageOverview: StateFlow<StorageOverview> = _storageOverview.asStateFlow()

    private val _permissionSummary = MutableStateFlow(container.permissionCoordinator.getSummary())
    val permissionSummary: StateFlow<PermissionSummary> = _permissionSummary.asStateFlow()

    private val _events = MutableSharedFlow<UiNavigationEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<UiNavigationEvent> = _events.asSharedFlow()

    private var activeOperationJob: Job? = null
    private val pickedFilesPool = LinkedHashMap<String, VaultFileItem>()

    init {
        viewModelScope.launch {
            settings.collect { currentSettings ->
                refreshAccessibleFiles(currentSettings.connectedFolderUris)
                refreshStorageAndPermissions(currentSettings.connectedFolderUris.size)
            }
        }
    }

    fun refreshStorageAndPermissions(connectedCount: Int = settings.value.connectedFolderUris.size) {
        viewModelScope.launch {
            _permissionSummary.value = container.permissionCoordinator.getSummary()
            _storageOverview.value = container.fileBrowserRepository.getStorageOverview(connectedCount)
        }
    }

    fun refreshAccessibleFiles(connectedUris: Set<String> = settings.value.connectedFolderUris) {
        viewModelScope.launch {
            _browserState.update { it.copy(isScanning = true, lastScanError = null) }
            try {
                val scanned = container.fileBrowserRepository.scanAccessibleFiles(connectedUris)
                val merged = LinkedHashMap<String, VaultFileItem>()
                pickedFilesPool.values.forEach { merged[it.uriString] = it }
                scanned.forEach { merged[it.uriString] = it }
                _browserState.update {
                    it.copy(
                        files = merged.values.sortedByDescending { f -> f.lastModifiedMillis },
                        isScanning = false
                    )
                }
                refreshStorageAndPermissions(connectedUris.size)
            } catch (t: Throwable) {
                _browserState.update {
                    it.copy(
                        isScanning = false,
                        lastScanError = t.message ?: "Unable to scan connected folders."
                    )
                }
            }
        }
    }

    fun connectSafFolder(treeUri: Uri) {
        viewModelScope.launch {
            container.fileBrowserRepository.persistTreePermission(treeUri)
            container.settingsRepository.addConnectedFolderUri(treeUri.toString())
            _events.tryEmit(UiNavigationEvent.ShowMessage("Folder connected and scanned locally."))
        }
    }

    fun disconnectSafFolder(uriString: String) {
        viewModelScope.launch {
            container.settingsRepository.removeConnectedFolderUri(uriString)
            _events.tryEmit(UiNavigationEvent.ShowMessage("Folder disconnected from MetaVault."))
        }
    }

    // ==================== FILE SELECTION & BROWSER CONTROLS ====================

    fun setBrowserCategory(category: FileCategory) {
        _browserState.update { it.copy(selectedCategory = category) }
    }

    fun openCategoryInBrowser(category: FileCategory) {
        _browserState.update { it.copy(selectedCategory = category) }
        _events.tryEmit(UiNavigationEvent.SwitchTab(1))
    }

    fun setBrowserSearch(query: String) {
        _browserState.update { it.copy(searchQuery = query) }
    }

    fun setBrowserSort(sortOrder: SortOrder) {
        _browserState.update { it.copy(sortOrder = sortOrder) }
    }

    fun toggleBrowserViewMode() {
        _browserState.update {
            it.copy(viewMode = if (it.viewMode == BrowserViewMode.LIST) BrowserViewMode.GRID else BrowserViewMode.LIST)
        }
    }

    fun toggleFileSelection(uriString: String) {
        _browserState.update { state ->
            val next = if (uriString in state.selectedUris) state.selectedUris - uriString else state.selectedUris + uriString
            state.copy(selectedUris = next)
        }
    }

    fun selectAllFiltered() {
        _browserState.update { state ->
            val filteredUris = state.filteredFiles.map { it.uriString }.toSet()
            val allSelected = filteredUris.isNotEmpty() && filteredUris.all { it in state.selectedUris }
            state.copy(selectedUris = if (allSelected) emptySet() else filteredUris)
        }
    }

    fun clearFileSelection() {
        _browserState.update { it.copy(selectedUris = emptySet()) }
    }

    fun onSingleFilePickedForInspect(uri: Uri) {
        viewModelScope.launch {
            val item = container.fileBrowserRepository.resolveUri(uri, "Picked File")
            if (item == null) {
                _events.tryEmit(UiNavigationEvent.ShowMessage("Unable to access the selected file."))
                return@launch
            }
            registerPickedFiles(listOf(item))
            openMetadataInspector(item)
        }
    }

    fun onSingleFilePickedForCompress(uri: Uri) {
        viewModelScope.launch {
            val item = container.fileBrowserRepository.resolveUri(uri, "Picked File")
            if (item == null) {
                _events.tryEmit(UiNavigationEvent.ShowMessage("Unable to access the selected file."))
                return@launch
            }
            registerPickedFiles(listOf(item))
            openCompressionSettings(item)
        }
    }

    fun onMultipleFilesPicked(uris: List<Uri>, immediateBatchMode: BatchOperationMode? = null) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val items = uris.mapNotNull { container.fileBrowserRepository.resolveUri(it, "Picked File") }
            if (items.isEmpty()) {
                _events.tryEmit(UiNavigationEvent.ShowMessage("Could not read selected files."))
                return@launch
            }
            registerPickedFiles(items)
            if (immediateBatchMode != null) {
                startBatchOperation(items, immediateBatchMode)
            } else if (items.size == 1) {
                openMetadataInspector(items.first())
            } else {
                _browserState.update { state ->
                    state.copy(selectedUris = items.map { it.uriString }.toSet())
                }
                _events.tryEmit(UiNavigationEvent.SwitchTab(1))
                _events.tryEmit(UiNavigationEvent.ShowMessage("${items.size} files selected for batch actions."))
            }
        }
    }

    private fun registerPickedFiles(items: List<VaultFileItem>) {
        items.forEach { pickedFilesPool[it.uriString] = it }
        _browserState.update { state ->
            val merged = LinkedHashMap<String, VaultFileItem>()
            state.files.forEach { merged[it.uriString] = it }
            items.forEach { merged[it.uriString] = it }
            state.copy(files = merged.values.sortedByDescending { it.lastModifiedMillis })
        }
    }

    // ==================== WORKFLOW A: METADATA INSPECTION / EDIT / CLEAN ====================

    fun openMetadataInspector(file: VaultFileItem) {
        _inspectorState.value = InspectorUiState(activeFile = file, isLoading = true)
        _events.tryEmit(UiNavigationEvent.OpenMetadataInspector)
        inspectFileInternal(file)
    }

    fun openMetadataInspectorForResultOutput(result: OperationResult) {
        viewModelScope.launch {
            val uri = when {
                !result.outputFilePath.isNullOrBlank() && File(result.outputFilePath).exists() ->
                    Uri.fromFile(File(result.outputFilePath))
                result.outputUriString.isNotBlank() -> Uri.parse(result.outputUriString)
                else -> null
            }
            if (uri == null) {
                _events.tryEmit(UiNavigationEvent.ShowMessage("Output file is no longer accessible."))
                return@launch
            }
            val item = container.fileBrowserRepository.resolveUri(uri, "Vault Output")
            if (item == null) {
                _events.tryEmit(UiNavigationEvent.ShowMessage("Output file could not be opened."))
                return@launch
            }
            openMetadataInspector(item)
        }
    }

    fun openMetadataInspectorForHistory(entry: HistoryEntity) {
        viewModelScope.launch {
            val uri = when {
                !entry.outputFilePath.isNullOrBlank() && File(entry.outputFilePath).exists() ->
                    Uri.fromFile(File(entry.outputFilePath))
                !entry.outputUriString.isNullOrBlank() -> Uri.parse(entry.outputUriString)
                else -> null
            }
            if (uri == null) {
                _events.tryEmit(UiNavigationEvent.ShowMessage("This output file was moved or deleted."))
                return@launch
            }
            val item = container.fileBrowserRepository.resolveUri(uri, "History Output")
            if (item == null) {
                _events.tryEmit(UiNavigationEvent.ShowMessage("This output file is no longer accessible."))
                return@launch
            }
            openMetadataInspector(item)
        }
    }

    private fun inspectFileInternal(file: VaultFileItem) {
        viewModelScope.launch {
            var staged: File? = null
            try {
                staged = container.fileBrowserRepository.stageToTempFile(file.uri, file.extension)
                val snapshot = container.metadataEngine.inspect(
                    file = staged,
                    originalName = file.name,
                    extension = file.extension,
                    mimeType = file.mimeType
                )
                _inspectorState.update {
                    it.copy(isLoading = false, snapshot = snapshot, errorMessage = null)
                }
            } catch (t: Throwable) {
                _inspectorState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = t.message ?: "Failed to read file metadata."
                    )
                }
            } finally {
                staged?.delete()
            }
        }
    }

    fun toggleShowExtendedData() {
        _inspectorState.update { it.copy(showExtendedData = !it.showExtendedData) }
    }

    /**
     * Strict Metadata Removal Flow:
     * MetadataInspector -> ProcessingWindow(isCompression = false) -> Verification -> ResultComparison
     * NEVER routes to CompressionSettings!
     */
    fun runMetadataRemoval(options: RemovalOptions) {
        val file = _inspectorState.value.activeFile ?: return
        val beforeSnapshot = _inspectorState.value.snapshot ?: return
        if (!file.capability.canClean) {
            _events.tryEmit(UiNavigationEvent.ShowMessage("Metadata cleaning is not supported for .${file.extension} files."))
            return
        }

        activeOperationJob?.cancel()
        _events.tryEmit(UiNavigationEvent.OpenProcessingWindow(isCompression = false))

        activeOperationJob = viewModelScope.launch {
            val startedAt = System.currentTimeMillis()
            var staged: File? = null
            var tempOut: File? = null

            val ticker = launch {
                while (isActive) {
                    _processingProgress.update { p ->
                        p?.copy(elapsedMillis = System.currentTimeMillis() - startedAt)
                    }
                    delay(200)
                }
            }

            try {
                _processingProgress.value = ProcessingProgress(
                    fileName = file.name,
                    originalSizeBytes = file.sizeBytes,
                    stage = "Staging file securely…",
                    progressFraction = 0.15f,
                    elapsedMillis = 0L,
                    estimatedRemainingMillis = null,
                    currentOutputSizeBytes = null,
                    isCompressionWorkflow = false
                )

                staged = container.fileBrowserRepository.stageToTempFile(file.uri, file.extension)
                tempOut = container.fileBrowserRepository.createTempOutputFile("cleaned", file.extension)

                _processingProgress.update {
                    it?.copy(
                        originalSizeBytes = staged.length(),
                        stage = "Removing selected embedded metadata…",
                        progressFraction = 0.45f
                    )
                }

                container.metadataEngine.remove(
                    inputFile = staged,
                    outputFile = tempOut,
                    extension = file.extension,
                    mimeType = file.mimeType,
                    options = options
                )

                _processingProgress.update {
                    it?.copy(
                        stage = "Reopening output and verifying metadata…",
                        progressFraction = 0.78f,
                        currentOutputSizeBytes = tempOut.length()
                    )
                }

                val (afterSnapshot, report) = container.verificationEngine.verifyRemoval(
                    originalFile = staged,
                    outputFile = tempOut,
                    originalName = file.name,
                    extension = file.extension,
                    mimeType = file.mimeType,
                    beforeSnapshot = beforeSnapshot,
                    options = options
                )

                if (report.status == VerificationStatus.FAILED) {
                    throw IllegalStateException(report.summaryMessage)
                }

                _processingProgress.update {
                    it?.copy(stage = "Saving verified copy…", progressFraction = 0.94f)
                }

                val exported = container.outputExportManager.exportProcessedFile(
                    tempVerifiedFile = tempOut,
                    originalFileName = file.name,
                    outputSuffix = "cleaned",
                    targetExtension = file.extension,
                    mimeType = file.mimeType,
                    folderPreference = settings.value.defaultOutputFolderName
                )

                val notes = buildList {
                    if (file.capability.losslessClean) {
                        add("Processed losslessly without recompressing visual or audio quality.")
                    }
                    add("Original file was preserved untouched.")
                }

                val result = OperationResult(
                    operationType = OperationType.CLEAN_METADATA,
                    originalFileName = file.name,
                    originalUriString = file.uriString,
                    outputFileName = exported.outputFileName,
                    outputUriString = exported.contentUriString,
                    outputFilePath = exported.localFilePath,
                    outputDisplayLocation = exported.displayLocation,
                    originalSizeBytes = staged.length(),
                    outputSizeBytes = exported.sizeBytes,
                    durationMillis = System.currentTimeMillis() - startedAt,
                    category = file.category,
                    verificationReport = report,
                    beforeSnapshot = beforeSnapshot,
                    afterSnapshot = afterSnapshot,
                    notes = notes,
                    succeeded = true
                )
                container.historyRepository.recordResult(result)
                _activeResult.value = result
                refreshAccessibleFiles()
                _events.tryEmit(UiNavigationEvent.OpenResultComparison)
            } catch (_: CancellationException) {
                _events.tryEmit(UiNavigationEvent.ShowMessage("Metadata cleaning cancelled. Temporary files cleaned up."))
            } catch (t: Throwable) {
                val failResult = OperationResult(
                    operationType = OperationType.CLEAN_METADATA,
                    originalFileName = file.name,
                    originalUriString = file.uriString,
                    outputFileName = "",
                    outputUriString = "",
                    outputFilePath = null,
                    outputDisplayLocation = "Not saved",
                    originalSizeBytes = file.sizeBytes,
                    outputSizeBytes = 0L,
                    durationMillis = System.currentTimeMillis() - startedAt,
                    category = file.category,
                    verificationReport = null,
                    beforeSnapshot = beforeSnapshot,
                    succeeded = false,
                    errorMessage = t.message ?: "Metadata cleaning failed."
                )
                container.historyRepository.recordResult(failResult)
                _activeResult.value = failResult
                _events.tryEmit(UiNavigationEvent.OpenResultComparison)
            } finally {
                ticker.cancel()
                staged?.delete()
                tempOut?.delete()
                _processingProgress.value = null
            }
        }
    }

    fun runMetadataEdit(request: MetadataEditRequest) {
        val file = _inspectorState.value.activeFile ?: return
        val beforeSnapshot = _inspectorState.value.snapshot ?: return
        if (!file.capability.canEdit) {
            _events.tryEmit(UiNavigationEvent.ShowMessage("Metadata editing is not supported for .${file.extension} files."))
            return
        }

        activeOperationJob?.cancel()
        _events.tryEmit(UiNavigationEvent.OpenProcessingWindow(isCompression = false))

        activeOperationJob = viewModelScope.launch {
            val startedAt = System.currentTimeMillis()
            var staged: File? = null
            var tempOut: File? = null
            try {
                _processingProgress.value = ProcessingProgress(
                    fileName = file.name,
                    originalSizeBytes = file.sizeBytes,
                    stage = "Applying metadata edits…",
                    progressFraction = 0.35f,
                    elapsedMillis = 0L,
                    estimatedRemainingMillis = null,
                    currentOutputSizeBytes = null,
                    isCompressionWorkflow = false
                )
                staged = container.fileBrowserRepository.stageToTempFile(file.uri, file.extension)
                tempOut = container.fileBrowserRepository.createTempOutputFile("edited", file.extension)

                container.metadataEngine.edit(
                    inputFile = staged,
                    outputFile = tempOut,
                    extension = file.extension,
                    mimeType = file.mimeType,
                    request = request
                )

                _processingProgress.update {
                    it?.copy(stage = "Reopening output to verify edits…", progressFraction = 0.78f, currentOutputSizeBytes = tempOut.length())
                }
                val (afterSnapshot, report) = container.verificationEngine.verifyEdit(
                    originalFile = staged,
                    outputFile = tempOut,
                    extension = file.extension,
                    mimeType = file.mimeType,
                    beforeSnapshot = beforeSnapshot,
                    request = request
                )
                if (report.status == VerificationStatus.FAILED) {
                    throw IllegalStateException(report.summaryMessage)
                }

                val exported = container.outputExportManager.exportProcessedFile(
                    tempVerifiedFile = tempOut,
                    originalFileName = file.name,
                    outputSuffix = "edited",
                    targetExtension = file.extension,
                    mimeType = file.mimeType,
                    folderPreference = settings.value.defaultOutputFolderName
                )
                val result = OperationResult(
                    operationType = OperationType.EDIT_METADATA,
                    originalFileName = file.name,
                    originalUriString = file.uriString,
                    outputFileName = exported.outputFileName,
                    outputUriString = exported.contentUriString,
                    outputFilePath = exported.localFilePath,
                    outputDisplayLocation = exported.displayLocation,
                    originalSizeBytes = staged.length(),
                    outputSizeBytes = exported.sizeBytes,
                    durationMillis = System.currentTimeMillis() - startedAt,
                    category = file.category,
                    verificationReport = report,
                    beforeSnapshot = beforeSnapshot,
                    afterSnapshot = afterSnapshot,
                    notes = listOf("Edited metadata saved as a new verified copy; original file untouched."),
                    succeeded = true
                )
                container.historyRepository.recordResult(result)
                _activeResult.value = result
                refreshAccessibleFiles()
                _events.tryEmit(UiNavigationEvent.OpenResultComparison)
            } catch (_: CancellationException) {
                _events.tryEmit(UiNavigationEvent.ShowMessage("Metadata edit cancelled."))
            } catch (t: Throwable) {
                val failResult = OperationResult(
                    operationType = OperationType.EDIT_METADATA,
                    originalFileName = file.name,
                    originalUriString = file.uriString,
                    outputFileName = "",
                    outputUriString = "",
                    outputFilePath = null,
                    outputDisplayLocation = "Not saved",
                    originalSizeBytes = file.sizeBytes,
                    outputSizeBytes = 0L,
                    durationMillis = System.currentTimeMillis() - startedAt,
                    category = file.category,
                    verificationReport = null,
                    beforeSnapshot = beforeSnapshot,
                    succeeded = false,
                    errorMessage = t.message ?: "Metadata edit failed."
                )
                container.historyRepository.recordResult(failResult)
                _activeResult.value = failResult
                _events.tryEmit(UiNavigationEvent.OpenResultComparison)
            } finally {
                staged?.delete()
                tempOut?.delete()
                _processingProgress.value = null
            }
        }
    }

    // ==================== WORKFLOW B: COMPRESSION & CONVERSION (SEPARATE!) ====================

    fun openCompressionSettings(file: VaultFileItem) {
        if (!file.capability.canCompress) {
            _events.tryEmit(UiNavigationEvent.ShowMessage("Compression is not supported for .${file.extension} files."))
            return
        }
        _compressionTarget.value = file
        _events.tryEmit(UiNavigationEvent.OpenCompressionSettings)
    }

    fun estimateCompressionSize(originalSize: Long, config: CompressionConfig): Long? =
        container.compressionEngine.estimateOutputBytes(originalSize, config)

    fun runCompression(config: CompressionConfig) {
        val file = _compressionTarget.value ?: return
        activeOperationJob?.cancel()
        _events.tryEmit(UiNavigationEvent.OpenProcessingWindow(isCompression = true))

        activeOperationJob = viewModelScope.launch {
            val startedAt = System.currentTimeMillis()
            var staged: File? = null
            var tempOut: File? = null

            val ticker = launch {
                while (isActive) {
                    _processingProgress.update { p ->
                        if (p == null) null
                        else {
                            val elapsed = System.currentTimeMillis() - startedAt
                            val eta = if (p.progressFraction != null && p.progressFraction > 0.08f && p.progressFraction < 0.99f) {
                                ((elapsed / p.progressFraction) * (1f - p.progressFraction)).toLong().coerceAtLeast(0L)
                            } else null
                            p.copy(elapsedMillis = elapsed, estimatedRemainingMillis = eta)
                        }
                    }
                    delay(250)
                }
            }

            try {
                ProcessingForegroundService.startOrUpdate(
                    appContext,
                    "Compressing ${file.name}",
                    "Processing locally on device…",
                    5
                )

                _processingProgress.value = ProcessingProgress(
                    fileName = file.name,
                    originalSizeBytes = file.sizeBytes,
                    stage = "Preparing source file…",
                    progressFraction = 0.05f,
                    elapsedMillis = 0L,
                    estimatedRemainingMillis = null,
                    currentOutputSizeBytes = null,
                    isCompressionWorkflow = true
                )

                staged = container.fileBrowserRepository.stageToTempFile(file.uri, file.extension)
                _processingProgress.update { it?.copy(originalSizeBytes = staged.length()) }

                val output = container.compressionEngine.compress(
                    inputFile = staged,
                    tempOutputFactory = { ext ->
                        container.fileBrowserRepository.createTempOutputFile("compressed", ext).also { tempOut = it }
                    },
                    inputExtension = file.extension,
                    config = config
                ) { stage, fraction, curBytes ->
                    _processingProgress.update { cur ->
                        cur?.copy(
                            stage = stage,
                            progressFraction = fraction,
                            currentOutputSizeBytes = curBytes
                        )
                    }
                    ProcessingForegroundService.startOrUpdate(
                        appContext,
                        "Compressing ${file.name}",
                        stage,
                        fraction?.let { (it * 100).toInt().coerceIn(0, 100) }
                    )
                }

                val isFormatConversion = config is CompressionConfig.Image &&
                    output.outputExtension != file.extension.lowercase().replace("jpeg", "jpg")

                val exported = container.outputExportManager.exportProcessedFile(
                    tempVerifiedFile = output.outputFile,
                    originalFileName = file.name,
                    outputSuffix = if (isFormatConversion) "converted" else "compressed",
                    targetExtension = output.outputExtension,
                    mimeType = output.outputMimeType,
                    folderPreference = settings.value.defaultOutputFolderName
                )

                val result = OperationResult(
                    operationType = if (isFormatConversion) OperationType.CONVERT else OperationType.COMPRESS,
                    originalFileName = file.name,
                    originalUriString = file.uriString,
                    outputFileName = exported.outputFileName,
                    outputUriString = exported.contentUriString,
                    outputFilePath = exported.localFilePath,
                    outputDisplayLocation = exported.displayLocation,
                    originalSizeBytes = staged.length(),
                    outputSizeBytes = exported.sizeBytes,
                    durationMillis = System.currentTimeMillis() - startedAt,
                    category = file.category,
                    verificationReport = null,
                    notes = output.notes + "Original file preserved untouched.",
                    succeeded = true
                )
                container.historyRepository.recordResult(result)
                _activeResult.value = result
                refreshAccessibleFiles()
                _events.tryEmit(UiNavigationEvent.OpenResultComparison)
            } catch (_: CancellationException) {
                _events.tryEmit(UiNavigationEvent.ShowMessage("Compression cancelled. Temporary files cleaned up."))
            } catch (t: Throwable) {
                val failResult = OperationResult(
                    operationType = OperationType.COMPRESS,
                    originalFileName = file.name,
                    originalUriString = file.uriString,
                    outputFileName = "",
                    outputUriString = "",
                    outputFilePath = null,
                    outputDisplayLocation = "Not saved",
                    originalSizeBytes = file.sizeBytes,
                    outputSizeBytes = 0L,
                    durationMillis = System.currentTimeMillis() - startedAt,
                    category = file.category,
                    verificationReport = null,
                    succeeded = false,
                    errorMessage = t.message ?: "Compression failed."
                )
                container.historyRepository.recordResult(failResult)
                _activeResult.value = failResult
                _events.tryEmit(UiNavigationEvent.OpenResultComparison)
            } finally {
                ticker.cancel()
                ProcessingForegroundService.stop(appContext)
                staged?.delete()
                tempOut?.delete()
                _processingProgress.value = null
            }
        }
    }

    fun cancelActiveProcessing() {
        _processingProgress.update { it?.copy(isCancelling = true, stage = "Cancelling & cleaning temp files…") }
        activeOperationJob?.cancel()
        ProcessingForegroundService.stop(appContext)
    }

    // ==================== WORKFLOW C: BATCH PROCESSING ====================

    fun startBatchOperation(
        files: List<VaultFileItem>,
        mode: BatchOperationMode,
        removalOptions: RemovalOptions = RemovalOptions(stripTimestampsByDefault()),
        imageCompressionConfig: CompressionConfig.Image = CompressionConfig.Image(
            customQuality = settings.value.defaultImageQuality
        )
    ) {
        if (files.isEmpty()) return
        container.batchProcessingManager.startBatch(
            scope = viewModelScope,
            files = files,
            mode = mode,
            removalOptions = removalOptions,
            imageCompressionConfig = imageCompressionConfig,
            folderPreference = settings.value.defaultOutputFolderName
        )
        clearFileSelection()
        _events.tryEmit(UiNavigationEvent.OpenBatchProcessing)
    }

    fun cancelBatch() = container.batchProcessingManager.cancelBatch()

    fun retryFailedBatchItems() = container.batchProcessingManager.retryFailed(viewModelScope)

    private fun stripTimestampsByDefault(): Boolean = settings.value.stripTimestampsByDefault

    // ==================== EXPORT / OPEN / SHARE / HISTORY ====================

    fun saveResultCopyToUri(destinationUri: Uri) {
        val result = _activeResult.value ?: return
        viewModelScope.launch {
            val ok = container.outputExportManager.saveCopyToUri(
                sourceFilePath = result.outputFilePath,
                sourceUriString = result.outputUriString,
                destinationUri = destinationUri
            )
            _events.tryEmit(
                UiNavigationEvent.ShowMessage(
                    if (ok) "Copy saved safely to chosen location." else "Failed to write copy to selected location."
                )
            )
        }
    }

    fun buildOpenIntent(filePath: String?, uriString: String?, mimeType: String): Intent? =
        container.outputExportManager.buildOpenFileIntent(filePath, uriString, mimeType)

    fun buildShareIntent(filePath: String?, uriString: String?, mimeType: String, title: String): Intent? =
        container.outputExportManager.buildShareFileIntent(filePath, uriString, mimeType, title)

    fun isHistoryFileAccessible(entry: HistoryEntity): Boolean =
        container.fileBrowserRepository.isOutputAccessible(entry.outputUriString, entry.outputFilePath)

    fun setHistorySearch(query: String) {
        _historySearch.value = query
    }

    fun deleteHistoryEntry(id: Long) {
        viewModelScope.launch { container.historyRepository.deleteEntry(id) }
    }

    fun clearHistory() {
        viewModelScope.launch {
            container.historyRepository.clearAll()
            _events.tryEmit(UiNavigationEvent.ShowMessage("Local processing history cleared."))
        }
    }

    fun clearTemporaryFiles() {
        viewModelScope.launch {
            val freed = container.fileBrowserRepository.clearTempFiles()
            refreshStorageAndPermissions()
            _events.tryEmit(
                UiNavigationEvent.ShowMessage("Temporary files cleared (${com.example.engine.metadata.formatFileSize(freed)} freed).")
            )
        }
    }

    // ==================== SETTINGS & WALLPAPER ====================

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { container.settingsRepository.updateThemeMode(mode) }
    fun setFontStyle(style: AppFontStyle) = viewModelScope.launch { container.settingsRepository.updateFontStyle(style) }
    fun setAuroraIntensity(v: Float) = viewModelScope.launch { container.settingsRepository.updateAuroraIntensity(v) }
    fun setWallpaperPreset(p: WallpaperPreset) = viewModelScope.launch { container.settingsRepository.updateWallpaperPreset(p) }
    fun setCustomWallpaperUri(uri: Uri) {
        viewModelScope.launch {
            val localUri = container.fileBrowserRepository.copyWallpaperLocally(uri)
            if (localUri != null) {
                container.settingsRepository.setCustomWallpaper(localUri)
                _events.tryEmit(UiNavigationEvent.ShowMessage("Custom wallpaper saved locally."))
            } else {
                _events.tryEmit(UiNavigationEvent.ShowMessage("Could not load selected wallpaper image."))
            }
        }
    }
    fun setWallpaperDimming(v: Float) = viewModelScope.launch { container.settingsRepository.updateWallpaperDimming(v) }
    fun setWallpaperBlur(dp: Float) = viewModelScope.launch { container.settingsRepository.updateWallpaperBlur(dp) }
    fun setAnimationsEnabled(enabled: Boolean) = viewModelScope.launch { container.settingsRepository.updateAnimationsEnabled(enabled) }
    fun setDefaultOutputFolder(folder: String) = viewModelScope.launch { container.settingsRepository.updateDefaultOutputFolder(folder) }
    fun setDefaultImageQuality(q: Int) = viewModelScope.launch { container.settingsRepository.updateDefaultImageQuality(q) }
    fun setSaveAsCopy(enabled: Boolean) = viewModelScope.launch { container.settingsRepository.updateSaveAsCopy(enabled) }
    fun setStripTimestamps(enabled: Boolean) = viewModelScope.launch { container.settingsRepository.updateStripTimestamps(enabled) }

    class Factory(
        private val context: Context,
        private val container: AppContainer
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MetaVaultViewModel(context.applicationContext, container) as T
        }
    }
}
