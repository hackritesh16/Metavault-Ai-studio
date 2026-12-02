package com.example.ui.screens

import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.BuildConfig
import com.example.R
import com.example.data.files.PermissionSummary
import com.example.domain.model.AppFontStyle
import com.example.domain.model.FormatCapabilities
import com.example.domain.model.StorageOverview
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserSettings
import com.example.domain.model.WallpaperPreset
import com.example.engine.metadata.formatFileSize
import com.example.ui.components.GlassActionButton
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassPillBadge
import com.example.ui.components.MetaVaultShieldLogo
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraEmerald
import com.example.ui.theme.LocalGlassPalette
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusVerified
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.bodyFontFamilyFor
import com.example.ui.theme.displayFontFamilyFor
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    settings: UserSettings,
    permissionSummary: PermissionSummary,
    storageOverview: StorageOverview,
    onThemeModeChanged: (ThemeMode) -> Unit,
    onFontStyleChanged: (AppFontStyle) -> Unit,
    onAuroraIntensityChanged: (Float) -> Unit,
    onWallpaperPresetChanged: (WallpaperPreset) -> Unit,
    onPickCustomWallpaper: () -> Unit,
    onWallpaperDimmingChanged: (Float) -> Unit,
    onWallpaperBlurChanged: (Float) -> Unit,
    onAnimationsChanged: (Boolean) -> Unit,
    onDefaultImageQualityChanged: (Int) -> Unit,
    onSaveAsCopyChanged: (Boolean) -> Unit,
    onStripTimestampsChanged: (Boolean) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onConnectFolder: () -> Unit,
    onDisconnectFolder: (String) -> Unit,
    onClearHistory: () -> Unit,
    onClearTempFiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalGlassPalette.current
    var showLicensesDialog by remember { mutableStateOf(false) }
    var showFormatsDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    if (showLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            title = { Text("Open-Source Licenses") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LicenseBlock("Outfit Font", "SIL Open Font License 1.1 (Rodrigo Fuenzalida)")
                    LicenseBlock("Space Grotesk Font", "SIL Open Font License 1.1 (Florian Karsten)")
                    LicenseBlock("Inter Font", "SIL Open Font License 1.1 (Rasmus Andersson)")
                    LicenseBlock("Plus Jakarta Sans Font", "SIL Open Font License 1.1 (Tokotype)")
                    LicenseBlock("Manrope Font", "SIL Open Font License 1.1 (Mikhail Sharanda)")
                    LicenseBlock("Roboto Font", "Apache License 2.0 (Google LLC)")
                    LicenseBlock("Nunito Font", "SIL Open Font License 1.1 (Vernon Adams & Contributors)")
                    LicenseBlock("JetBrains Mono Font", "SIL Open Font License 1.1 (JetBrains s.r.o.)")
                    LicenseBlock("Apache PDFBox-Android", "Apache License 2.0 (Tom Roush / Apache Software Foundation)")
                    LicenseBlock("AndroidX Jetpack, Compose, Room, ExifInterface, DataStore", "Apache License 2.0 (Google LLC)")
                    LicenseBlock("Coil Image Loader", "Apache License 2.0 (Coil Contributors)")
                    LicenseBlock("Kotlin & Kotlinx Coroutines / Serialization", "Apache License 2.0 (JetBrains s.r.o.)")
                }
            },
            confirmButton = { TextButton(onClick = { showLicensesDialog = false }) { Text("Close") } }
        )
    }

    if (showFormatsDialog) {
        AlertDialog(
            onDismissRequest = { showFormatsDialog = false },
            title = { Text("Supported File Formats") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FormatCapabilities.supportedMatrix.forEach { cap ->
                        Column {
                            Text(
                                text = "${cap.formatLabel} (.${cap.extension})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = cap.notes,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showFormatsDialog = false }) { Text("Close") } }
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MetaVaultShieldLogo(size = 34.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("About MetaVault")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "MetaVault — Metadata Cleaner & Privacy Vault",
                        fontWeight = FontWeight.Bold
                    )
                    Text("Version ${BuildConfig.VERSION_NAME} (Offline Edition)")
                    Text("All metadata inspection, editing, removal, compression, and verification runs 100% locally on your Android device. MetaVault has zero internet permissions, zero analytics, zero ads, and never uploads your files.")
                    Text(
                        text = "Privacy Note: Removing embedded metadata greatly reduces accidental data leaks (like GPS coordinates or camera serials), but cannot guarantee complete anonymity—visual image content, filenames, or visible watermarks remain untouched.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showAboutDialog = false }) { Text("Close") } }
        )
    }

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
                    text = "PREFERENCES",
                    style = MaterialTheme.typography.labelSmall,
                    color = AuroraCyan
                )
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineLarge,
                    color = palette.textPrimary
                )
                Text(
                    text = "Customize typography pairings, Liquid Glass wallpaper, processing, and privacy.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }
        }

        // ==================== APPEARANCE ====================
        item {
            SettingsSectionCard(title = "Appearance & Wallpaper", icon = Icons.Rounded.Palette, accent = AuroraCyan) {
                // Theme Mode
                Text("App Theme", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { onThemeModeChanged(mode) },
                            label = { Text(mode.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AuroraEmerald.copy(alpha = 0.22f),
                                selectedLabelColor = AuroraEmerald
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_theme_${mode.name.lowercase()}")
                        )
                    }
                }

                // Curated Display + Body Typography Pairing Picker
                HorizontalDivider(color = palette.glassBorderBottom)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Typography Pairing", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                    Text(
                        text = "Display headings paired with high-legibility body typography.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppFontStyle.entries.forEach { fontOption ->
                        val isSelected = settings.fontStyle == fontOption
                        val displayFamily = displayFontFamilyFor(fontOption)
                        val bodyFamily = bodyFontFamilyFor(fontOption)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    if (isSelected) AuroraEmerald.copy(alpha = 0.16f)
                                    else palette.glassFillBottom
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) AuroraEmerald.copy(alpha = 0.70f) else palette.glassBorderBottom,
                                    shape = RoundedCornerShape(18.dp)
                                )
                                .clickable { onFontStyleChanged(fontOption) }
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                                .testTag("settings_font_${fontOption.name.lowercase()}"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = fontOption.label,
                                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = displayFamily),
                                        color = if (isSelected) AuroraEmerald else palette.textPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    GlassPillBadge(
                                        text = fontOption.pairingTag,
                                        accentColor = if (isSelected) AuroraEmerald else AuroraCyan
                                    )
                                }
                                Text(
                                    text = fontOption.subtitle,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = bodyFamily),
                                    color = palette.textSecondary
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Aa",
                                style = MaterialTheme.typography.titleLarge.copy(fontFamily = displayFamily),
                                color = if (isSelected) AuroraEmerald else palette.textMuted,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }

                // Aurora Intensity
                SliderSettingRow(
                    label = "Aurora Glow Intensity",
                    valueLabel = "${(settings.auroraIntensity * 100).roundToInt()}%",
                    value = settings.auroraIntensity,
                    range = 0f..1f,
                    onValueChange = onAuroraIntensityChanged
                )

                HorizontalDivider(color = palette.glassBorderBottom)

                // Wallpaper selector + natural brightness live preview
                Text("Background Wallpaper", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                Text(
                    text = "Wallpapers retain natural brightness. Adjust dimming and blur manually below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )

                // Live Preview Box
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(112.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.canvasBase)
                        .border(1.dp, palette.glassBorderTop, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    val blurMod = if (settings.wallpaperBlurDp > 0.5f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Modifier.blur(settings.wallpaperBlurDp.dp)
                    } else Modifier

                    when (settings.wallpaperPreset) {
                        WallpaperPreset.AURORA_NIGHT -> Image(
                            painter = painterResource(R.drawable.img_wallpaper_aurora_night),
                            contentDescription = "Aurora Night preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().then(blurMod)
                        )
                        WallpaperPreset.EMERALD_PRISM -> Image(
                            painter = painterResource(R.drawable.img_wallpaper_emerald_prism),
                            contentDescription = "Emerald Prism preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().then(blurMod)
                        )
                        WallpaperPreset.CUSTOM -> {
                            if (!settings.customWallpaperUri.isNullOrBlank()) {
                                AsyncImage(
                                    model = ImageRequest.Builder(LocalContext.current)
                                        .data(Uri.parse(settings.customWallpaperUri))
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = "Custom wallpaper preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().then(blurMod)
                                )
                            }
                        }
                        WallpaperPreset.NONE -> Unit
                    }

                    if (settings.wallpaperPreset != WallpaperPreset.NONE && settings.wallpaperDimming > 0.005f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(palette.scrimOnWallpaper.copy(alpha = settings.wallpaperDimming))
                        )
                    }

                    GlassPillBadge(
                        text = "${settings.wallpaperPreset.label} • Dim ${(settings.wallpaperDimming * 100).roundToInt()}%",
                        accentColor = Color.White
                    )
                }

                // Preset buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        WallpaperPreset.AURORA_NIGHT to "Aurora",
                        WallpaperPreset.EMERALD_PRISM to "Prism",
                        WallpaperPreset.NONE to "None"
                    ).forEach { (preset, shortLabel) ->
                        FilterChip(
                            selected = settings.wallpaperPreset == preset,
                            onClick = { onWallpaperPresetChanged(preset) },
                            label = { Text(shortLabel) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AuroraCyan.copy(alpha = 0.22f),
                                selectedLabelColor = AuroraCyan
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                GlassActionButton(
                    text = "Choose Custom Wallpaper Photo",
                    icon = Icons.Rounded.Image,
                    onClick = onPickCustomWallpaper,
                    tint = AuroraEmerald,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_pick_wallpaper_btn")
                )

                SliderSettingRow(
                    label = "Wallpaper Dimming",
                    valueLabel = "${(settings.wallpaperDimming * 100).roundToInt()}%",
                    value = settings.wallpaperDimming,
                    range = 0f..0.85f,
                    onValueChange = onWallpaperDimmingChanged
                )

                SliderSettingRow(
                    label = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "Wallpaper Blur" else "Wallpaper Blur (Android 12+)",
                    valueLabel = "${settings.wallpaperBlurDp.roundToInt()} dp",
                    value = settings.wallpaperBlurDp,
                    range = 0f..24f,
                    onValueChange = onWallpaperBlurChanged
                )

                SwitchSettingRow(
                    title = "Smooth Glass Animations",
                    subtitle = "Disable for reduced motion and lower battery use.",
                    checked = settings.animationsEnabled,
                    onCheckedChange = onAnimationsChanged,
                    testTag = "settings_animations_switch"
                )
            }
        }

        // ==================== PROCESSING ====================
        item {
            SettingsSectionCard(title = "Processing Defaults", icon = Icons.Rounded.Tune, accent = AuroraEmerald) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Default Export Folder", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                        Text(settings.defaultOutputFolderName, style = MaterialTheme.typography.bodySmall, color = AuroraEmerald)
                    }
                    GlassPillBadge(text = "Auto-Copy", accentColor = AuroraCyan)
                }

                SliderSettingRow(
                    label = "Default Image Compression Quality",
                    valueLabel = "${settings.defaultImageQuality}%",
                    value = settings.defaultImageQuality.toFloat(),
                    range = 20f..100f,
                    onValueChange = { onDefaultImageQualityChanged(it.roundToInt()) }
                )

                SwitchSettingRow(
                    title = "Always Save as New Copy",
                    subtitle = "Protects original files from accidental modification or overwrite.",
                    checked = settings.saveAsCopyByDefault,
                    onCheckedChange = onSaveAsCopyChanged
                )

                SwitchSettingRow(
                    title = "Include Timestamps in Quick Clean",
                    subtitle = "Remove embedded date/time tags where safe by default.",
                    checked = settings.stripTimestampsByDefault,
                    onCheckedChange = onStripTimestampsChanged
                )
            }
        }

        // ==================== STORAGE & PRIVACY ====================
        item {
            SettingsSectionCard(title = "Storage & Privacy", icon = Icons.Rounded.Security, accent = StatusVerified) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("File Access Model", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                        Text(
                            text = "Zero-permission Photo Picker & Storage Access Framework (${settings.connectedFolderUris.size} folder(s) connected).",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = StatusVerified)
                }

                if (permissionSummary.notificationPermissionRequired) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Progress Notifications", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                            Text(
                                text = if (permissionSummary.notificationPermissionGranted) "Allowed for background compression alerts" else "Optional — tap to allow",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                        if (!permissionSummary.notificationPermissionGranted) {
                            TextButton(onClick = onRequestNotificationPermission) {
                                Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = AuroraCyan, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Enable", color = AuroraCyan)
                            }
                        } else {
                            GlassPillBadge("Granted", StatusVerified)
                        }
                    }
                }

                // Connected SAF folders list
                if (settings.connectedFolderUris.isNotEmpty()) {
                    HorizontalDivider(color = palette.glassBorderBottom)
                    Text("Connected Folders", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                    settings.connectedFolderUris.forEach { uriStr ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = Uri.decode(uriStr.substringAfterLast("tree/")).ifBlank { uriStr },
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { onDisconnectFolder(uriStr) }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Disconnect folder", tint = StatusWarning)
                            }
                        }
                    }
                }

                GlassActionButton(
                    text = "Connect Another Folder / SD Card",
                    icon = Icons.Rounded.FolderOpen,
                    onClick = onConnectFolder,
                    tint = AuroraCyan,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassActionButton(
                        text = "Clear Temp (${formatFileSize(storageOverview.tempCacheBytes)})",
                        icon = Icons.Rounded.CleaningServices,
                        onClick = onClearTempFiles,
                        tint = AuroraEmerald,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_clear_temp_btn")
                    )
                    GlassActionButton(
                        text = "Clear History",
                        icon = Icons.Rounded.DeleteSweep,
                        onClick = onClearHistory,
                        tint = StatusDanger,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_clear_history_btn")
                    )
                }

                Text(
                    text = "Privacy Guarantee: MetaVault contains no internet permission, no trackers, no ads, and no cloud APIs. Removing metadata improves privacy but cannot guarantee full anonymity.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textMuted
                )
            }
        }

        // ==================== APPLICATION ====================
        item {
            SettingsSectionCard(title = "Application", icon = Icons.Rounded.Info, accent = palette.accentTertiary) {
                SettingsLinkRow("Supported File Formats Matrix", "Inspect exact format capabilities", Icons.Rounded.AutoAwesome) {
                    showFormatsDialog = true
                }
                HorizontalDivider(color = palette.glassBorderBottom)
                SettingsLinkRow("Open-Source Licenses", "Fonts & libraries used locally", Icons.Rounded.Gavel) {
                    showLicensesDialog = true
                }
                HorizontalDivider(color = palette.glassBorderBottom)
                SettingsLinkRow("About MetaVault", "Version ${BuildConfig.VERSION_NAME} • Offline Privacy Vault", Icons.Rounded.Info) {
                    showAboutDialog = true
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: ImageVector,
    accent: Color,
    content: @Composable () -> Unit
) {
    val palette = LocalGlassPalette.current
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.Bold
                )
            }
            content()
        }
    }
}

@Composable
private fun SliderSettingRow(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    val palette = LocalGlassPalette.current
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
            Text(valueLabel, style = MaterialTheme.typography.labelLarge, color = AuroraEmerald)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = AuroraEmerald,
                activeTrackColor = AuroraEmerald,
                inactiveTrackColor = palette.glassBorderBottom
            )
        )
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String? = null
) {
    val palette = LocalGlassPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF02261A),
                checkedTrackColor = AuroraEmerald
            ),
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}

@Composable
private fun SettingsLinkRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val palette = LocalGlassPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = AuroraCyan, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
        }
    }
}

@Composable
private fun LicenseBlock(name: String, details: String) {
    Column {
        Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(details, style = MaterialTheme.typography.bodySmall)
    }
}
