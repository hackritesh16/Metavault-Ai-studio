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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.MetadataEditRequest
import com.example.domain.model.MetadataField
import com.example.domain.model.MetadataGroup
import com.example.domain.model.MetadataSnapshot
import com.example.domain.model.MetadataSource
import com.example.domain.model.RemovalCategory
import com.example.domain.model.RemovalOptions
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
import com.example.ui.viewmodel.InspectorUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetadataInspectorScreen(
    state: InspectorUiState,
    defaultStripTimestamps: Boolean,
    onBack: () -> Unit,
    onToggleExtendedData: () -> Unit,
    onCopyMessage: (String) -> Unit,
    onStartRemoveMetadata: (RemovalOptions) -> Unit,
    onStartEditMetadata: (MetadataEditRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalGlassPalette.current
    val clipboard = LocalClipboardManager.current

    var showRemoveSheet by remember { mutableStateOf(false) }
    var showEditSheet by remember { mutableStateOf(false) }

    val snapshot = state.snapshot
    val file = state.activeFile

    // Remove Metadata Bottom Sheet
    if (showRemoveSheet && snapshot != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var removeAll by remember { mutableStateOf(true) }
        val selectedCats = remember {
            mutableStateMapOf(
                RemovalCategory.GPS_LOCATION to true,
                RemovalCategory.TIMESTAMPS to defaultStripTimestamps,
                RemovalCategory.DEVICE_CAMERA to true,
                RemovalCategory.AUTHOR_OWNERSHIP to true,
                RemovalCategory.SOFTWARE_ENCODER to true,
                RemovalCategory.COMMENTS_TEXT to true,
                RemovalCategory.EMBEDDED_BLOCKS to true
            )
        }
        var removeC2pa by remember { mutableStateOf(false) }
        var confirmSignedPdf by remember { mutableStateOf(false) }

        ModalBottomSheet(
            onDismissRequest = { showRemoveSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Remove Metadata Options",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Original file stays untouched. MetaVault saves a new verified copy.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Remove All Supported Metadata", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text("Strips all safely removable embedded tags & blocks.", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = removeAll,
                        onCheckedChange = { removeAll = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = AuroraEmerald, checkedThumbColor = Color(0xFF02261A))
                    )
                }

                if (!removeAll) {
                    HorizontalDivider()
                    RemovalCategory.entries
                        .filter { it != RemovalCategory.PROVENANCE_C2PA }
                        .forEach { cat ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedCats[cat] = !(selectedCats[cat] ?: false) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = selectedCats[cat] ?: false,
                                    onCheckedChange = { selectedCats[cat] = it },
                                    colors = CheckboxDefaults.colors(checkedColor = AuroraEmerald)
                                )
                                Column {
                                    Text(cat.displayName, style = MaterialTheme.typography.titleSmall)
                                    Text(cat.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                }

                if (snapshot.hasC2paProvenance) {
                    GlassCard(accentBorder = StatusWarning, modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("C2PA Content Credentials Warning", style = MaterialTheme.typography.titleSmall, color = StatusWarning, fontWeight = FontWeight.Bold)
                            Text(
                                text = "Removing C2PA strips cryptographic authenticity proof. Leave unchecked to keep provenance intact.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = removeC2pa, onCheckedChange = { removeC2pa = it })
                                Text("Explicitly remove C2PA provenance data", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                if (snapshot.isDigitallySigned) {
                    GlassCard(accentBorder = StatusDanger, modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Digitally Signed PDF Warning", style = MaterialTheme.typography.titleSmall, color = StatusDanger, fontWeight = FontWeight.Bold)
                            Text("Modifying metadata in a signed PDF invalidates its digital signature.", style = MaterialTheme.typography.bodySmall)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = confirmSignedPdf, onCheckedChange = { confirmSignedPdf = it })
                                Text("I understand the signature will be invalidated", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                val canProceed = !snapshot.isDigitallySigned || confirmSignedPdf
                AuroraPrimaryButton(
                    text = "Clean & Verify Copy",
                    icon = Icons.Rounded.AutoFixHigh,
                    enabled = canProceed,
                    onClick = {
                        showRemoveSheet = false
                        val chosenCats = selectedCats.filterValues { it }.keys
                        onStartRemoveMetadata(
                            RemovalOptions(
                                removeAllSupported = removeAll,
                                categories = chosenCats,
                                removeC2paProvenance = removeC2pa,
                                confirmSignedPdfModification = confirmSignedPdf
                            )
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("confirm_remove_metadata_btn")
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // Edit Metadata Bottom Sheet (only shown for formats supporting real editing!)
    if (showEditSheet && snapshot != null && file != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val editableDefs = remember(snapshot) { buildEditableDefinitions(snapshot) }
        val draftValues = remember(snapshot) {
            mutableStateMapOf<String, String>().apply {
                editableDefs.forEach { (key, _, currentVal) -> put(key, currentVal) }
            }
        }
        var confirmSignedEdit by remember { mutableStateOf(false) }

        ModalBottomSheet(
            onDismissRequest = { showEditSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Edit ${snapshot.formatLabel} Metadata",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Leave a field blank to clear it. Changes are saved to a new copy and verified.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                editableDefs.forEach { (key, label, _) ->
                    OutlinedTextField(
                        value = draftValues[key] ?: "",
                        onValueChange = { draftValues[key] = it },
                        label = { Text(label) },
                        singleLine = key != "exif.user_comment" && key != "audio.lyrics",
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_field_$key")
                    )
                }

                if (snapshot.isDigitallySigned) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = confirmSignedEdit, onCheckedChange = { confirmSignedEdit = it })
                        Text("I understand editing invalidates the PDF digital signature", style = MaterialTheme.typography.bodySmall)
                    }
                }

                AuroraPrimaryButton(
                    text = "Save Edited Copy & Verify",
                    icon = Icons.Rounded.Edit,
                    enabled = !snapshot.isDigitallySigned || confirmSignedEdit,
                    onClick = {
                        showEditSheet = false
                        onStartEditMetadata(
                            MetadataEditRequest(
                                updates = draftValues.toMap(),
                                confirmSignedPdfModification = confirmSignedEdit
                            )
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("confirm_edit_metadata_btn")
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("inspector_back_btn")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = palette.textPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file?.name ?: "Metadata Inspector",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = snapshot?.let {
                        "${it.formatLabel} • ${it.embeddedFields.size} embedded field(s) • ${it.sensitiveCount} sensitive"
                    } ?: "Reading actual embedded metadata…",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
        }

        if (state.isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = AuroraEmerald)
                    Text("Inspecting file headers & metadata blocks…", color = palette.textSecondary)
                }
            }
            return
        }

        if (state.errorMessage != null || snapshot == null) {
            Box(modifier = Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                GlassCard(accentBorder = StatusDanger, modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = StatusDanger, modifier = Modifier.size(36.dp))
                        Text("Could Not Inspect File", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, fontWeight = FontWeight.Bold)
                        Text(state.errorMessage ?: "Unknown read error.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        GlassActionButton("Go Back", onClick = onBack, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            return
        }

        val visibleFields = remember(snapshot, state.showExtendedData) {
            if (state.showExtendedData) snapshot.fields
            else snapshot.fields.filter { !it.isExtended }
        }
        val hiddenExtendedCount = snapshot.fields.count { it.isExtended }
        val grouped = remember(visibleFields) {
            visibleFields.groupBy { it.group }.toList().sortedBy { it.first.sortIndex }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Privacy Risk Summary Banner
            item {
                val riskColor = when {
                    snapshot.hasLocationData -> StatusDanger
                    snapshot.sensitiveCount > 0 -> StatusWarning
                    else -> StatusVerified
                }
                GlassCard(elevated = true, accentBorder = riskColor, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(
                            imageVector = if (snapshot.hasLocationData) Icons.Rounded.WarningAmber else Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = riskColor,
                            modifier = Modifier.size(28.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    snapshot.isEncrypted -> "Encrypted / Password-Protected"
                                    snapshot.hasLocationData -> "Location / GPS Metadata Found"
                                    snapshot.embeddedFields.isNotEmpty() -> "${snapshot.embeddedFields.size} Embedded Metadata Field(s)"
                                    else -> "No Removable Embedded Metadata Found"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.textPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = snapshot.unsupportedReason
                                    ?: if (file?.capability?.losslessClean == true) {
                                        "Supports lossless metadata cleaning without recompressing file quality."
                                    } else {
                                        "Inspecting extracted fields below."
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            }

            // Format warnings (C2PA, Digital Signature, Encryption, Office remaining elements, PDF scope)
            items(snapshot.warnings) { warning ->
                val wColor = if (warning.isBlocking) StatusDanger else if (warning.requiresExplicitConsent) StatusWarning else AuroraCyan
                GlassCard(accentBorder = wColor, contentPadding = PaddingValues(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            imageVector = if (warning.isBlocking) Icons.Rounded.Lock else Icons.Rounded.Info,
                            contentDescription = null,
                            tint = wColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(warning.title, style = MaterialTheme.typography.titleSmall, color = wColor, fontWeight = FontWeight.Bold)
                            Text(warning.message, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        }
                    }
                }
            }

            // Grouped Metadata Cards
            grouped.forEach { (group, groupFields) ->
                item(key = "group_${group.name}") {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = group.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                color = AuroraCyan,
                                fontWeight = FontWeight.ExtraBold
                            )
                            groupFields.forEachIndexed { idx, field ->
                                if (idx > 0) HorizontalDivider(color = palette.glassBorderBottom)
                                MetadataFieldRow(
                                    field = field,
                                    onCopy = {
                                        clipboard.setText(AnnotatedString(field.value))
                                        onCopyMessage("Copied ${field.label}")
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // More Data Expand/Collapse Button
            if (hiddenExtendedCount > 0) {
                item {
                    GlassActionButton(
                        text = if (state.showExtendedData) "Hide Extended Data" else "More Data ($hiddenExtendedCount additional field(s))",
                        icon = if (state.showExtendedData) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        onClick = onToggleExtendedData,
                        tint = AuroraCyan,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("inspector_more_data_btn")
                    )
                }
            }
        }

        // Bottom Action Bar strictly for Metadata Operations (NEVER mixes Compression here!)
        if (file != null && !snapshot.isEncrypted && snapshot.unsupportedReason == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.navDockFill)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (file.capability.canEdit) {
                    GlassActionButton(
                        text = "Edit Metadata",
                        icon = Icons.Rounded.Edit,
                        onClick = { showEditSheet = true },
                        tint = AuroraCyan,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("inspector_edit_btn")
                    )
                }
                if (file.capability.canClean) {
                    AuroraPrimaryButton(
                        text = "Remove Metadata",
                        icon = Icons.Rounded.AutoFixHigh,
                        onClick = { showRemoveSheet = true },
                        modifier = Modifier
                            .weight(1.2f)
                            .testTag("inspector_remove_btn")
                    )
                }
            }
        }
    }
}

@Composable
private fun MetadataFieldRow(
    field: MetadataField,
    onCopy: () -> Unit
) {
    val palette = LocalGlassPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = field.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                GlassPillBadge(
                    text = field.source.badgeLabel,
                    accentColor = if (field.source == MetadataSource.EMBEDDED) AuroraEmerald else palette.textMuted
                )
                if (field.isSensitive) {
                    GlassPillBadge(text = "Sensitive", accentColor = StatusWarning)
                }
            }
            IconButton(
                onClick = onCopy,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy ${field.label}",
                    tint = palette.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // Full untruncated value selectable/copyable
        Text(
            text = field.value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = palette.textSecondary
        )

        if (!field.removable && !field.nonRemovableReason.isNullOrBlank()) {
            Text(
                text = "Protected: ${field.nonRemovableReason}",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textMuted
            )
        }
    }
}

private fun buildEditableDefinitions(snapshot: MetadataSnapshot): List<Triple<String, String, String>> {
    val map = snapshot.fields.associateBy { it.key }
    fun v(key: String) = map[key]?.value ?: ""

    return when (snapshot.formatLabel.uppercase()) {
        "JPEG" -> listOf(
            Triple("exif.description", "Description / Title", v("exif.description")),
            Triple("exif.artist", "Author / Artist", v("exif.artist")),
            Triple("exif.copyright", "Copyright", v("exif.copyright")),
            Triple("exif.user_comment", "User Comment", v("exif.user_comment")),
            Triple("jpeg.comment", "JPEG Comment (COM)", v("jpeg.comment")),
            Triple("exif.software", "Software", v("exif.software")),
            Triple("exif.datetime_original", "Date Taken (YYYY:MM:DD HH:MM:SS)", v("exif.datetime_original"))
        )
        "PNG" -> listOf(
            Triple("png.text.title", "Title", v("png.text.title")),
            Triple("png.text.author", "Author", v("png.text.author")),
            Triple("png.text.description", "Description", v("png.text.description")),
            Triple("png.text.comment", "Comment", v("png.text.comment")),
            Triple("png.text.copyright", "Copyright", v("png.text.copyright")),
            Triple("png.text.software", "Software", v("png.text.software"))
        )
        "WEBP" -> listOf(
            Triple("xmp.title", "Title (XMP)", v("xmp.title")),
            Triple("xmp.creator", "Author / Creator (XMP)", v("xmp.creator")),
            Triple("xmp.description", "Description (XMP)", v("xmp.description")),
            Triple("xmp.keywords", "Keywords (XMP)", v("xmp.keywords")),
            Triple("xmp.rights", "Copyright (XMP)", v("xmp.rights")),
            Triple("xmp.creator_tool", "Creator Tool (XMP)", v("xmp.creator_tool"))
        )
        "MP4", "MOV" -> listOf(
            Triple("video.tag.title", "Title", v("video.tag.title")),
            Triple("video.tag.artist", "Author / Artist", v("video.tag.artist")),
            Triple("video.tag.description", "Description", v("video.tag.description")),
            Triple("video.tag.comment", "Comment", v("video.tag.comment")),
            Triple("video.tag.copyright", "Copyright", v("video.tag.copyright")),
            Triple("video.tag.year", "Year / Date", v("video.tag.year"))
        )
        "MP3", "FLAC", "M4A", "OGG" -> listOf(
            Triple("audio.title", "Title", v("audio.title")),
            Triple("audio.artist", "Artist", v("audio.artist")),
            Triple("audio.album", "Album", v("audio.album")),
            Triple("audio.genre", "Genre", v("audio.genre")),
            Triple("audio.year", "Year", v("audio.year")),
            Triple("audio.comment", "Comment", v("audio.comment")),
            Triple("audio.copyright", "Copyright", v("audio.copyright"))
        )
        "PDF" -> listOf(
            Triple("pdf.title", "Title", v("pdf.title")),
            Triple("pdf.author", "Author", v("pdf.author")),
            Triple("pdf.subject", "Subject", v("pdf.subject")),
            Triple("pdf.keywords", "Keywords", v("pdf.keywords")),
            Triple("pdf.creator", "Creator Application", v("pdf.creator")),
            Triple("pdf.producer", "PDF Producer", v("pdf.producer"))
        )
        "DOCX", "XLSX", "PPTX" -> listOf(
            Triple("office.title", "Title", v("office.title")),
            Triple("office.author", "Author", v("office.author")),
            Triple("office.last_modified_by", "Last Modified By", v("office.last_modified_by")),
            Triple("office.subject", "Subject", v("office.subject")),
            Triple("office.keywords", "Keywords", v("office.keywords")),
            Triple("office.description", "Description", v("office.description")),
            Triple("office.company", "Company", v("office.company")),
            Triple("office.manager", "Manager", v("office.manager"))
        )
        else -> emptyList()
    }
}
