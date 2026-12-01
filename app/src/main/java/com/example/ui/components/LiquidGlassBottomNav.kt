package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraEmerald
import com.example.ui.theme.LocalGlassPalette
import com.example.ui.theme.LocalReducedMotion
import kotlin.math.abs
import kotlin.math.roundToInt

enum class PrimaryTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    HOME("Home", Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    BROWSE("Browse", Icons.Rounded.FolderOpen, Icons.Outlined.FolderOpen, "nav_browse"),
    CLEANER("Cleaner", Icons.Rounded.AutoFixHigh, Icons.Outlined.AutoFixHigh, "nav_cleaner"),
    HISTORY("History", Icons.Rounded.History, Icons.Outlined.History, "nav_history"),
    SETTINGS("Settings", Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
}

/**
 * Floating Liquid-Glass Bottom Navigation Bar.
 * - Selected indicator slides continuously across tabs with spring physics (never abruptly jumps).
 * - Capsule stretches organically while in motion and shifts specular glass highlight dynamically.
 * - Supports continuous pager progress (0f..4f) for seamless horizontal swipe tracking.
 * - Respects WindowInsets.navigationBars and reduced-motion preferences.
 */
@Composable
fun LiquidGlassBottomNav(
    selectedTabIndex: Int,
    pagerPosition: Float,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalGlassPalette.current
    val reducedMotion = LocalReducedMotion.current
    val tabs = PrimaryTab.entries

    // Continuous spring position following either direct tap or interactive pager swipe
    val indicatorPos by animateFloatAsState(
        targetValue = pagerPosition.coerceIn(0f, (tabs.size - 1).toFloat()),
        animationSpec = if (reducedMotion) {
            tween(durationMillis = 80)
        } else {
            spring(
                dampingRatio = 0.72f,
                stiffness = Spring.StiffnessMediumLow
            )
        },
        label = "liquid_capsule_pos"
    )

    // Organic liquid stretch factor proportional to travel delta from resting slot
    val travelDelta = abs(indicatorPos - indicatorPos.roundToInt())
    val liquidStretch = if (reducedMotion) 0f else (travelDelta * 0.24f).coerceIn(0f, 0.14f)

    val dockShape = RoundedCornerShape(34.dp)
    val dockBorder = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = if (palette.isDark) 0.55f else 0.95f),
            palette.glassBorderMid,
            Color.White.copy(alpha = if (palette.isDark) 0.18f else 0.55f)
        )
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(70.dp)
                .clip(dockShape)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(palette.navDockFill, palette.navDockFillBottom)
                    )
                )
                .drawBehind {
                    // iOS Liquid Glass top specular frost sheen along dock curvature
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = if (palette.isDark) 0.18f else 0.65f),
                                Color.Transparent
                            ),
                            startY = 0f,
                            endY = size.height * 0.48f
                        ),
                        cornerRadius = CornerRadius(34.dp.toPx(), 34.dp.toPx())
                    )
                    // Subtle luminous top glass rim line
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = if (palette.isDark) 0.55f else 0.95f),
                                Color.Transparent
                            )
                        ),
                        start = Offset(28.dp.toPx(), 1.dp.toPx()),
                        end = Offset(size.width - 28.dp.toPx(), 1.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                .border(1.dp, dockBorder, dockShape)
                .padding(horizontal = 6.dp, vertical = 6.dp)
        ) {
            val totalWidthPx = constraints.maxWidth.toFloat()
            val slotWidthDp = maxWidth / tabs.size
            val slotWidthPx = totalWidthPx / tabs.size

            // Sliding iPhone Liquid-Glass Refractive Lens Capsule Indicator
            val extraStretchPx = slotWidthPx * liquidStretch
            val capsuleLeftPx = (indicatorPos * slotWidthPx - extraStretchPx * 0.5f)
                .coerceIn(0f, (totalWidthPx - slotWidthPx).coerceAtLeast(0f))
            val capsuleWidthDp = slotWidthDp * (1f + liquidStretch)
            val highlightShift = (indicatorPos / (tabs.size - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
            val capsuleShape = RoundedCornerShape(28.dp)

            Box(
                modifier = Modifier
                    .offset { IntOffset(capsuleLeftPx.roundToInt(), 0) }
                    .width(capsuleWidthDp)
                    .fillMaxHeight()
                    .clip(capsuleShape)
                    .drawBehind {
                        val cr = CornerRadius(28.dp.toPx(), 28.dp.toPx())
                        // Clear frosted liquid-glass lens body with prism tint
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = if (palette.isDark) {
                                    listOf(
                                        Color.White.copy(alpha = 0.24f),
                                        AuroraCyan.copy(alpha = 0.14f),
                                        AuroraEmerald.copy(alpha = 0.18f)
                                    )
                                } else {
                                    listOf(
                                        Color.White.copy(alpha = 0.92f),
                                        Color(0xD8E8F6FF),
                                        AuroraEmerald.copy(alpha = 0.16f)
                                    )
                                }
                            ),
                            cornerRadius = cr
                        )
                        // Curved glossy top meniscus reflection (signature iOS Liquid Glass lens)
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = if (palette.isDark) 0.42f else 0.95f),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = size.height * 0.44f
                            ),
                            topLeft = Offset(3.dp.toPx(), 1.5.dp.toPx()),
                            size = Size(size.width - 6.dp.toPx(), size.height * 0.44f),
                            cornerRadius = cr
                        )
                        // Moving specular glare responding subtly to spring travel
                        val sheenX = size.width * (0.20f + 0.60f * highlightShift)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    palette.navCapsuleHighlight.copy(alpha = if (palette.isDark) 0.55f else 0.85f),
                                    Color.Transparent
                                ),
                                center = Offset(sheenX, size.height * 0.22f),
                                radius = size.width * 0.62f
                            ),
                            radius = size.width * 0.62f,
                            center = Offset(sheenX, size.height * 0.22f)
                        )
                        // Delicate bottom refraction catchlight
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    AuroraEmerald.copy(alpha = 0.72f),
                                    AuroraCyan.copy(alpha = 0.72f),
                                    Color.Transparent
                                )
                            ),
                            topLeft = Offset(size.width * 0.22f, size.height - 2.5.dp.toPx()),
                            size = Size(size.width * 0.56f, 2.dp.toPx()),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                    }
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = if (palette.isDark) 0.68f else 0.98f),
                                AuroraCyan.copy(alpha = 0.35f),
                                Color.White.copy(alpha = if (palette.isDark) 0.22f else 0.65f)
                            )
                        ),
                        shape = capsuleShape
                    )
            )

            // Navigation Tab Items
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { index, tab ->
                    val isSelected = selectedTabIndex == index
                    val proximity = (1f - abs(indicatorPos - index)).coerceIn(0f, 1f)
                    val iconScale by animateFloatAsState(
                        targetValue = if (reducedMotion) 1f else (1f + 0.12f * proximity),
                        animationSpec = spring(dampingRatio = 0.70f, stiffness = Spring.StiffnessMedium),
                        label = "tab_scale_$index"
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) palette.accentPrimary else palette.textSecondary,
                        animationSpec = tween(durationMillis = if (reducedMotion) 60 else 200),
                        label = "tab_color_$index"
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag(tab.testTag)
                            .semantics {
                                selected = isSelected
                                contentDescription = tab.label
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Tab,
                                onClick = { onTabSelected(index) }
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier
                                .size(22.dp)
                                .scale(iconScale)
                        )
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                            color = contentColor,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
