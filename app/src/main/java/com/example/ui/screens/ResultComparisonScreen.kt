package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.domain.model.FileCategory
import com.example.domain.model.OperationResult
import com.example.domain.model.VerificationStatus
import com.example.engine.metadata.formatFileSize
import com.example.ui.components.AuroraPrimaryButton
import com.example.ui.components.GlassActionButton
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassPillBadge
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraEmerald
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalGlassPalette
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusVerified
import com.example.ui.theme.StatusWarning
import java.io.File
import java.util.Locale

@Composable
fun ResultComparisonScreen(
    result: OperationResult?,
    onBack: () -> Unit,
    onOpenFile: (OperationResult) -> Unit,
    onShareFile: (OperationResult) -> Unit,
    onSaveCopy: (OperationResult) -> Unit,
    onViewOutputMetadata: (OperationResult) -> Unit,
    onBackToHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalGlassPalette.current
    if (result == null) {
        onBack()
        return
    }

    val verStatus = result.verificationReport?.status
    val statusColor = when {
        !result.succeeded -> StatusDanger
        verStatus == VerificationStatus.PARTIALLY_VERIFIED -> StatusWarning
        else -> StatusVerified
    }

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
                modifier = Modifier.testTag("result_back_btn")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = palette.textPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${result.operationType.label} Result",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = if (result.succeeded) "Original preserved untouched" else "Operation failed",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Verification / Outcome Banner
            item {
                GlassCard(elevated = true, accentBorder = statusColor, modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(
                                imageVector = when {
                                    !result.succeeded -> Icons.Rounded.ErrorOutline
                                    verStatus == VerificationStatus.PARTIALLY_VERIFIED -> Icons.Rounded.WarningAmber
                                    else -> Icons.Rounded.CheckCircle
                                },
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(30.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = when {
                                        !result.succeeded -> "Processing Failed"
                                        verStatus != null -> "Output ${verStatus.label}"
                                        else -> "Saved Verified Copy"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.textPrimary,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    text = result.errorMessage
                                        ?: result.verificationReport?.summaryMessage
                                        ?: "Completed in ${formatDurationMs(result.durationMillis)}.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                }
            }

            // Before / After Image Preview when applicable
            if (result.succeeded && result.category == FileCategory.IMAGE && !result.outputFilePath.isNullOrBlank()) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Before & After Preview", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary, fontWeight = FontWeight.Bold)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(LocalContext.current)
                                            .data(Uri.parse(result.originalUriString))
                                            .size(360)
                                            .build(),
                                        contentDescription = "Before image",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1.2f)
                                            .clip(RoundedCornerShape(14.dp))
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text("Before (${formatFileSize(result.originalSizeBytes)})", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                }
                                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(LocalContext.current)
                                            .data(File(result.outputFilePath))
                                            .size(360)
                                            .build(),
                                        contentDescription = "After image",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1.2f)
                                            .clip(RoundedCornerShape(14.dp))
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text("After (${formatFileSize(result.outputSizeBytes)})", style = MaterialTheme.typography.labelSmall, color = AuroraEmerald)
                                }
                            }
                        }
                    }
                }
            }

            // File & Size Comparison Details
            if (result.succeeded) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Comparison Summary", style = MaterialTheme.typography.titleSmall, color = AuroraCyan, fontWeight = FontWeight.ExtraBold)
                            ComparisonLine("Original File", result.originalFileName)
                            ComparisonLine("Output File", result.outputFileName)
                            ComparisonLine("Original Size", formatFileSize(result.originalSizeBytes))
                            ComparisonLine("New Size", formatFileSize(result.outputSizeBytes))
                            val diffText = when {
                                result.sizeDeltaBytes < 0L ->
                                    "-${formatFileSize(-result.sizeDeltaBytes)} (${String.format(Locale.US, "%.1f", result.savingsPercent)}% smaller)"
                                result.sizeDeltaBytes > 0L ->
                                    "+${formatFileSize(result.sizeDeltaBytes)}"
                                else -> "0 B (unchanged)"
                            }
                            ComparisonLine("Size Difference", diffText, highlight = result.sizeDeltaBytes <= 0L)
                            ComparisonLine("Duration", formatDurationMs(result.durationMillis))
                            ComparisonLine("Saved Location", result.outputDisplayLocation)
                        }
                    }
                }
            }

            // Verification Metadata Diff Sections
            result.verificationReport?.let { report ->
                if (report.removedFields.isNotEmpty()) {
                    item {
                        GlassCard(accentBorder = AuroraEmerald, modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Removed Metadata (${report.removedFields.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = AuroraEmerald,
                                    fontWeight = FontWeight.Bold
                                )
                                report.removedFields.forEach { field ->
                                    Text(
                                        text = "• ${field.label}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                if (report.modifiedFields.isNotEmpty()) {
                    item {
                        GlassCard(accentBorder = AuroraCyan, modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Updated Metadata (${report.modifiedFields.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = AuroraCyan,
                                    fontWeight = FontWeight.Bold
                                )
                                report.modifiedFields.forEach { (before, after) ->
                                    Text(
                                        text = "• ${after.label}: ${before.value} → ${after.value}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = palette.textPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                if (report.remainingEmbeddedFields.isNotEmpty()) {
                    item {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Remaining Embedded Metadata (${report.remainingEmbeddedFields.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.textPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                                report.remainingEmbeddedFields.forEach { field ->
                                    Text(
                                        text = "• ${field.label}: ${field.value}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                if (report.unverifiedFields.isNotEmpty()) {
                    item {
                        GlassCard(accentBorder = StatusWarning, modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Unverified / Could Not Remove (${report.unverifiedFields.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = StatusWarning,
                                    fontWeight = FontWeight.Bold
                                )
                                report.unverifiedFields.forEach { field ->
                                    Text("• ${field.label}", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                                }
                            }
                        }
                    }
                }
            }

            if (result.notes.isNotEmpty()) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Info, contentDescription = null, tint = AuroraCyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Processing Notes", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                            }
                            result.notes.forEach { note ->
                                Text("• $note", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                            }
                        }
                    }
                }
            }

            // Action Buttons
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (result.succeeded) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AuroraPrimaryButton(
                                text = "Open File",
                                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                                onClick = { onOpenFile(result) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("result_open_file_btn")
                            )
                            GlassActionButton(
                                text = "Share File",
                                icon = Icons.Rounded.Share,
                                onClick = { onShareFile(result) },
                                tint = AuroraCyan,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("result_share_file_btn")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GlassActionButton(
                                text = "Save Copy",
                                icon = Icons.Rounded.SaveAs,
                                onClick = { onSaveCopy(result) },
                                tint = AuroraEmerald,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("result_save_copy_btn")
                            )
                            GlassActionButton(
                                text = "View Metadata",
                                icon = Icons.Rounded.Search,
                                onClick = { onViewOutputMetadata(result) },
                                tint = palette.accentTertiary,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("result_view_metadata_btn")
                            )
                        }
                    }
                    GlassActionButton(
                        text = "Back to Home",
                        icon = Icons.Rounded.Home,
                        onClick = onBackToHome,
                        tint = palette.textSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("result_back_home_btn")
                    )
                }
            }
        }
    }
}

@Composable
private fun ComparisonLine(label: String, value: String, highlight: Boolean = false) {
    val palette = LocalGlassPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = if (highlight) AuroraEmerald else palette.textPrimary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatDurationMs(ms: Long): String =
    if (ms < 1000L) "${ms} ms" else String.format(Locale.US, "%.1f s", ms / 1000.0)
