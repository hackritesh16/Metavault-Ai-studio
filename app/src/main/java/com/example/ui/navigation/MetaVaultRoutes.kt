package com.example.ui.navigation

import kotlinx.serialization.Serializable

/**
 * Type-safe navigation routes enforcing strict separation between:
 * - Workflow A (Metadata): Select -> MetadataInspector -> Processing(isCompression=false) -> ResultComparison
 * - Workflow B (Compression): Select -> CompressionSettings -> Processing(isCompression=true) -> ResultComparison
 * - Workflow C (Batch): Select Multiple -> BatchProcessing
 */
sealed interface MetaVaultRoute {
    @Serializable
    data object PrimaryShell : MetaVaultRoute

    @Serializable
    data object MetadataInspector : MetaVaultRoute

    @Serializable
    data object CompressionSettings : MetaVaultRoute

    @Serializable
    data class ProcessingWindow(val isCompression: Boolean) : MetaVaultRoute

    @Serializable
    data object ResultComparison : MetaVaultRoute

    @Serializable
    data object BatchProcessing : MetaVaultRoute
}
