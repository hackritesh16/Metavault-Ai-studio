package com.example.domain.model

enum class ThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("System")
}

enum class AppFontStyle(val label: String, val subtitle: String) {
    INTER("Inter", "Crisp iOS-style geometric UI"),
    PLUS_JAKARTA_SANS("Plus Jakarta Sans", "Modern refined editorial"),
    MANROPE("Manrope", "Smooth futuristic precision"),
    ROBOTO("Roboto", "Classic clean Android"),
    NUNITO("Nunito", "Warm rounded clarity")
}

enum class WallpaperPreset(val label: String) {
    NONE("Aurora Gradient Only"),
    AURORA_NIGHT("Aurora Night"),
    EMERALD_PRISM("Emerald Prism"),
    CUSTOM("Custom Photo")
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val fontStyle: AppFontStyle = AppFontStyle.INTER,
    val auroraIntensity: Float = 0.72f,
    val wallpaperPreset: WallpaperPreset = WallpaperPreset.AURORA_NIGHT,
    val customWallpaperUri: String? = null,
    val wallpaperDimming: Float = 0.18f,
    val wallpaperBlurDp: Float = 6f,
    val animationsEnabled: Boolean = true,
    val defaultOutputFolderName: String = "Downloads/MetaVault",
    val defaultImageQuality: Int = 82,
    val saveAsCopyByDefault: Boolean = true,
    val stripTimestampsByDefault: Boolean = true,
    val connectedFolderUris: Set<String> = emptySet()
)
