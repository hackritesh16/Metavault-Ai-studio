package com.example.ui.components

import android.net.Uri
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.domain.model.FileCategory
import com.example.domain.model.UserSettings
import com.example.domain.model.WallpaperPreset
import com.example.ui.theme.AuroraCobalt
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraEmerald
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.CatAudioColor
import com.example.ui.theme.CatDocColor
import com.example.ui.theme.CatImageColor
import com.example.ui.theme.CatPdfColor
import com.example.ui.theme.CatVideoColor
import com.example.ui.theme.LocalGlassPalette
import com.example.ui.theme.LocalReducedMotion
import kotlin.math.cos
import kotlin.math.sin

/**
 * Full-screen Aurora Glass canvas supporting custom & preset wallpapers with natural brightness,
 * manual dimming slider, blur slider, and flowing Aurora light ribbons.
 */
@Composable
fun AuroraWallpaperBackground(
    settings: UserSettings,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalGlassPalette.current
    val reducedMotion = LocalReducedMotion.current || !settings.animationsEnabled

    val phase = if (reducedMotion) {
        0.35f
    } else {
        val transition = rememberInfiniteTransition(label = "aurora_flow")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = (Math.PI * 2.0).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 16000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "aurora_phase"
        )
        animated
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvasBase)
    ) {
        // 1. Wallpaper layer (retains natural brightness; user controls dimming & blur manually)
        val blurModifier = if (settings.wallpaperBlurDp > 0.5f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Modifier.blur(settings.wallpaperBlurDp.dp)
        } else {
            Modifier
        }

        when (settings.wallpaperPreset) {
            WallpaperPreset.AURORA_NIGHT -> {
                Image(
                    painter = painterResource(id = R.drawable.img_wallpaper_aurora_night),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(blurModifier)
                )
            }
            WallpaperPreset.EMERALD_PRISM -> {
                Image(
                    painter = painterResource(id = R.drawable.img_wallpaper_emerald_prism),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(blurModifier)
                )
            }
            WallpaperPreset.CUSTOM -> {
                if (!settings.customWallpaperUri.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(Uri.parse(settings.customWallpaperUri))
                            .crossfade(true)
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(blurModifier)
                    )
                }
            }
            WallpaperPreset.NONE -> Unit
        }

        // 2. Manual user-controlled dimming scrim (never forced excessively dark)
        if (settings.wallpaperPreset != WallpaperPreset.NONE && settings.wallpaperDimming > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.scrimOnWallpaper.copy(alpha = settings.wallpaperDimming.coerceIn(0f, 0.85f)))
            )
        } else if (!palette.isDark && settings.wallpaperPreset != WallpaperPreset.NONE) {
            // Gentle arctic frosted veil in Light Mode only if dimming is 0 so light-mode dark text stays crisp
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = 0.55f))
            )
        }

        // 3. Flowing Aurora radial light plumes controlled by auroraIntensity
        val intensity = settings.auroraIntensity.coerceIn(0f, 1f)
        if (intensity > 0.02f) {
            val baseAlpha = (if (palette.isDark) 0.28f else 0.20f) * intensity
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val x1 = w * (0.20f + 0.14f * cos(phase))
                val y1 = h * (0.14f + 0.06f * sin(phase))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(AuroraEmerald.copy(alpha = baseAlpha), Color.Transparent),
                        center = Offset(x1, y1),
                        radius = w * 0.82f
                    ),
                    radius = w * 0.82f,
                    center = Offset(x1, y1)
                )

                val x2 = w * (0.82f + 0.12f * sin(phase * 0.85f))
                val y2 = h * (0.34f + 0.08f * cos(phase * 0.85f))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(AuroraCyan.copy(alpha = baseAlpha * 0.92f), Color.Transparent),
                        center = Offset(x2, y2),
                        radius = w * 0.78f
                    ),
                    radius = w * 0.78f,
                    center = Offset(x2, y2)
                )

                val x3 = w * (0.35f + 0.15f * sin(phase * 0.6f + 1.2f))
                val y3 = h * (0.82f + 0.06f * cos(phase * 0.6f))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            AuroraCobalt.copy(alpha = baseAlpha * 0.75f),
                            AuroraViolet.copy(alpha = baseAlpha * 0.40f),
                            Color.Transparent
                        ),
                        center = Offset(x3, y3),
                        radius = w * 0.85f
                    ),
                    radius = w * 0.85f,
                    center = Offset(x3, y3)
                )
            }
        }

        content()
    }
}

/**
 * Translucent iPhone-style frosted liquid-glass card with layered depth gradient,
 * luminous top-edge specular reflection, inner frost sheen, and refractive rim bevel.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    elevated: Boolean = false,
    accentBorder: Color? = null,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalGlassPalette.current
    val shape = RoundedCornerShape(cornerRadius)
    val fillTop = if (elevated) palette.glassFillStrong else palette.glassFill
    val fillBottom = if (elevated) palette.glassFill else palette.glassFillBottom

    val surfaceGradient = Brush.verticalGradient(
        colors = listOf(fillTop, fillBottom)
    )
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            accentBorder?.copy(alpha = 0.72f) ?: palette.glassBorderTop,
            accentBorder?.copy(alpha = 0.28f) ?: palette.glassBorderMid,
            palette.glassBorderBottom
        )
    )

    val clickableMod = if (onClick != null) {
        Modifier.clickable(onClick = onClick)
    } else Modifier

    Box(
        modifier = modifier
            .then(
                Modifier.background(
                    color = Color.Transparent,
                    shape = shape
                )
            )
            .clip(shape)
            .background(surfaceGradient)
            .then(
                Modifier.drawBehind {
                    val cornerPx = cornerRadius.toPx()
                    // iOS Liquid Glass frosted top specular reflection band
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                palette.glassSheenTop,
                                palette.glassSheenTop.copy(alpha = 0.04f),
                                Color.Transparent
                            ),
                            startY = 0f,
                            endY = size.height * 0.46f
                        ),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerPx, cornerPx)
                    )
                    // Crisp inner top edge specular catchlight
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = if (palette.isDark) 0.42f else 0.90f),
                                Color.Transparent
                            )
                        ),
                        start = Offset(cornerPx * 0.75f, 1.dp.toPx()),
                        end = Offset(size.width - cornerPx * 0.75f, 1.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                    // Subtle lower refractive caustic bounce
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                (accentBorder ?: palette.accentSecondary).copy(alpha = if (palette.isDark) 0.09f else 0.06f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.86f, size.height * 0.92f),
                            radius = size.width * 0.55f
                        ),
                        radius = size.width * 0.55f,
                        center = Offset(size.width * 0.86f, size.height * 0.92f)
                    )
                }
            )
            .border(width = 1.dp, brush = borderBrush, shape = shape)
            .then(clickableMod)
            .padding(contentPadding),
        content = content
    )
}

@Composable
fun AuroraPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val shape = RoundedCornerShape(18.dp)
    val gradient = Brush.horizontalGradient(
        colors = if (enabled) listOf(AuroraEmerald, AuroraCyan) else listOf(Color(0xFF475569), Color(0xFF334155))
    )
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        color = Color.Transparent,
        modifier = modifier.heightIn(min = 50.dp)
    ) {
        Row(
            modifier = Modifier
                .background(gradient, shape)
                .drawBehind {
                    if (enabled) {
                        // Liquid-glass top specular gloss across primary CTA
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.36f),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = size.height * 0.52f
                            ),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx(), 18.dp.toPx())
                        )
                    }
                }
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (enabled) 0.60f else 0.15f),
                            Color.White.copy(alpha = 0.10f)
                        )
                    ),
                    shape = shape
                )
                .padding(horizontal = 20.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color(0xFF021F18),
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold,
                color = if (enabled) Color(0xFF021F18) else Color(0xFFCBD5E1)
            )
        }
    }
}

@Composable
fun GlassActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tint: Color = LocalGlassPalette.current.accentSecondary,
    enabled: Boolean = true
) {
    val palette = LocalGlassPalette.current
    val shape = RoundedCornerShape(18.dp)
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = palette.glassFillStrong,
            contentColor = palette.textPrimary,
            disabledContainerColor = palette.glassFill.copy(alpha = 0.40f),
            disabledContentColor = palette.textMuted
        ),
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (enabled) 0.45f else 0.12f),
                    tint.copy(alpha = if (enabled) 0.42f else 0.12f),
                    palette.glassBorderBottom
                )
            )
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .drawBehind {
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            palette.glassSheenTop.copy(alpha = if (palette.isDark) 0.16f else 0.55f),
                            Color.Transparent
                        ),
                        startY = 0f,
                        endY = size.height * 0.5f
                    ),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx(), 18.dp.toPx())
                )
            }
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) tint else palette.textMuted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1
        )
    }
}

@Composable
fun GlassPillBadge(
    text: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    val palette = LocalGlassPalette.current
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (palette.isDark) 0.24f else 0.18f),
                        accentColor.copy(alpha = if (palette.isDark) 0.12f else 0.10f)
                    )
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.45f),
                        accentColor.copy(alpha = 0.45f)
                    )
                ),
                shape = CircleShape
            )
            .padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(13.dp)
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = accentColor,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Custom vector-rendered MetaVault futuristic shield + stylized M emblem with Aurora glow.
 */
@Composable
fun MetaVaultShieldLogo(
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        // Subtle glowing aura behind shield
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(AuroraEmerald.copy(alpha = 0.35f), AuroraCyan.copy(alpha = 0.12f), Color.Transparent),
                center = Offset(w * 0.5f, h * 0.5f),
                radius = w * 0.62f
            ),
            radius = w * 0.62f,
            center = Offset(w * 0.5f, h * 0.5f)
        )

        val shieldPath = Path().apply {
            moveTo(w * 0.50f, h * 0.08f)
            lineTo(w * 0.86f, h * 0.22f)
            lineTo(w * 0.86f, h * 0.52f)
            cubicTo(w * 0.86f, h * 0.74f, w * 0.69f, h * 0.88f, w * 0.50f, h * 0.94f)
            cubicTo(w * 0.31f, h * 0.88f, w * 0.14f, h * 0.74f, w * 0.14f, h * 0.52f)
            lineTo(w * 0.14f, h * 0.22f)
            close()
        }

        // Translucent deep shield fill
        drawPath(
            path = shieldPath,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF0D213A), Color(0xFF091529)),
                start = Offset(0f, 0f),
                end = Offset(w, h)
            )
        )
        // Glowing aurora border
        drawPath(
            path = shieldPath,
            brush = Brush.linearGradient(
                colors = listOf(AuroraEmerald, AuroraCyan, AuroraCobalt),
                start = Offset(0f, 0f),
                end = Offset(w, h)
            ),
            style = Stroke(width = w * 0.065f, join = StrokeJoin.Round)
        )

        // Stylized geometric M inside shield
        val mPath = Path().apply {
            moveTo(w * 0.30f, h * 0.68f)
            lineTo(w * 0.30f, h * 0.34f)
            lineTo(w * 0.50f, h * 0.54f)
            lineTo(w * 0.70f, h * 0.34f)
            lineTo(w * 0.70f, h * 0.68f)
        }
        drawPath(
            path = mPath,
            brush = Brush.linearGradient(
                colors = listOf(AuroraEmerald, AuroraCyan),
                start = Offset(w * 0.3f, h * 0.3f),
                end = Offset(w * 0.7f, h * 0.7f)
            ),
            style = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

fun categoryColor(category: FileCategory): Color = when (category) {
    FileCategory.IMAGE -> CatImageColor
    FileCategory.VIDEO -> CatVideoColor
    FileCategory.AUDIO -> CatAudioColor
    FileCategory.PDF -> CatPdfColor
    FileCategory.DOCUMENT -> CatDocColor
    FileCategory.ALL, FileCategory.OTHER -> AuroraCyan
}

fun categoryIcon(category: FileCategory): ImageVector = when (category) {
    FileCategory.IMAGE -> Icons.Rounded.Image
    FileCategory.VIDEO -> Icons.Rounded.Videocam
    FileCategory.AUDIO -> Icons.Rounded.AudioFile
    FileCategory.PDF -> Icons.Rounded.PictureAsPdf
    FileCategory.DOCUMENT -> Icons.Rounded.Description
    FileCategory.ALL, FileCategory.OTHER -> Icons.Rounded.InsertDriveFile
}
