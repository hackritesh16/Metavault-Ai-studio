package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.HistoryEntity
import com.example.domain.model.FileCategory
import com.example.domain.model.StorageOverview
import com.example.engine.metadata.formatFileSize
import com.example.ui.components.AuroraPrimaryButton
import com.example.ui.components.GlassActionButton
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassPillBadge
import com.example.ui.components.MetaVaultShieldLogo
import com.example.ui.components.categoryColor
import com.example.ui.components.categoryIcon
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraEmerald
import com.example.ui.theme.LocalGlassPalette
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusVerified
import com.example.ui.viewmodel.BrowserUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeDashboardScreen(
    browserState: BrowserUiState,
    recentHistory: List<HistoryEntity>,
    allHistoryCount: Int,
    storageOverview: StorageOverview,
    onScanFolderClick: () -> Unit,
    onQuickCleanPickClick: () -> Unit,
    onBrowseAllClick: () -> Unit,
    onCategoryClick: (FileCategory) -> Unit,
    onHistoryItemClick: (HistoryEntity) -> Unit,
    onViewAllHistoryClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalGlassPalette.current
    val counts = browserState.categoryCounts
    val totalAccessible = browserState.files.size

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Brand Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MetaVaultShieldLogo(size = 46.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "MetaVault",
                            style = MaterialTheme.typography.headlineMedium,
                            color = palette.textPrimary,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Clean • Protect • Stay Private",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                }
                GlassPillBadge(
                    text = "Offline",
                    accentColor = AuroraEmerald,
                    icon = Icons.Rounded.VerifiedUser
                )
            }
        }

        // Privacy Status Card
        item {
            GlassCard(
                elevated = true,
                accentBorder = AuroraEmerald,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(AuroraEmerald.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = "Privacy Vault Active",
                                    tint = AuroraEmerald,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "On-Device Privacy Vault",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.textPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (storageOverview.connectedFolderCount > 0) {
                                        "${storageOverview.connectedFolderCount} folder(s) connected • Zero cloud uploads"
                                    } else {
                                        "Pick any file or connect a folder • Zero cloud uploads"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary
                                )
                            }
                        }
                        if (browserState.isScanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = AuroraEmerald
                            )
                        }
                    }

                    // Honest live stats strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StatChipBox(
                            label = "Accessible",
                            value = totalAccessible.toString(),
                            accent = AuroraCyan,
                            modifier = Modifier.weight(1f)
                        )
                        StatChipBox(
                            label = "Processed",
                            value = allHistoryCount.toString(),
                            accent = AuroraEmerald,
                            modifier = Modifier.weight(1f)
                        )
                        StatChipBox(
                            label = "Folders",
                            value = storageOverview.connectedFolderCount.toString(),
                            accent = palette.accentTertiary,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Primary Actions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AuroraPrimaryButton(
                            text = "Quick Clean",
                            icon = Icons.Rounded.AutoFixHigh,
                            onClick = onQuickCleanPickClick,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("home_quick_clean_btn")
                        )
                        GlassActionButton(
                            text = "Scan Folder",
                            icon = Icons.Rounded.Radar,
                            onClick = onScanFolderClick,
                            tint = AuroraCyan,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("home_scan_folder_btn")
                        )
                    }

                    GlassActionButton(
                        text = "Browse All Accessible Files",
                        icon = Icons.Rounded.FolderOpen,
                        onClick = onBrowseAllClick,
                        tint = palette.textSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_browse_files_btn")
                    )
                }
            }
        }

        // Categories Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "File Categories",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (totalAccessible == 0) "Connect folder to index" else "$totalAccessible indexed",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted
                )
            }
        }

        // Category Cards Grid (2 rows + full-width 5th card)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CategoryDashboardCard(
                        category = FileCategory.IMAGE,
                        count = counts[FileCategory.IMAGE] ?: 0,
                        subtitle = "JPG • PNG • WebP",
                        onClick = { onCategoryClick(FileCategory.IMAGE) },
                        modifier = Modifier.weight(1f)
                    )
                    CategoryDashboardCard(
                        category = FileCategory.VIDEO,
                        count = counts[FileCategory.VIDEO] ?: 0,
                        subtitle = "MP4 • MOV",
                        onClick = { onCategoryClick(FileCategory.VIDEO) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CategoryDashboardCard(
                        category = FileCategory.AUDIO,
                        count = counts[FileCategory.AUDIO] ?: 0,
                        subtitle = "MP3 • M4A • FLAC • OGG",
                        onClick = { onCategoryClick(FileCategory.AUDIO) },
                        modifier = Modifier.weight(1f)
                    )
                    CategoryDashboardCard(
                        category = FileCategory.PDF,
                        count = counts[FileCategory.PDF] ?: 0,
                        subtitle = "Info Dict • XMP",
                        onClick = { onCategoryClick(FileCategory.PDF) },
                        modifier = Modifier.weight(1f)
                    )
                }
                CategoryDashboardCard(
                    category = FileCategory.DOCUMENT,
                    count = counts[FileCategory.DOCUMENT] ?: 0,
                    subtitle = "DOCX • XLSX • PPTX",
                    onClick = { onCategoryClick(FileCategory.DOCUMENT) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Device Storage Overview
        if (storageOverview.totalBytes > 0L) {
            item {
                val usedBytes = (storageOverview.totalBytes - storageOverview.availableBytes).coerceAtLeast(0L)
                val usedFraction = (usedBytes.toFloat() / storageOverview.totalBytes.toFloat()).coerceIn(0f, 1f)
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Storage,
                                    contentDescription = "Storage",
                                    tint = AuroraCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Device Storage",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.textPrimary
                                )
                            }
                            Text(
                                text = "${formatFileSize(storageOverview.availableBytes)} free",
                                style = MaterialTheme.typography.labelMedium,
                                color = AuroraEmerald
                            )
                        }
                        LinearProgressIndicator(
                            progress = { usedFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                            color = AuroraCyan,
                            trackColor = palette.glassBorderBottom
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Vault Exports: ${formatFileSize(storageOverview.vaultExportsBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                            Text(
                                text = "Temp Cache: ${formatFileSize(storageOverview.tempCacheBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            }
        }

        // Recent History Section
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recent Processing",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.Bold
                )
                if (recentHistory.isNotEmpty()) {
                    GlassPillBadge(
                        text = "View All",
                        accentColor = AuroraCyan,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onViewAllHistoryClick)
                            .testTag("home_view_all_history")
                    )
                }
            }
        }

        if (recentHistory.isEmpty()) {
            item {
                GlassCard(
                    onClick = onQuickCleanPickClick,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = AuroraEmerald.copy(alpha = 0.75f),
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "No processed files yet",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Tap Quick Clean to inspect embedded GPS, camera, author, or document metadata on your device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                }
            }
        } else {
            items(recentHistory, key = { it.id }) { entry ->
                RecentHistoryRow(entry = entry, onClick = { onHistoryItemClick(entry) })
            }
        }
    }
}

@Composable
private fun StatChipBox(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val palette = LocalGlassPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.11f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = accent,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = palette.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun CategoryDashboardCard(
    category: FileCategory,
    count: Int,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalGlassPalette.current
    val accent = categoryColor(category)
    GlassCard(
        onClick = onClick,
        accentBorder = accent.copy(alpha = 0.45f),
        contentPadding = PaddingValues(14.dp),
        modifier = modifier.testTag("category_card_${category.name.lowercase()}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = categoryIcon(category),
                        contentDescription = category.displayName,
                        tint = accent,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = category.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.textPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleMedium,
                color = accent,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

@Composable
private fun RecentHistoryRow(
    entry: HistoryEntity,
    onClick: () -> Unit
) {
    val palette = LocalGlassPalette.current
    val isOk = entry.status == "Completed"
    val timeStr = SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(entry.timestampMillis))
    GlassCard(
        onClick = onClick,
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = entry.status,
                    tint = if (isOk) StatusVerified else StatusDanger,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = entry.originalFileName,
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${entry.operationType} • $timeStr" +
                            if (entry.removedFieldCount > 0) " • ${entry.removedFieldCount} removed" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isOk && entry.outputSizeBytes > 0L) {
                Text(
                    text = formatFileSize(entry.outputSizeBytes),
                    style = MaterialTheme.typography.labelMedium,
                    color = AuroraEmerald
                )
            }
        }
    }
}
