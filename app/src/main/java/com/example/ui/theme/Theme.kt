package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppFontStyle
import com.example.domain.model.ThemeMode

val LocalGlassPalette = staticCompositionLocalOf { DarkGlassPalette }
val LocalReducedMotion = staticCompositionLocalOf { false }

private val MetaVaultDarkColorScheme = darkColorScheme(
    primary = AuroraEmerald,
    onPrimary = Color(0xFF02261A),
    primaryContainer = Color(0xFF0A3A2E),
    onPrimaryContainer = Color(0xFFB3FCE3),
    secondary = AuroraCyan,
    onSecondary = Color(0xFF022330),
    secondaryContainer = Color(0xFF0C3147),
    onSecondaryContainer = Color(0xFFBCEEFF),
    tertiary = AuroraViolet,
    onTertiary = Color(0xFFFFFFFF),
    background = DeepObsidian,
    onBackground = TextPrimaryDark,
    surface = MidnightNavy,
    onSurface = TextPrimaryDark,
    surfaceVariant = SlateCharcoal,
    onSurfaceVariant = TextSecondaryDark,
    outline = Color(0x4494A3B8),
    error = StatusDanger,
    onError = Color.White
)

private val MetaVaultLightColorScheme = lightColorScheme(
    primary = Color(0xFF00A878),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC8F7E7),
    onPrimaryContainer = Color(0xFF023827),
    secondary = Color(0xFF0284C7),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD0EEFF),
    onSecondaryContainer = Color(0xFF032D47),
    tertiary = Color(0xFF6D28D9),
    onTertiary = Color.White,
    background = ArcticCanvas,
    onBackground = TextPrimaryLight,
    surface = ArcticSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = Color(0xFFDFECF7),
    onSurfaceVariant = TextSecondaryLight,
    outline = Color(0x44334155),
    error = Color(0xFFDC2626),
    onError = Color.White
)

private val MetaVaultShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(34.dp)
)

@Composable
fun MetaVaultTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    fontStyle: AppFontStyle = AppFontStyle.PLUS_JAKARTA_SANS,
    reducedMotion: Boolean = false,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (useDark) MetaVaultDarkColorScheme else MetaVaultLightColorScheme
    val glassPalette = if (useDark) DarkGlassPalette else LightGlassPalette
    val typography = androidx.compose.runtime.remember(fontStyle) {
        metaVaultTypographyFor(fontStyle)
    }

    CompositionLocalProvider(
        LocalGlassPalette provides glassPalette,
        LocalReducedMotion provides reducedMotion
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = MetaVaultShapes,
            content = content
        )
    }
}
