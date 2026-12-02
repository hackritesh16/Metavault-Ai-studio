package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.domain.model.BatchOperationMode
import com.example.domain.model.BrowserViewMode
import com.example.domain.model.FileCategory
import com.example.domain.model.SortOrder
import com.example.domain.model.VaultFileItem
import com.example.engine.metadata.formatFileSize
import com.example.ui.components.AuroraPrimaryButton
import com.example.ui.components.GlassActionButton
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassPillBadge
import com.example.ui.components.categoryColor
import com.example.ui.components.categoryIcon
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraEmerald
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalGlassPalette
import com.example.ui.theme.StatusWarning
import com.example.ui.viewmodel.BrowserUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileBrowserScreen(
    state: BrowserUiState,
    onCategorySelected: (FileCategory) -> Unit,
    onSearchChanged: (String) -> Unit,
    onSortChanged: (SortOrder) -> Unit,
    onToggleViewMode: () -> Unit,
    onPickPhotosVideos: () -> Unit,
    onPickDocuments: () -> Unit,
    onConnectFolder: () -> Unit,
    onFileInspectClick: (VaultFileItem) -> Unit,
    onFileCompressClick: (VaultFileItem) -> Unit,
    onToggleSelect: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onBatchAction: (List<VaultFileItem>, BatchOperationMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalGlassPalette.current
    var sortMenuExpanded by remember { mutableStateOf(false) }
    val filtered = state.filteredFiles
    val inSelectionMode = state.selectedUris.isNotEmpty()

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(14.dp))

        // Top Title & Actions Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (inSelectionMode) "${state.selectedUris.size} Selected" else "File Browser",
                    style = MaterialTheme.typography.headlineLarge,
                    color = palette.textPrimary
                )
                Text(
                    text = "${filtered.size} file(s) visible • Tap to inspect metadata",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (inSelectionMode) {
                    IconButton(
                        onClick = onSelectAll,
                        modifier = Modifier.testTag("browser_select_all_btn")
                    ) {
                        Icon(Icons.Rounded.SelectAll, contentDescription = "Select All", tint = AuroraEmerald)
                    }
                    IconButton(
                        onClick = onClearSelection,
                        modifier = Modifier.testTag("browser_clear_selection_btn")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear Selection", tint = palette.textPrimary)
                    }
                } else {
                    Box {
                        IconButton(
                            onClick = { sortMenuExpanded = true },
                            modifier = Modifier.testTag("browser_sort_btn")
                        ) {
                            Icon(Icons.Rounded.Sort, contentDescription = "Sort Files", tint = palette.textPrimary)
                        }
                        DropdownMenu(
                            expanded = sortMenuExpanded,
                            onDismissRequest = { sortMenuExpanded = false }
                        ) {
                            SortOrder.entries.forEach { order ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = order.displayName,
                                            fontWeight = if (order == state.sortOrder) FontWeight.Bold else FontWeight.Normal,
                                            color = if (order == state.sortOrder) AuroraEmerald else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        onSortChanged(order)
                                        sortMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = onToggleViewMode,
                        modifier = Modifier.testTag("browser_toggle_view_btn")
                    ) {
                        Icon(
                            imageVector = if (state.viewMode == BrowserViewMode.LIST) Icons.Rounded.GridView else Icons.Rounded.ViewList,
                            contentDescription = "Switch View Mode",
                            tint = palette.textPrimary
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Quick Picker Strip (Photo Picker + SAF Docs + Connect Folder)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GlassActionButton(
                text = "Media",
                icon = Icons.Rounded.PhotoLibrary,
                onClick = onPickPhotosVideos,
                tint = AuroraEmerald,
                modifier = Modifier
                    .weight(1f)
                    .testTag("browser_pick_media_btn")
            )
            GlassActionButton(
                text = "Docs",
                icon = Icons.Rounded.FileOpen,
                onClick = onPickDocuments,
                tint = AuroraCyan,
                modifier = Modifier
                    .weight(1f)
                    .testTag("browser_pick_docs_btn")
            )
            GlassActionButton(
                text = "Folder",
                icon = Icons.Rounded.CreateNewFolder,
                onClick = onConnectFolder,
                tint = palette.accentTertiary,
                modifier = Modifier
                    .weight(1f)
                    .testTag("browser_connect_folder_btn")
            )
        }

        Spacer(Modifier.height(10.dp))

        // Search Field
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onSearchChanged,
            singleLine = true,
            placeholder = { Text("Search by filename or extension…", color = palette.textMuted) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.textSecondary) },
            trailingIcon = {
                if (state.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChanged("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear search", tint = palette.textSecondary)
                    }
                }
            },
            shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = palette.glassFill,
                unfocusedContainerColor = palette.glassFill,
                focusedBorderColor = AuroraEmerald,
                unfocusedBorderColor = palette.glassBorderBottom,
                focusedTextColor = palette.textPrimary,
                unfocusedTextColor = palette.textPrimary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("browser_search_input")
        )

        Spacer(Modifier.height(8.dp))

        // Category Filter Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                FileCategory.ALL,
                FileCategory.IMAGE,
                FileCategory.VIDEO,
                FileCategory.AUDIO,
                FileCategory.PDF,
                FileCategory.DOCUMENT
            ).forEach { cat ->
                val selected = state.selectedCategory == cat
                FilterChip(
                    selected = selected,
                    onClick = { onCategorySelected(cat) },
                    label = { Text(cat.displayName, style = MaterialTheme.typography.labelMedium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AuroraEmerald.copy(alpha = 0.22f),
                        selectedLabelColor = AuroraEmerald,
                        containerColor = palette.glassFill,
                        labelColor = palette.textSecondary
                    ),
                    modifier = Modifier.testTag("filter_chip_${cat.name.lowercase()}")
                )
            }
        }

        // Batch Actions Bar when multi-selection active
        AnimatedVisibility(visible = inSelectionMode) {
            GlassCard(
                elevated = true,
                accentBorder = AuroraEmerald,
                contentPadding = PaddingValues(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AuroraPrimaryButton(
                        text = "Clean (${state.selectedUris.size})",
                        icon = Icons.Rounded.AutoFixHigh,
                        onClick = { onBatchAction(state.selectedFiles, BatchOperationMode.CLEAN_METADATA) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("batch_clean_btn")
                    )
                    GlassActionButton(
                        text = "Compress",
                        icon = Icons.Rounded.Compress,
                        onClick = { onBatchAction(state.selectedFiles, BatchOperationMode.COMPRESS) },
                        tint = AuroraCyan,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("batch_compress_btn")
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // File List / Grid / Empty State
        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = 100.dp),
                contentAlignment = Alignment.Center
            ) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CreateNewFolder,
                            contentDescription = null,
                            tint = AuroraCyan,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "No accessible files in this view",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.textPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "MetaVault respects Android privacy—pick photos/videos, select documents, or connect a folder (including SD cards) to browse and process files locally.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                        AuroraPrimaryButton(
                            text = "Connect Folder to Browse",
                            icon = Icons.Rounded.CreateNewFolder,
                            onClick = onConnectFolder,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        } else if (state.viewMode == BrowserViewMode.LIST) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.uriString }) { file ->
                    val isSelected = file.uriString in state.selectedUris
                    FileListRowCard(
                        file = file,
                        isSelected = isSelected,
                        onClick = {
                            if (inSelectionMode) onToggleSelect(file.uriString)
                            else onFileInspectClick(file)
                        },
                        onLongClick = { onToggleSelect(file.uriString) },
                        onCompressClick = { onFileCompressClick(file) }
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 152.dp),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.uriString }) { file ->
                    val isSelected = file.uriString in state.selectedUris
                    FileGridCard(
                        file = file,
                        isSelected = isSelected,
                        onClick = {
                            if (inSelectionMode) onToggleSelect(file.uriString)
                            else onFileInspectClick(file)
                        },
                        onLongClick = { onToggleSelect(file.uriString) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileListRowCard(
    file: VaultFileItem,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCompressClick: () -> Unit
) {
    val palette = LocalGlassPalette.current
    val accent = categoryColor(file.category)
    val dateStr = SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(file.lastModifiedMillis))

    GlassCard(
        elevated = isSelected,
        accentBorder = if (isSelected) AuroraEmerald else null,
        contentPadding = PaddingValues(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FileThumbnailBox(file = file, isSelected = isSelected, modifier = Modifier.size(50.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${formatFileSize(file.sizeBytes)} • $dateStr • ${file.sourceLabel}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassPillBadge(
                        text = file.capability.formatLabel,
                        accentColor = accent
                    )
                    GlassPillBadge(
                        text = if (file.capability.canClean) "Cleanable" else "Read-Only",
                        accentColor = if (file.capability.canClean) AuroraEmerald else StatusWarning
                    )
                }
            }
            if (file.capability.canCompress) {
                IconButton(
                    onClick = onCompressClick,
                    modifier = Modifier.testTag("file_compress_icon_${file.name}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Compress,
                        contentDescription = "Compress ${file.name}",
                        tint = AuroraCyan
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileGridCard(
    file: VaultFileItem,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val palette = LocalGlassPalette.current
    val accent = categoryColor(file.category)
    GlassCard(
        elevated = isSelected,
        accentBorder = if (isSelected) AuroraEmerald else null,
        contentPadding = PaddingValues(10.dp),
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FileThumbnailBox(
                file = file,
                isSelected = isSelected,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.25f)
            )
            Text(
                text = file.name,
                style = MaterialTheme.typography.titleSmall,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formatFileSize(file.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
                GlassPillBadge(
                    text = file.capability.formatLabel,
                    accentColor = accent
                )
            }
        }
    }
}

@Composable
private fun FileThumbnailBox(
    file: VaultFileItem,
    isSelected: Boolean,
    modifier: Modifier = Modifier
) {
    val accent = categoryColor(file.category)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        if (file.category == FileCategory.IMAGE) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(file.uri)
                    .size(220)
                    .crossfade(true)
                    .build(),
                contentDescription = file.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = categoryIcon(file.category),
                contentDescription = file.category.displayName,
                tint = accent,
                modifier = Modifier.size(26.dp)
            )
        }

        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Selected",
                    tint = AuroraEmerald,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                )
            }
        }
    }
}
