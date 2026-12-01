package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AudioBitratePreset
import com.example.domain.model.CompressionConfig
import com.example.domain.model.CompressionPreset
import com.example.domain.model.FileCategory
import com.example.domain.model.ImageOutputFormat
import com.example.domain.model.ResolutionLimit
import com.example.domain.model.VaultFileItem
import com.example.domain.model.VideoResolutionPreset
import com.example.engine.metadata.formatFileSize
import com.example.ui.components.AuroraPrimaryButton
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassPillBadge
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraEmerald
import com.example.ui.theme.LocalGlassPalette
import com.example.ui.theme.StatusWarning
import kotlin.math.roundToInt

/**
 * Separate Compression & Conversion Settings workflow.
 * Never entered automatically from Metadata Removal.
 */
@Composable
fun CompressionSettingsScreen(
    file: VaultFileItem?,
    defaultImageQuality: Int,
    estimateBytes: (Long, CompressionConfig) -> Long?,
    onBack: () -> Unit,
    onStartCompression: (CompressionConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalGlassPalette.current
    if (file == null) {
        onBack()
        return
    }

    // Image state
    var imgPreset by remember { mutableStateOf(CompressionPreset.BALANCED) }
    var imgCustomQuality by remember { mutableIntStateOf(defaultImageQuality) }
    var imgFormat by remember { mutableStateOf(ImageOutputFormat.KEEP_ORIGINAL) }
    var imgResolution by remember { mutableStateOf(ResolutionLimit.ORIGINAL) }
    var useTargetSize by remember { mutableStateOf(false) }
    var targetSizeText by remember { mutableStateOf("500") }

    // Video state
    var videoRes by remember { mutableStateOf(VideoResolutionPreset.P720) }
    var videoBitrateKbps by remember { mutableFloatStateOf(2500f) }
    var preserveVideoAudio by remember { mutableStateOf(true) }

    // Audio state
    var audioBitrate by remember { mutableStateOf(AudioBitratePreset.KBPS_128) }

    // PDF state
    var pdfRecompressStreams by remember { mutableStateOf(true) }
    var pdfOptimizeImages by remember { mutableStateOf(false) }
    var pdfImageQuality by remember { mutableIntStateOf(75) }

    val activeConfig: CompressionConfig = when (file.category) {
        FileCategory.IMAGE -> CompressionConfig.Image(
            preset = imgPreset,
            customQuality = imgCustomQuality,
            outputFormat = imgFormat,
            resolutionLimit = imgResolution,
            targetSizeKb = if (useTargetSize) targetSizeText.toIntOrNull()?.coerceIn(20, 50_000) else null
        )
        FileCategory.VIDEO -> CompressionConfig.Video(
            resolutionPreset = videoRes,
            bitrateKbps = videoBitrateKbps.roundToInt(),
            preserveAudio = preserveVideoAudio
        )
        FileCategory.AUDIO -> CompressionConfig.Audio(bitratePreset = audioBitrate)
        else -> CompressionConfig.Pdf(
            recompressStreams = pdfRecompressStreams,
            optimizeEmbeddedImages = pdfOptimizeImages,
            embeddedImageQuality = pdfImageQuality
        )
    }

    val estimatedBytes = remember(file.sizeBytes, activeConfig) {
        estimateBytes(file.sizeBytes, activeConfig)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("compression_back_btn")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = palette.textPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Compression Settings",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "${file.name} • ${formatFileSize(file.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Honest Estimate Card
            item {
                GlassCard(elevated = true, accentBorder = AuroraCyan, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Original Size", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                            Text(formatFileSize(file.sizeBytes), style = MaterialTheme.typography.titleLarge, color = palette.textPrimary, fontWeight = FontWeight.Bold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Rough Estimate (not guaranteed)", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                            Text(
                                text = estimatedBytes?.let { "~${formatFileSize(it)}" } ?: "Calculated on run",
                                style = MaterialTheme.typography.titleLarge,
                                color = AuroraEmerald,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }

            when (file.category) {
                FileCategory.IMAGE -> {
                    item {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Quality Preset", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary, fontWeight = FontWeight.Bold)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CompressionPreset.entries.forEach { preset ->
                                        FilterChip(
                                            selected = imgPreset == preset,
                                            onClick = { imgPreset = preset },
                                            label = { Text(preset.label) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = AuroraEmerald.copy(alpha = 0.22f),
                                                selectedLabelColor = AuroraEmerald
                                            )
                                        )
                                    }
                                }
                                Text(imgPreset.description, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)

                                if (imgPreset == CompressionPreset.CUSTOM) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Custom Quality", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                                        Text("$imgCustomQuality%", style = MaterialTheme.typography.labelLarge, color = AuroraEmerald)
                                    }
                                    Slider(
                                        value = imgCustomQuality.toFloat(),
                                        onValueChange = { imgCustomQuality = it.roundToInt() },
                                        valueRange = 15f..100f,
                                        colors = SliderDefaults.colors(thumbColor = AuroraEmerald, activeTrackColor = AuroraEmerald)
                                    )
                                }
                            }
                        }
                    }

                    item {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Output Format Conversion", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary, fontWeight = FontWeight.Bold)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ImageOutputFormat.entries.forEach { fmt ->
                                        FilterChip(
                                            selected = imgFormat == fmt,
                                            onClick = { imgFormat = fmt },
                                            label = { Text(fmt.label) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = AuroraCyan.copy(alpha = 0.22f),
                                                selectedLabelColor = AuroraCyan
                                            )
                                        )
                                    }
                                }
                                Text("Resolution Limit", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary, fontWeight = FontWeight.Bold)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ResolutionLimit.entries.forEach { res ->
                                        FilterChip(
                                            selected = imgResolution == res,
                                            onClick = { imgResolution = res },
                                            label = { Text(res.label) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (imgFormat != ImageOutputFormat.PNG) {
                        item {
                            GlassCard(modifier = Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Target-Size Mode (Best Effort)", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary, fontWeight = FontWeight.Bold)
                                            Text("Searches quality automatically to approach your target KB.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                                        }
                                        Switch(
                                            checked = useTargetSize,
                                            onCheckedChange = { useTargetSize = it },
                                            colors = SwitchDefaults.colors(checkedTrackColor = AuroraEmerald, checkedThumbColor = Color(0xFF02261A))
                                        )
                                    }
                                    if (useTargetSize) {
                                        OutlinedTextField(
                                            value = targetSizeText,
                                            onValueChange = { targetSizeText = it.filter { c -> c.isDigit() }.take(5) },
                                            label = { Text("Target Size (KB)") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                FileCategory.VIDEO -> {
                    item {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Video Resolution & H.264 Bitrate", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary, fontWeight = FontWeight.Bold)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    VideoResolutionPreset.entries.forEach { preset ->
                                        FilterChip(
                                            selected = videoRes == preset,
                                            onClick = {
                                                videoRes = preset
                                                videoBitrateKbps = preset.defaultBitrateKbps.toFloat()
                                            },
                                            label = { Text(preset.label) }
                                        )
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Target Video Bitrate", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                                    Text("${videoBitrateKbps.roundToInt()} kbps", style = MaterialTheme.typography.labelLarge, color = AuroraCyan)
                                }
                                Slider(
                                    value = videoBitrateKbps,
                                    onValueChange = { videoBitrateKbps = it },
                                    valueRange = 800f..10000f,
                                    colors = SliderDefaults.colors(thumbColor = AuroraCyan, activeTrackColor = AuroraCyan)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Preserve Original Audio Track", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                                        Text("Disable to export a muted video without audio.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                                    }
                                    Switch(checked = preserveVideoAudio, onCheckedChange = { preserveVideoAudio = it })
                                }
                            }
                        }
                    }
                }

                FileCategory.AUDIO -> {
                    item {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Audio Encoding (AAC M4A)", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary, fontWeight = FontWeight.Bold)
                                Text("Encodes on-device using Android hardware/software AAC-LC codec.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                                AudioBitratePreset.entries.forEach { preset ->
                                    FilterChip(
                                        selected = audioBitrate == preset,
                                        onClick = { audioBitrate = preset },
                                        label = { Text(preset.label) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }

                else -> {
                    item {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Safe PDF Optimization", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary, fontWeight = FontWeight.Bold)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Lossless Stream Compression", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                                        Text("Applies Flate compression to uncompressed page/object streams.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                                    }
                                    Switch(checked = pdfRecompressStreams, onCheckedChange = { pdfRecompressStreams = it })
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Optimize Large Embedded Images", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                                        Text("Re-encodes large raster photos inside the PDF (slight quality tradeoff).", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                                    }
                                    Switch(checked = pdfOptimizeImages, onCheckedChange = { pdfOptimizeImages = it })
                                }
                                if (pdfOptimizeImages) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Embedded Image Quality", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                                        Text("$pdfImageQuality%", style = MaterialTheme.typography.labelLarge, color = AuroraEmerald)
                                    }
                                    Slider(
                                        value = pdfImageQuality.toFloat(),
                                        onValueChange = { pdfImageQuality = it.roundToInt() },
                                        valueRange = 40f..92f
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                GlassCard(accentBorder = StatusWarning, contentPadding = PaddingValues(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Info, contentDescription = null, tint = StatusWarning, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Re-encoding reduces file size by trading some visual/audio precision. Your original file is never overwritten.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.navDockFill)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            AuroraPrimaryButton(
                text = "Start Compression",
                icon = Icons.Rounded.Compress,
                onClick = { onStartCompression(activeConfig) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("start_compression_btn")
            )
        }
    }
}
