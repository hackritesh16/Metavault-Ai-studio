package com.example.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.domain.model.BatchOperationMode
import com.example.domain.model.OperationResult
import com.example.ui.components.AuroraWallpaperBackground
import com.example.ui.components.LiquidGlassBottomNav
import com.example.ui.components.PrimaryTab
import com.example.ui.navigation.MetaVaultRoute
import com.example.ui.screens.BatchProcessingScreen
import com.example.ui.screens.CleanerStudioScreen
import com.example.ui.screens.CompressionSettingsScreen
import com.example.ui.screens.FileBrowserScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeDashboardScreen
import com.example.ui.screens.MetadataInspectorScreen
import com.example.ui.screens.ProcessingWindowScreen
import com.example.ui.screens.ResultComparisonScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.MetaVaultTheme
import com.example.ui.viewmodel.MetaVaultViewModel
import com.example.ui.viewmodel.UiNavigationEvent
import kotlinx.coroutines.launch

@Composable
fun MetaVaultApp(
    viewModel: MetaVaultViewModel,
    systemReducedMotion: Boolean
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val browserState by viewModel.browserState.collectAsStateWithLifecycle()
    val inspectorState by viewModel.inspectorState.collectAsStateWithLifecycle()
    val compressionTarget by viewModel.compressionTarget.collectAsStateWithLifecycle()
    val processingProgress by viewModel.processingProgress.collectAsStateWithLifecycle()
    val activeResult by viewModel.activeResult.collectAsStateWithLifecycle()
    val historyItems by viewModel.historyItems.collectAsStateWithLifecycle()
    val recentHistory by viewModel.recentHistory.collectAsStateWithLifecycle()
    val historySearch by viewModel.historySearch.collectAsStateWithLifecycle()
    val batchSession by viewModel.batchSession.collectAsStateWithLifecycle()
    val storageOverview by viewModel.storageOverview.collectAsStateWithLifecycle()
    val permissionSummary by viewModel.permissionSummary.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { PrimaryTab.entries.size })

    var pendingBatchMode by remember { mutableStateOf<BatchOperationMode?>(null) }

    // ==================== ZERO-PERMISSION SYSTEM PICKERS & SAF ====================

    // Single Photo/Video Picker -> Metadata Inspector
    val pickVisualForMetadata = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let { viewModel.onSingleFilePickedForInspect(it) } }

    // Multiple Photo/Video Picker -> Browser / Batch
    val pickMultiVisual = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onMultipleFilesPicked(uris, immediateBatchMode = pendingBatchMode)
            pendingBatchMode = null
        }
    }

    // Single Document Picker -> Metadata Inspector
    val pickDocForMetadata = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.onSingleFilePickedForInspect(it) } }

    // Single Any File Picker -> Compression Settings (Strictly separate workflow!)
    val pickFileForCompression = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.onSingleFilePickedForCompress(it) } }

    // Multi Document Picker -> Batch / Browser
    val pickMultiDocs = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onMultipleFilesPicked(uris, immediateBatchMode = pendingBatchMode)
            pendingBatchMode = null
        }
    }

    // SAF Directory Tree Connector (supports internal storage, Downloads, SD cards, document providers!)
    val connectFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri -> treeUri?.let { viewModel.connectSafFolder(it) } }

    // Custom Wallpaper Photo Picker (zero storage permission!)
    val pickWallpaperLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let { viewModel.setCustomWallpaperUri(it) } }

    // Save Copy SAF CreateDocument
    val saveCopyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { destUri -> destUri?.let { viewModel.saveResultCopyToUri(it) } }

    // Optional Android 13+ Notification Permission for long-running compression notifications
    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshStorageAndPermissions()
        coroutineScope.launch {
            snackbarHostState.showSnackbar(
                if (granted) "Progress notifications enabled." else "Notifications declined; in-app progress remains active."
            )
        }
    }

    // Centralized Navigation & Message Event Collector
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                UiNavigationEvent.OpenMetadataInspector -> {
                    navController.navigate(MetaVaultRoute.MetadataInspector) {
                        launchSingleTop = true
                    }
                }
                UiNavigationEvent.OpenCompressionSettings -> {
                    navController.navigate(MetaVaultRoute.CompressionSettings) {
                        launchSingleTop = true
                    }
                }
                is UiNavigationEvent.OpenProcessingWindow -> {
                    navController.navigate(MetaVaultRoute.ProcessingWindow(event.isCompression)) {
                        launchSingleTop = true
                    }
                }
                UiNavigationEvent.OpenResultComparison -> {
                    navController.navigate(MetaVaultRoute.ResultComparison) {
                        popUpTo<MetaVaultRoute.ProcessingWindow> { inclusive = true }
                        launchSingleTop = true
                    }
                }
                UiNavigationEvent.OpenBatchProcessing -> {
                    navController.navigate(MetaVaultRoute.BatchProcessing) {
                        launchSingleTop = true
                    }
                }
                is UiNavigationEvent.SwitchTab -> {
                    coroutineScope.launch {
                        if (settings.animationsEnabled && !systemReducedMotion) {
                            pagerState.animateScrollToPage(event.tabIndex)
                        } else {
                            pagerState.scrollToPage(event.tabIndex)
                        }
                    }
                }
                is UiNavigationEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(event.message)
                }
            }
        }
    }

    val effectiveReducedMotion = systemReducedMotion || !settings.animationsEnabled

    MetaVaultTheme(
        themeMode = settings.themeMode,
        fontStyle = settings.fontStyle,
        reducedMotion = effectiveReducedMotion
    ) {
        AuroraWallpaperBackground(settings = settings) {
            Scaffold(
                containerColor = Color.Transparent,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
            ) { _ ->
                NavHost(
                    navController = navController,
                    startDestination = MetaVaultRoute.PrimaryShell,
                    modifier = Modifier.fillMaxSize()
                ) {
                    // ==================== PRIMARY 5-TAB SHELL ====================
                    composable<MetaVaultRoute.PrimaryShell> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            HorizontalPager(
                                state = pagerState,
                                beyondViewportPageCount = 1,
                                modifier = Modifier.fillMaxSize()
                            ) { pageIndex ->
                                when (PrimaryTab.entries[pageIndex]) {
                                    PrimaryTab.HOME -> HomeDashboardScreen(
                                        browserState = browserState,
                                        recentHistory = recentHistory,
                                        allHistoryCount = historyItems.size,
                                        storageOverview = storageOverview,
                                        onScanFolderClick = { connectFolderLauncher.launch(null) },
                                        onQuickCleanPickClick = {
                                            pickDocForMetadata.launch(ALL_SUPPORTED_MIMES)
                                        },
                                        onBrowseAllClick = {
                                            coroutineScope.launch { pagerState.animateScrollToPage(1) }
                                        },
                                        onCategoryClick = { cat -> viewModel.openCategoryInBrowser(cat) },
                                        onHistoryItemClick = { entry -> viewModel.openMetadataInspectorForHistory(entry) },
                                        onViewAllHistoryClick = {
                                            coroutineScope.launch { pagerState.animateScrollToPage(3) }
                                        }
                                    )
                                    PrimaryTab.BROWSE -> FileBrowserScreen(
                                        state = browserState,
                                        onCategorySelected = viewModel::setBrowserCategory,
                                        onSearchChanged = viewModel::setBrowserSearch,
                                        onSortChanged = viewModel::setBrowserSort,
                                        onToggleViewMode = viewModel::toggleBrowserViewMode,
                                        onPickPhotosVideos = {
                                            pendingBatchMode = null
                                            pickMultiVisual.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                            )
                                        },
                                        onPickDocuments = {
                                            pendingBatchMode = null
                                            pickMultiDocs.launch(ALL_SUPPORTED_MIMES)
                                        },
                                        onConnectFolder = { connectFolderLauncher.launch(null) },
                                        onFileInspectClick = viewModel::openMetadataInspector,
                                        onFileCompressClick = viewModel::openCompressionSettings,
                                        onToggleSelect = viewModel::toggleFileSelection,
                                        onSelectAll = viewModel::selectAllFiltered,
                                        onClearSelection = viewModel::clearFileSelection,
                                        onBatchAction = { files, mode ->
                                            viewModel.startBatchOperation(files, mode)
                                        }
                                    )
                                    PrimaryTab.CLEANER -> CleanerStudioScreen(
                                        onPickPhotoForMetadata = {
                                            pickVisualForMetadata.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                            )
                                        },
                                        onPickDocumentForMetadata = {
                                            pickDocForMetadata.launch(ALL_SUPPORTED_MIMES)
                                        },
                                        onPickFileForCompression = {
                                            pickFileForCompression.launch(COMPRESSIBLE_MIMES)
                                        },
                                        onPickMultipleForBatchClean = {
                                            pendingBatchMode = BatchOperationMode.CLEAN_METADATA
                                            pickMultiDocs.launch(ALL_SUPPORTED_MIMES)
                                        },
                                        onPickMultipleForBatchCompress = {
                                            pendingBatchMode = BatchOperationMode.COMPRESS
                                            pickMultiDocs.launch(COMPRESSIBLE_MIMES)
                                        }
                                    )
                                    PrimaryTab.HISTORY -> HistoryScreen(
                                        items = historyItems,
                                        searchQuery = historySearch,
                                        isOutputAccessible = viewModel::isHistoryFileAccessible,
                                        onSearchChanged = viewModel::setHistorySearch,
                                        onInspectOutputClick = viewModel::openMetadataInspectorForHistory,
                                        onDeleteItem = viewModel::deleteHistoryEntry,
                                        onClearAll = viewModel::clearHistory
                                    )
                                    PrimaryTab.SETTINGS -> SettingsScreen(
                                        settings = settings,
                                        permissionSummary = permissionSummary,
                                        storageOverview = storageOverview,
                                        onThemeModeChanged = viewModel::setThemeMode,
                                        onFontStyleChanged = viewModel::setFontStyle,
                                        onAuroraIntensityChanged = viewModel::setAuroraIntensity,
                                        onWallpaperPresetChanged = viewModel::setWallpaperPreset,
                                        onPickCustomWallpaper = {
                                            pickWallpaperLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        onWallpaperDimmingChanged = viewModel::setWallpaperDimming,
                                        onWallpaperBlurChanged = viewModel::setWallpaperBlur,
                                        onAnimationsChanged = viewModel::setAnimationsEnabled,
                                        onDefaultImageQualityChanged = viewModel::setDefaultImageQuality,
                                        onSaveAsCopyChanged = viewModel::setSaveAsCopy,
                                        onStripTimestampsChanged = viewModel::setStripTimestamps,
                                        onRequestNotificationPermission = {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                        },
                                        onConnectFolder = { connectFolderLauncher.launch(null) },
                                        onDisconnectFolder = viewModel::disconnectSafFolder,
                                        onClearHistory = viewModel::clearHistory,
                                        onClearTempFiles = viewModel::clearTemporaryFiles
                                    )
                                }
                            }

                            // Floating Liquid-Glass Bottom Navigation synced with HorizontalPager
                            LiquidGlassBottomNav(
                                selectedTabIndex = pagerState.currentPage,
                                pagerPosition = pagerState.currentPage + pagerState.currentPageOffsetFraction,
                                onTabSelected = { target ->
                                    coroutineScope.launch {
                                        if (effectiveReducedMotion) pagerState.scrollToPage(target)
                                        else pagerState.animateScrollToPage(target)
                                    }
                                },
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
                        }
                    }

                    // ==================== WORKFLOW A: METADATA INSPECTOR ====================
                    composable<MetaVaultRoute.MetadataInspector> {
                        MetadataInspectorScreen(
                            state = inspectorState,
                            defaultStripTimestamps = settings.stripTimestampsByDefault,
                            onBack = { navController.popBackStack() },
                            onToggleExtendedData = viewModel::toggleShowExtendedData,
                            onCopyMessage = { msg ->
                                coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                            },
                            onStartRemoveMetadata = viewModel::runMetadataRemoval,
                            onStartEditMetadata = viewModel::runMetadataEdit
                        )
                    }

                    // ==================== WORKFLOW B: COMPRESSION SETTINGS ====================
                    composable<MetaVaultRoute.CompressionSettings> {
                        CompressionSettingsScreen(
                            file = compressionTarget,
                            defaultImageQuality = settings.defaultImageQuality,
                            estimateBytes = viewModel::estimateCompressionSize,
                            onBack = { navController.popBackStack() },
                            onStartCompression = viewModel::runCompression
                        )
                    }

                    // ==================== PROCESSING PROGRESS WINDOW ====================
                    composable<MetaVaultRoute.ProcessingWindow> { backStackEntry ->
                        val args = backStackEntry.toRoute<MetaVaultRoute.ProcessingWindow>()
                        ProcessingWindowScreen(
                            progress = processingProgress,
                            isCompression = args.isCompression,
                            onCancel = {
                                viewModel.cancelActiveProcessing()
                                navController.popBackStack()
                            }
                        )
                    }

                    // ==================== RESULT & COMPARISON ====================
                    composable<MetaVaultRoute.ResultComparison> {
                        ResultComparisonScreen(
                            result = activeResult,
                            onBack = { navController.popBackStack() },
                            onOpenFile = { res -> launchExternalOpen(context, viewModel, res, snackbarHostState, coroutineScope) },
                            onShareFile = { res -> launchExternalShare(context, viewModel, res, snackbarHostState, coroutineScope) },
                            onSaveCopy = { res -> saveCopyLauncher.launch(res.outputFileName) },
                            onViewOutputMetadata = { res -> viewModel.openMetadataInspectorForResultOutput(res) },
                            onBackToHome = {
                                navController.popBackStack(MetaVaultRoute.PrimaryShell, inclusive = false)
                                coroutineScope.launch { pagerState.scrollToPage(0) }
                            }
                        )
                    }

                    // ==================== WORKFLOW C: BATCH PROCESSING ====================
                    composable<MetaVaultRoute.BatchProcessing> {
                        BatchProcessingScreen(
                            session = batchSession,
                            onBack = { navController.popBackStack() },
                            onCancel = viewModel::cancelBatch,
                            onRetryFailed = viewModel::retryFailedBatchItems,
                            onOpenResult = { res -> viewModel.openMetadataInspectorForResultOutput(res) }
                        )
                    }
                }
            }
        }
    }
}

private fun launchExternalOpen(
    context: android.content.Context,
    viewModel: MetaVaultViewModel,
    result: OperationResult,
    snackbarHostState: SnackbarHostState,
    scope: kotlinx.coroutines.CoroutineScope
) {
    val mime = com.example.data.files.FileBrowserRepository.guessMimeFromName(result.outputFileName)
        ?: "*/*"
    val intent = viewModel.buildOpenIntent(result.outputFilePath, result.outputUriString, mime)
    if (intent == null) {
        scope.launch { snackbarHostState.showSnackbar("File provider unavailable for this output.") }
        return
    }
    runCatching { context.startActivity(intent) }.onFailure {
        scope.launch { snackbarHostState.showSnackbar("No installed app can open this file type.") }
    }
}

private fun launchExternalShare(
    context: android.content.Context,
    viewModel: MetaVaultViewModel,
    result: OperationResult,
    snackbarHostState: SnackbarHostState,
    scope: kotlinx.coroutines.CoroutineScope
) {
    val mime = com.example.data.files.FileBrowserRepository.guessMimeFromName(result.outputFileName)
        ?: "*/*"
    val intent = viewModel.buildShareIntent(result.outputFilePath, result.outputUriString, mime, "Share ${result.outputFileName}")
    if (intent == null) {
        scope.launch { snackbarHostState.showSnackbar("Unable to prepare share link.") }
        return
    }
    runCatching { context.startActivity(intent) }.onFailure {
        scope.launch { snackbarHostState.showSnackbar("Unable to open share chooser.") }
    }
}

private val ALL_SUPPORTED_MIMES = arrayOf(
    "image/*",
    "video/*",
    "audio/*",
    "application/pdf",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "*/*"
)

private val COMPRESSIBLE_MIMES = arrayOf(
    "image/jpeg",
    "image/png",
    "image/webp",
    "video/mp4",
    "video/quicktime",
    "audio/*",
    "application/pdf"
)
