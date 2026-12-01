package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Core Aurora Accents
val AuroraEmerald = Color(0xFF00E5A0)
val AuroraCyan = Color(0xFF00D4FF)
val AuroraCobalt = Color(0xFF3B82F6)
val AuroraViolet = Color(0xFF8B5CF6)
val AuroraMint = Color(0xFF5EEAD4)

// Dark Mode Deep Navy / Charcoal Surfaces
val DeepObsidian = Color(0xFF060A14)
val MidnightNavy = Color(0xFF0B1221)
val SlateCharcoal = Color(0xFF121C30)
val FrostedCardDark = Color(0xB8101A2E)
val FrostedElevatedDark = Color(0xCC16243D)
val GlassBorderLightDark = Color(0x45A5F3FC)
val GlassBorderSubtleDark = Color(0x1FFFFFFF)

// Light Mode Frosted Arctic Surfaces
val ArcticCanvas = Color(0xFFEDF4FA)
val ArcticSurface = Color(0xFFF6FAFE)
val FrostedCardLight = Color(0xD8FFFFFF)
val FrostedElevatedLight = Color(0xE8F8FBFF)
val GlassBorderLightMode = Color(0x8838BDF8)
val GlassBorderSubtleLight = Color(0x280F172A)

// Semantic Status Colors
val StatusVerified = Color(0xFF10B981)
val StatusWarning = Color(0xFFF59E0B)
val StatusDanger = Color(0xFFEF4444)
val StatusInfo = Color(0xFF38BDF8)

// Text Colors
val TextPrimaryDark = Color(0xFFF1F5F9)
val TextSecondaryDark = Color(0xFFB8C7DC)
val TextMutedDark = Color(0xFF7D91AE)

val TextPrimaryLight = Color(0xFF0B1324)
val TextSecondaryLight = Color(0xFF3B4D6B)
val TextMutedLight = Color(0xFF64748B)

// Category Accent Colors
val CatImageColor = Color(0xFF00E5A0)
val CatVideoColor = Color(0xFF00D4FF)
val CatAudioColor = Color(0xFF8B5CF6)
val CatPdfColor = Color(0xFFF97316)
val CatDocColor = Color(0xFF3B82F6)

@Immutable
data class GlassPalette(
    val isDark: Boolean,
    val canvasBase: Color,
    val glassFill: Color,
    val glassFillStrong: Color,
    val glassBorderTop: Color,
    val glassBorderBottom: Color,
    val navDockFill: Color,
    val navCapsuleFill: Color,
    val navCapsuleHighlight: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val accentTertiary: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val scrimOnWallpaper: Color
)

val DarkGlassPalette = GlassPalette(
    isDark = true,
    canvasBase = DeepObsidian,
    glassFill = FrostedCardDark,
    glassFillStrong = FrostedElevatedDark,
    glassBorderTop = GlassBorderLightDark,
    glassBorderBottom = GlassBorderSubtleDark,
    navDockFill = Color(0xD90B1324),
    navCapsuleFill = Color(0x4200E5A0),
    navCapsuleHighlight = Color(0x66A5F3FC),
    accentPrimary = AuroraEmerald,
    accentSecondary = AuroraCyan,
    accentTertiary = AuroraViolet,
    textPrimary = TextPrimaryDark,
    textSecondary = TextSecondaryDark,
    textMuted = TextMutedDark,
    scrimOnWallpaper = Color(0xFF04070F)
)

val LightGlassPalette = GlassPalette(
    isDark = false,
    canvasBase = ArcticCanvas,
    glassFill = FrostedCardLight,
    glassFillStrong = FrostedElevatedLight,
    glassBorderTop = GlassBorderLightMode,
    glassBorderBottom = GlassBorderSubtleLight,
    navDockFill = Color(0xE8F1F7FD),
    navCapsuleFill = Color(0x3300A878),
    navCapsuleHighlight = Color(0x88FFFFFF),
    accentPrimary = Color(0xFF00A878),
    accentSecondary = Color(0xFF0284C7),
    accentTertiary = Color(0xFF6D28D9),
    textPrimary = TextPrimaryLight,
    textSecondary = TextSecondaryLight,
    textMuted = TextMutedLight,
    scrimOnWallpaper = Color(0xFF0B1324)
)
