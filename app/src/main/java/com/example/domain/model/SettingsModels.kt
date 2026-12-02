package com.example.domain.model

enum class ThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("System")
}

enum class AppFontStyle(
    val label: String,
    val subtitle: String,
    val pairingTag: String
) {
    PLUS_JAKARTA_SANS(
        label = "Plus Jakarta + Inter",
        subtitle = "Editorial display headings paired with crisp UI body",
        pairingTag = "Pro Max"
    ),
    OUTFIT_INTER(
        label = "Outfit + Inter",
        subtitle = "Modern iOS glass display paired with clean geometric body",
        pairingTag = "Glass"
    ),
    SPACE_MANROPE(
        label = "Space Grotesk + Manrope",
        subtitle = "Futuristic security vault display with smooth body",
        pairingTag = "Vault"
    ),
    INTER(
        label = "Inter Unified",
        subtitle = "Pure Apple-inspired geometric sans across all text",
        pairingTag = "Minimal"
    ),
    MANROPE(
        label = "Manrope Unified",
        subtitle = "Soft precision sans with airy balanced curves",
        pairingTag = "Sleek"
    ),
    ROBOTO(
        label = "Roboto Native",
        subtitle = "Classic high-legibility Android Material typeface",
        pairingTag = "Classic"
    ),
    NUNITO(
        label = "Nunito Soft",
        subtitle = "Friendly rounded letterforms with high warmth",
        pairingTag = "Soft"
    )
}

enum class WallpaperPreset(val label: String) {
    NONE("Aurora Gradient Only"),
    AURORA_NIGHT("Aurora Night"),
    EMERALD_PRISM("Emerald Prism"),
    CUSTOM("Custom Photo")
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val fontStyle: AppFontStyle = AppFontStyle.PLUS_JAKARTA_SANS,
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
