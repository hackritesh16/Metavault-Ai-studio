package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.ProcessingProgress
import com.example.engine.metadata.formatFileSize
import com.example.ui.components.GlassActionButton
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassPillBadge
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraEmerald
import com.example.ui.theme.LocalGlassPalette
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusWarning
import kotlin.math.roundToInt

/**
 * Dedicated long-running processing window for Compression and Metadata Cleaning/Verification.
 * Prevents UI freeze, displays exact required stay-open notice, real measurable progress,
 * elapsed time, reliable ETA, live output size, and safe cancellation.
 */
@Composable
fun ProcessingWindowScreen(
    progress: ProcessingProgress?,
    isCompression: Boolean,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalGlassPalette.current

    BackHandler(enabled = true) {
        onCancel()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        GlassCard(
            elevated = true,
            accentBorder = if (isCompression) AuroraCyan else AuroraEmerald,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("processing_window_card")
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GlassPillBadge(
                    text = if (isCompression) "Compression Engine" else "Metadata & Verification Engine",
                    accentColor = if (isCompression) AuroraCyan else AuroraEmerald,
                    icon = if (isCompression) Icons.Rounded.Compress else Icons.Rounded.Shield
                )

                // Progress indicator ring + percentage
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(80.dp)) {
                    val frac = progress?.progressFraction
                    if (frac != null) {
                        CircularProgressIndicator(
                            progress = { frac.coerceIn(0f, 1f) },
                            modifier = Modifier.size(80.dp),
                            strokeWidth = 6.dp,
                            color = if (isCompression) AuroraCyan else AuroraEmerald,
                            trackColor = palette.glassBorderBottom
                        )
                        Text(
                            text = "${(frac * 100).roundToInt()}%",
                            style = MaterialTheme.typography.titleLarge,
                            color = palette.textPrimary,
                            fontWeight = FontWeight.ExtraBold
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(84.dp),
                            strokeWidth = 6.dp,
                            color = if (isCompression) AuroraCyan else AuroraEmerald
                        )
                    }
                }

                Text(
                    text = progress?.fileName ?: "Preparing file…",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = progress?.stage ?: "Starting on-device operation…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isCompression) AuroraCyan else AuroraEmerald,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )

                val frac = progress?.progressFraction
                if (frac != null) {
                    LinearProgressIndicator(
                        progress = { frac.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(CircleShape),
                        color = if (isCompression) AuroraCyan else AuroraEmerald,
                        trackColor = palette.glassBorderBottom
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(CircleShape),
                        color = if (isCompression) AuroraCyan else AuroraEmerald,
                        trackColor = palette.glassBorderBottom
                    )
                }

                // Live Telemetry Grid
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TelemetryRow("Original Size", formatFileSize(progress?.originalSizeBytes ?: 0L))
                    TelemetryRow(
                        "Output Size",
                        progress?.currentOutputSizeBytes?.takeIf { it > 0L }?.let { formatFileSize(it) } ?: "Calculating…"
                    )
                    TelemetryRow("Elapsed Time", formatElapsed(progress?.elapsedMillis ?: 0L))
                    TelemetryRow(
                        "Est. Remaining",
                        progress?.estimatedRemainingMillis?.let { formatElapsed(it) } ?: "Estimating…"
                    )
                    TelemetryRow(
                        "Status",
                        if (progress?.isCancelling == true) "Cancelling…" else "Running Locally"
                    )
                }

                // Mandatory warning copy
                GlassCard(
                    accentBorder = StatusWarning,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.processing_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textPrimary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(2.dp))

                GlassActionButton(
                    text = if (progress?.isCancelling == true) "Cancelling…" else "Cancel Operation",
                    icon = Icons.Rounded.Cancel,
                    tint = StatusDanger,
                    enabled = progress?.isCancelling != true,
                    onClick = onCancel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("processing_cancel_btn")
                )
            }
        }
    }
}

@Composable
private fun TelemetryRow(label: String, value: String) {
    val palette = LocalGlassPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
        Text(value, style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
    }
}

private fun formatElapsed(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60
    val sec = totalSec % 60
    return if (min > 0) "${min}m ${sec}s" else "${sec}s"
}
