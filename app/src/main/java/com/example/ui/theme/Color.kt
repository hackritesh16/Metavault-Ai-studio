package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Core Aurora Accents
val AuroraEmerald = Color(0xFF00E5A0)
val AuroraCyan = Color(0xFF00D4FF)
val AuroraCobalt = Color(0xFF3B82F6)
val AuroraViolet = Color(0xFF8B5CF6)
val AuroraMint = Color(0xFF5EEAD4)

// Dark Mode Deep Navy / Frosted iPhone Liquid Glass Surfaces
val DeepObsidian = Color(0xFF050914)
val MidnightNavy = Color(0xFF0A1120)
val SlateCharcoal = Color(0xFF121C30)
val FrostedCardDark = Color(0x66101B30)          // Airy translucent iOS smoked frost
val FrostedCardDarkBottom = Color(0x4D0A1224)    // Deeper translucent refractive base
val FrostedElevatedDark = Color(0x82162540)      // Elevated frosted pane
val FrostedSheenDark = Color(0x28FFFFFF)         // Luminous top frosted glass gloss
val GlassBorderLightDark = Color(0x70FFFFFF)     // Crisp specular top-left glass rim
val GlassBorderMidDark = Color(0x24A5F3FC)       // Subtle cyan refractive edge
val GlassBorderSubtleDark = Color(0x22FFFFFF)    // Bottom edge catchlight

// Light Mode Frosted Crystal iOS Liquid Glass Surfaces
val ArcticCanvas = Color(0xFFECF3FA)
val ArcticSurface = Color(0xFFF6FAFE)
val FrostedCardLight = Color(0xBAFFFFFF)         // Silky translucent crystal frost
val FrostedCardLightBottom = Color(0x94EDF6FF)   // Subtle airy sky frost
val FrostedElevatedLight = Color(0xD4FFFFFF)
val FrostedSheenLight = Color(0xB8FFFFFF)
val GlassBorderLightMode = Color(0xE6FFFFFF)     // Bright white specular bevel
val GlassBorderMidLight = Color(0x5238BDF8)      // Gentle cyan refraction
val GlassBorderSubtleLight = Color(0x260F172A)

// Semantic Status Colors
val StatusVerified = Color(0xFF10B981)
val StatusWarning = Color(0xFFF59E0B)
val StatusDanger = Color(0xFFEF4444)
val StatusInfo = Color(0xFF38BDF8)

// Text Colors
val TextPrimaryDark = Color(0xFFF8FAFC)
val TextSecondaryDark = Color(0xFFC7D6EA)
val TextMutedDark = Color(0xFF8AA0BE)

val TextPrimaryLight = Color(0xFF0A1222)
val TextSecondaryLight = Color(0xFF334766)
val TextMutedLight = Color(0xFF607491)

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
    val glassFillBottom: Color,
    val glassFillStrong: Color,
    val glassSheenTop: Color,
    val glassBorderTop: Color,
    val glassBorderMid: Color,
    val glassBorderBottom: Color,
    val navDockFill: Color,
    val navDockFillBottom: Color,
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
    glassFillBottom = FrostedCardDarkBottom,
    glassFillStrong = FrostedElevatedDark,
    glassSheenTop = FrostedSheenDark,
    glassBorderTop = GlassBorderLightDark,
    glassBorderMid = GlassBorderMidDark,
    glassBorderBottom = GlassBorderSubtleDark,
    navDockFill = Color(0x8A0E182B),
    navDockFillBottom = Color(0x70070D1A),
    navCapsuleFill = Color(0x38FFFFFF),
    navCapsuleHighlight = Color(0xA6FFFFFF),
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
    glassFillBottom = FrostedCardLightBottom,
    glassFillStrong = FrostedElevatedLight,
    glassSheenTop = FrostedSheenLight,
    glassBorderTop = GlassBorderLightMode,
    glassBorderMid = GlassBorderMidLight,
    glassBorderBottom = GlassBorderSubtleLight,
    navDockFill = Color(0xCCFFFFFF),
    navDockFillBottom = Color(0xB3ECF5FF),
    navCapsuleFill = Color(0xC4FFFFFF),
    navCapsuleHighlight = Color(0xF5FFFFFF),
    accentPrimary = Color(0xFF00A878),
    accentSecondary = Color(0xFF0284C7),
    accentTertiary = Color(0xFF6D28D9),
    textPrimary = TextPrimaryLight,
    textSecondary = TextSecondaryLight,
    textMuted = TextMutedLight,
    scrimOnWallpaper = Color(0xFF0B1324)
)
