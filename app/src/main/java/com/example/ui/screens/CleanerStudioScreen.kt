package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.FormatCapabilities
import com.example.ui.components.AuroraPrimaryButton
import com.example.ui.components.GlassActionButton
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassPillBadge
import com.example.ui.components.categoryColor
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraEmerald
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.LocalGlassPalette

/**
 * Cleaner & Compression Studio tab.
 * Enforces complete separation between Metadata Cleaning/Editing and Compression workflows.
 */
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
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Privacy & Media Studio",
                    style = MaterialTheme.typography.headlineSmall,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Separate workflows for lossless metadata cleaning and file compression.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
        }

        // Workflow 1: Metadata Inspector & Cleaner
        item {
            GlassCard(
                elevated = true,
                accentBorder = AuroraEmerald,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            tint = AuroraEmerald,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Metadata Cleaner & Editor",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Inspect, edit, strip & verify without pixel/audio recompression.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }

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
                            text = "PDF / Audio / Doc",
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
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Compress,
                            contentDescription = null,
                            tint = AuroraCyan,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Compression & Format Converter",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Compress JPG, PNG, WebP, MP4, MOV, audio, or optimize PDFs with progress & cancel support.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }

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
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Layers,
                            contentDescription = null,
                            tint = AuroraViolet,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Batch Processing Queue",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Process multiple files sequentially with per-file verification, cancel & retry.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }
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
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Verified On-Device Format Support",
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary,
                fontWeight = FontWeight.Bold
            )
        }

        items(FormatCapabilities.supportedMatrix, key = { it.extension }) { cap ->
            val accent = categoryColor(cap.category)
            GlassCard(
                contentPadding = PaddingValues(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${cap.formatLabel} (.${cap.extension})",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.textPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (cap.canClean) GlassPillBadge("Clean", AuroraEmerald)
                            if (cap.canEdit) GlassPillBadge("Edit", AuroraCyan)
                            if (cap.canCompress) GlassPillBadge("Compress", accent)
                        }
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
