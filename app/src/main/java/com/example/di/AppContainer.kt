package com.example.di

import android.content.Context
import com.example.data.files.FileBrowserRepository
import com.example.data.files.OutputExportManager
import com.example.data.files.PermissionCoordinator
import com.example.data.local.HistoryRepository
import com.example.data.local.MetaVaultDatabase
import com.example.data.local.SettingsRepository
import com.example.engine.batch.BatchProcessingManager
import com.example.engine.compression.CompressionEngine
import com.example.engine.metadata.AudioMetadataEngine
import com.example.engine.metadata.OfficeMetadataEngine
import com.example.engine.metadata.PdfMetadataEngine
import com.example.engine.metadata.RichImageMetadataEngine
import com.example.engine.metadata.UniversalMetadataEngine
import com.example.engine.metadata.VerificationEngine
import com.example.engine.metadata.VideoMetadataEngine

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: MetaVaultDatabase = MetaVaultDatabase.create(appContext)
    val historyRepository: HistoryRepository = HistoryRepository(database.historyDao())
    val settingsRepository: SettingsRepository = SettingsRepository(appContext)
    val permissionCoordinator: PermissionCoordinator = PermissionCoordinator(appContext)
    val fileBrowserRepository: FileBrowserRepository = FileBrowserRepository(appContext)
    val outputExportManager: OutputExportManager = OutputExportManager(appContext, fileBrowserRepository)

    val metadataEngine: UniversalMetadataEngine = UniversalMetadataEngine(
        engines = listOf(
            // Wraps ImageMetadataEngine: same cleaning/editing, but lists every EXIF tag and readable C2PA details.
            RichImageMetadataEngine(),
            VideoMetadataEngine(),
            AudioMetadataEngine(),
            PdfMetadataEngine(),
            OfficeMetadataEngine()
        )
    )
    val verificationEngine: VerificationEngine = VerificationEngine(metadataEngine)
    val compressionEngine: CompressionEngine = CompressionEngine()

    val batchProcessingManager: BatchProcessingManager = BatchProcessingManager(
        context = appContext,
        fileBrowserRepository = fileBrowserRepository,
        outputExportManager = outputExportManager,
        metadataEngine = metadataEngine,
        verificationEngine = verificationEngine,
        compressionEngine = compressionEngine,
        historyRepository = historyRepository
    )
}
