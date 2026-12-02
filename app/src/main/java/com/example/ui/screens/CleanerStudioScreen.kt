package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.FormatCapabilities
import com.example.ui.components.AuroraPrimaryButton
import com.example.ui.components.GlassActionButton
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassPillBadge
import com.example.ui.components.categoryColor
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraEmerald
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalGlassPalette

/**
 * Cleaner & Compression Studio tab.
 * Enforces complete separation between Metadata Cleaning/Editing and Compression workflows.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CleanerStudioScreen(
    onPickPhotoForMetadata: () -> Unit,
    onPickDocumentForMetadata: () -> Unit,
    onPickFileForCompression: () -> Unit,
    onPickMultipleForBatchClean: () -> Unit,
    onPickMultipleForBatchCompress: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalGlassPalette.current

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "ON-DEVICE WORKFLOWS",
                    style = MaterialTheme.typography.labelSmall,
                    color = AuroraEmerald,
                    letterSpacing = 1.4.sp
                )
                Text(
                    text = "Privacy & Media Studio",
                    style = MaterialTheme.typography.headlineLarge,
                    color = palette.textPrimary
                )
                Text(
                    text = "Dedicated lossless metadata cleaning and separate compression tools.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }
        }

        // Workflow 1: Metadata Inspector & Cleaner
        item {
            GlassCard(
                elevated = true,
                accentBorder = AuroraEmerald,
                contentPadding = PaddingValues(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    StudioWorkflowHeader(
                        icon = Icons.Rounded.AutoFixHigh,
                        accent = AuroraEmerald,
                        eyebrow = "LOSSLESS PRIVACY",
                        title = "Metadata Cleaner & Editor",
                        subtitle = "Inspect, edit, strip & verify without pixel or audio recompression."
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AuroraPrimaryButton(
                            text = "Photo / Video",
                            icon = Icons.Rounded.PhotoLibrary,
                            onClick = onPickPhotoForMetadata,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("studio_clean_media_btn")
                        )
                        GlassActionButton(
                            text = "PDF / Doc",
                            icon = Icons.Rounded.FileOpen,
                            onClick = onPickDocumentForMetadata,
                            tint = AuroraEmerald,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("studio_clean_doc_btn")
                        )
                    }
                }
            }
        }

        // Workflow 2: Separate Compression & Format Conversion Studio
        item {
            GlassCard(
                elevated = true,
                accentBorder = AuroraCyan,
                contentPadding = PaddingValues(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    StudioWorkflowHeader(
                        icon = Icons.Rounded.Compress,
                        accent = AuroraCyan,
                        eyebrow = "SIZE & FORMAT ENGINE",
                        title = "Compression & Converter",
                        subtitle = "Compress JPG, PNG, WebP, MP4, MOV, audio, or optimize PDFs with safe cancel."
                    )

                    GlassActionButton(
                        text = "Select File to Compress or Convert",
                        icon = Icons.Rounded.Compress,
                        onClick = onPickFileForCompression,
                        tint = AuroraCyan,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("studio_compress_btn")
                    )
                }
            }
        }

        // Workflow 3: Batch Processing Queue
        item {
            GlassCard(
                accentBorder = AuroraViolet,
                contentPadding = PaddingValues(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    StudioWorkflowHeader(
                        icon = Icons.Rounded.Layers,
                        accent = AuroraViolet,
                        eyebrow = "MULTI-FILE QUEUE",
                        title = "Batch Processing",
                        subtitle = "Process multiple files sequentially with per-file verification, cancel & retry."
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GlassActionButton(
                            text = "Batch Clean",
                            icon = Icons.Rounded.VerifiedUser,
                            onClick = onPickMultipleForBatchClean,
                            tint = AuroraEmerald,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("studio_batch_clean_btn")
                        )
                        GlassActionButton(
                            text = "Batch Compress",
                            icon = Icons.Rounded.Compress,
                            onClick = onPickMultipleForBatchCompress,
                            tint = AuroraViolet,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("studio_batch_compress_btn")
                        )
                    }
                }
            }
        }

        // Accurate Supported Format Matrix
        item {
            Spacer(Modifier.height(2.dp))
            Column {
                Text(
                    text = "CAPABILITIES",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                    letterSpacing = 1.2.sp
                )
                Text(
                    text = "Verified On-Device Format Support",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary
                )
            }
        }

        items(FormatCapabilities.supportedMatrix, key = { it.extension }) { cap ->
            val accent = categoryColor(cap.category)
            GlassCard(
                contentPadding = PaddingValues(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = cap.formatLabel,
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.textPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = ".${cap.extension.uppercase()}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = accent
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (cap.canClean) GlassPillBadge("Clean", AuroraEmerald)
                        if (cap.canEdit) GlassPillBadge("Edit", AuroraCyan)
                        if (cap.canCompress) GlassPillBadge("Compress", accent)
                    }
                    Text(
                        text = cap.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioWorkflowHeader(
    icon: ImageVector,
    accent: Color,
    eyebrow: String,
    title: String,
    subtitle: String
) {
    val palette = LocalGlassPalette.current
    Row(verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = eyebrow,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                letterSpacing = 1.sp
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )
        }
    }
}
