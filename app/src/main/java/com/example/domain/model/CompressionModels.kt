package com.example.domain.model

enum class ImageOutputFormat(val label: String, val extension: String, val mimeType: String) {
    KEEP_ORIGINAL("Keep Original", "", ""),
    JPEG("JPEG (.jpg)", "jpg", "image/jpeg"),
    PNG("PNG (.png)", "png", "image/png"),
    WEBP("WebP (.webp)", "webp", "image/webp")
}

enum class CompressionPreset(val label: String, val quality: Int, val description: String) {
    ORIGINAL("Original Quality", 95, "Near-lossless fidelity, minimal reduction"),
    HIGH("High Quality", 85, "Crisp visual quality with noticeable savings"),
    BALANCED("Balanced", 72, "Best balance of clarity and smaller size"),
    MAXIMUM("Maximum Compression", 48, "Smallest size, visible compression tradeoff"),
    CUSTOM("Custom Quality", 80, "Choose exact quality percentage")
}

enum class ResolutionLimit(val label: String, val maxDimensionPx: Int) {
    ORIGINAL("Original Resolution", 0),
    UHD_2160("Max 2160px (4K)", 2160),
    FHD_1920("Max 1920px (Full HD)", 1920),
    HD_1280("Max 1280px (HD)", 1280),
    COMPACT_800("Max 800px (Compact)", 800)
}

enum class VideoResolutionPreset(val label: String, val maxHeight: Int, val defaultBitrateKbps: Int) {
    ORIGINAL("Original", 0, 5000),
    P1080("1080p", 1080, 4500),
    P720("720p", 720, 2500),
    P480("480p", 480, 1200)
}

enum class AudioBitratePreset(val label: String, val bitrateBps: Int) {
    KBPS_64("64 kbps (Voice / Compact)", 64_000),
    KBPS_96("96 kbps (Small)", 96_000),
    KBPS_128("128 kbps (Standard)", 128_000),
    KBPS_192("192 kbps (High)", 192_000),
    KBPS_256("256 kbps (Studio AAC)", 256_000)
}

sealed class CompressionConfig {
    data class Image(
        val preset: CompressionPreset = CompressionPreset.BALANCED,
        val customQuality: Int = 78,
        val outputFormat: ImageOutputFormat = ImageOutputFormat.KEEP_ORIGINAL,
        val resolutionLimit: ResolutionLimit = ResolutionLimit.ORIGINAL,
        val targetSizeKb: Int? = null
    ) : CompressionConfig() {
        val effectiveQuality: Int
            get() = if (preset == CompressionPreset.CUSTOM) customQuality.coerceIn(10, 100) else preset.quality
    }

    data class Video(
        val resolutionPreset: VideoResolutionPreset = VideoResolutionPreset.P720,
        val bitrateKbps: Int = 2500,
        val preserveAudio: Boolean = true
    ) : CompressionConfig()

    data class Audio(
        val bitratePreset: AudioBitratePreset = AudioBitratePreset.KBPS_128
    ) : CompressionConfig()

    data class Pdf(
        val recompressStreams: Boolean = true,
        val optimizeEmbeddedImages: Boolean = false,
        val embeddedImageQuality: Int = 75,
        val confirmSignedPdfModification: Boolean = false
    ) : CompressionConfig()
}

data class ProcessingProgress(
    val fileName: String,
    val originalSizeBytes: Long,
    val stage: String,
    val progressFraction: Float?, // null when indeterminate
    val elapsedMillis: Long,
    val estimatedRemainingMillis: Long?,
    val currentOutputSizeBytes: Long?,
    val statusMessage: String = "",
    val isCompressionWorkflow: Boolean = false,
    val isCancelling: Boolean = false
)
