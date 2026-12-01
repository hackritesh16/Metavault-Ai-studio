package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.BatchItemState
import com.example.domain.model.BatchItemStatus
import com.example.domain.model.BatchSessionState
import com.example.domain.model.OperationResult
import com.example.engine.metadata.formatFileSize
import com.example.ui.components.AuroraPrimaryButton
import com.example.ui.components.GlassActionButton
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassPillBadge
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraEmerald
import com.example.ui.theme.LocalGlassPalette
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusVerified
import com.example.ui.theme.StatusWarning
import kotlin.math.roundToInt

@Composable
fun BatchProcessingScreen(
    session: BatchSessionState,
    onBack: () -> Unit,
    onCancel: () -> Unit,
    onRetryFailed: () -> Unit,
    onOpenResult: (OperationResult) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalGlassPalette.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("batch_back_btn")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = palette.textPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Batch ${session.mode.label}",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "${session.completedCount} verified • ${session.failedCount} failed • ${session.totalCount} total",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
        }

        // Overall progress summary card
        GlassCard(
            elevated = true,
            accentBorder = if (session.isRunning) AuroraCyan else AuroraEmerald,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            session.isRunning -> "Processing Batch Queue…"
                            session.isCancelled -> "Batch Cancelled"
                            else -> "Batch Complete"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.textPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${(session.overallProgress * 100).roundToInt()}%",
                        style = MaterialTheme.typography.titleMedium,
                        color = AuroraEmerald,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                LinearProgressIndicator(
                    progress = { session.overallProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape),
                    color = AuroraEmerald,
                    trackColor = palette.glassBorderBottom
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassPillBadge("Verified: ${session.completedCount}", StatusVerified)
                    if (session.failedCount > 0) {
                        GlassPillBadge("Failed: ${session.failedCount}", StatusDanger)
                    }
                    GlassPillBadge("Total: ${session.totalCount}", AuroraCyan)
                }

                if (session.isRunning) {
                    GlassActionButton(
                        text = "Cancel Batch",
                        icon = Icons.Rounded.Cancel,
                        tint = StatusDanger,
                        onClick = onCancel,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("batch_cancel_btn")
                    )
                } else if (session.failedCount > 0 || session.isCancelled) {
                    AuroraPrimaryButton(
                        text = "Retry Failed / Remaining",
                        icon = Icons.Rounded.Refresh,
                        onClick = onRetryFailed,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("batch_retry_btn")
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(session.items, key = { it.file.uriString }) { item ->
                BatchItemCard(
                    item = item,
                    onClick = { item.result?.let(onOpenResult) }
                )
            }
        }
    }
}

@Composable
private fun BatchItemCard(
    item: BatchItemState,
    onClick: () -> Unit
) {
    val palette = LocalGlassPalette.current
    val statusColor = when (item.status) {
        BatchItemStatus.VERIFIED -> StatusVerified
        BatchItemStatus.FAILED -> StatusDanger
        BatchItemStatus.CANCELLED -> StatusWarning
        BatchItemStatus.PROCESSING, BatchItemStatus.VERIFYING -> AuroraCyan
        BatchItemStatus.PENDING -> palette.textMuted
    }

    GlassCard(
        onClick = if (item.result != null) onClick else null,
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (item.status) {
                    BatchItemStatus.PROCESSING, BatchItemStatus.VERIFYING -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = AuroraCyan
                        )
                    }
                    BatchItemStatus.VERIFIED -> Icon(Icons.Rounded.CheckCircle, contentDescription = "Verified", tint = StatusVerified, modifier = Modifier.size(22.dp))
                    BatchItemStatus.FAILED -> Icon(Icons.Rounded.ErrorOutline, contentDescription = "Failed", tint = StatusDanger, modifier = Modifier.size(22.dp))
                    else -> Icon(Icons.Rounded.HourglassTop, contentDescription = item.status.label, tint = statusColor, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.file.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.textPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = when {
                        item.errorMessage != null -> item.errorMessage
                        item.result != null -> {
                            val r = item.result
                            val rem = r.verificationReport?.removedFields?.size ?: 0
                            "${formatFileSize(r.originalSizeBytes)} → ${formatFileSize(r.outputSizeBytes)}" +
                                if (rem > 0) " • $rem fields stripped" else ""
                        }
                        item.snapshot != null -> "${item.snapshot.embeddedFields.size} embedded fields found"
                        else -> "${formatFileSize(item.file.sizeBytes)} • ${item.status.label}"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.errorMessage != null) StatusDanger else palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                GlassPillBadge(text = item.status.label, accentColor = statusColor)
            }

            if (item.status == BatchItemStatus.PROCESSING || item.status == BatchItemStatus.VERIFYING) {
                LinearProgressIndicator(
                    progress = { item.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = AuroraCyan,
                    trackColor = palette.glassBorderBottom
                )
            }
        }
    }
}
