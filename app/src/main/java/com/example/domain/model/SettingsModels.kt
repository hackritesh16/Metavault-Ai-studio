package com.example.domain.model

enum class ThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("System")
}

enum class WallpaperPreset(val label: String) {
    NONE("Aurora Gradient Only"),
    AURORA_NIGHT("Aurora Night"),
    EMERALD_PRISM("Emerald Prism"),
    CUSTOM("Custom Photo")
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val auroraIntensity: Float = 0.72f,
    val wallpaperPreset: WallpaperPreset = WallpaperPreset.AURORA_NIGHT,
    val customWallpaperUri: String? = null,
    val wallpaperDimming: Float = 0.22f,
    val wallpaperBlurDp: Float = 0f,
    val animationsEnabled: Boolean = true,
    val defaultOutputFolderName: String = "Downloads/MetaVault",
    val defaultImageQuality: Int = 82,
    val saveAsCopyByDefault: Boolean = true,
    val stripTimestampsByDefault: Boolean = true,
    val connectedFolderUris: Set<String> = emptySet()
)
