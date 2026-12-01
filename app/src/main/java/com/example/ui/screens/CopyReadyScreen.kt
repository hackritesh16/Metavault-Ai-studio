package com.example.ui.screens

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.files.FileBrowserRepository
import com.example.domain.model.FileCategory
import com.example.domain.model.OperationResult
import com.example.domain.model.OperationType
import com.example.ui.components.AuroraPrimaryButton
import com.example.ui.components.GlassActionButton
import com.example.ui.components.GlassCard
import com.example.ui.theme.AuroraEmerald
import com.example.ui.theme.LocalGlassPalette
import com.example.ui.theme.StatusVerified
import com.example.ui.theme.StatusWarning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

/**
 * "Copy ready" screen shown after Remove Metadata / Edit Metadata finished and the copy was verified.
 * The user names the file and chooses how to save it: into a folder they pick, into Pictures/MetaVault
 * (Downloads/MetaVault for non-images), or over the original (only after a backup is stored in the app).
 */
@Composable
fun CopyReadyScreen(
    result: OperationResult?,
    onBack: () -> Unit,
    onSaveToFolder: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onOpenComparison: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalGlassPalette.current

    if (result == null || !result.succeeded) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "No copy is ready",
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary,
                fontWeight = FontWeight.Bold
            )
            GlassActionButton(text = "Go Back", onClick = onBack, modifier = Modifier.fillMaxWidth())
        }
        return
    }

    CopyReadyContent(
        result = result,
        onBack = onBack,
        onSaveToFolder = onSaveToFolder,
        onShowMessage = onShowMessage,
        onOpenComparison = onOpenComparison,
        onDone = onDone,
        modifier = modifier
    )
}

@Composable
private fun CopyReadyContent(
    result: OperationResult,
    onBack: () -> Unit,
    onSaveToFolder: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onOpenComparison: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier
) {
    val palette = LocalGlassPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val ext = result.outputFileName.substringAfterLast('.', "")
    val isImage = result.category == FileCategory.IMAGE
    val isEdit = result.operationType == OperationType.EDIT_METADATA
    val suffix = if (isEdit) "_edited" else "_clean"

    var baseName by remember(result.id) {
        mutableStateOf(result.originalFileName.substringBeforeLast('.', result.originalFileName))
    }
    var busy by remember { mutableStateOf(false) }
    var confirmOverwrite by remember { mutableStateOf(false) }

    val cleanBase = sanitizeFileBase(baseName)
    val saveName = if (ext.isBlank()) cleanBase else "$cleanBase.$ext"
    val mime = FileBrowserRepository.guessMimeFromName(saveName) ?: "application/octet-stream"

    val report = result.verificationReport
    val summary = buildString {
        if (isEdit) {
            val changed = (report?.modifiedFields?.size ?: 0) + (report?.removedFields?.size ?: 0)
            append("Edited copy prepared and verified. Original is untouched. Updated $changed field(s). ")
        } else {
            val removed = report?.removedFields?.size ?: 0
            val remaining = report?.remainingEmbeddedFields?.size ?: 0
            append("Cleaned copy prepared and verified. Original is untouched. ")
            append("Removed $removed field(s); $remaining embedded field(s) still present. ")
        }
        report?.summaryMessage?.takeIf { it.isNotBlank() }?.let { append(it).append(' ') }
        result.notes.forEach { append(it).append(' ') }
    }.trim()

    if (confirmOverwrite) {
        AlertDialog(
            onDismissRequest = { confirmOverwrite = false },
            title = { Text("Overwrite original?") },
            text = {
                Text(
                    "The original file will be replaced by the processed copy. MetaVault first stores a backup " +
                        "of the original inside the app. If Android does not allow writing to this file, " +
                        "nothing is changed."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmOverwrite = false
                        busy = true
                        scope.launch {
                            val message = overwriteOriginal(context, result)
                            busy = false
                            onShowMessage(message)
                        }
                    }
                ) { Text("Overwrite", color = StatusWarning) }
            },
            dismissButton = { TextButton(onClick = { confirmOverwrite = false }) { Text("Cancel") } }
        )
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
            IconButton(onClick = onBack, modifier = Modifier.testTag("copy_ready_back_btn")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = palette.textPrimary)
            }
            Text(
                text = "Save your copy",
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary,
                fontWeight = FontWeight.Bold
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            GlassCard(elevated = true, accentBorder = AuroraEmerald, modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = null,
                            tint = AuroraEmerald,
                            modifier = Modifier.size(30.dp)
                        )
                        Column {
                            Text(
                                text = "Copy ready",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Name it, then choose how to save.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }

                    OutlinedTextField(
                        value = baseName,
                        onValueChange = { baseName = it },
                        label = { Text("File name") },
                        suffix = if (ext.isBlank()) null else ({ Text(".$ext") }),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("copy_ready_name_field")
                    )
                    Text(
                        text = "Save as $saveName",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    TextButton(
                        onClick = { if (!baseName.endsWith(suffix)) baseName += suffix },
                        modifier = Modifier.testTag("copy_ready_add_suffix_btn")
                    ) { Text("Add $suffix") }

                    AuroraPrimaryButton(
                        text = if (isImage) "Save as new image in folder" else "Save as new file in folder",
                        icon = Icons.Rounded.Folder,
                        enabled = !busy,
                        onClick = { onSaveToFolder(saveName) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("copy_ready_save_folder_btn")
                    )
                    GlassActionButton(
                        text = if (isImage) "Save to Pictures/MetaVault" else "Save to Downloads/MetaVault",
                        icon = if (isImage) Icons.Rounded.PhotoLibrary else Icons.Rounded.Download,
                        enabled = !busy,
                        onClick = {
                            busy = true
                            scope.launch {
                                val message = saveToPublicFolder(context, result, saveName, mime, isImage)
                                busy = false
                                onShowMessage(message)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("copy_ready_save_public_btn")
                    )
                    GlassActionButton(
                        text = "Overwrite original",
                        icon = Icons.Rounded.Warning,
                        tint = StatusWarning,
                        enabled = !busy,
                        onClick = { confirmOverwrite = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("copy_ready_overwrite_btn")
                    )
                    Text(
                        text = "Choose a folder to save a copy. Overwrite replaces the original after a backup " +
                            "is stored inside MetaVault.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            }

            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = StatusVerified
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(
                    onClick = onOpenComparison,
                    modifier = Modifier.testTag("copy_ready_details_btn")
                ) { Text("View before / after details") }
                TextButton(
                    onClick = onDone,
                    modifier = Modifier.testTag("copy_ready_done_btn")
                ) { Text("Done") }
            }
        }
    }
}

// ==================== Save helpers ====================

private fun sanitizeFileBase(name: String): String =
    name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().trim('.').ifBlank { "metavault-file" }

private fun openResultStream(context: Context, result: OperationResult): InputStream? {
    val path = result.outputFilePath
    if (!path.isNullOrBlank() && File(path).exists()) return FileInputStream(File(path))
    if (result.outputUriString.isNotBlank()) {
        return runCatching { context.contentResolver.openInputStream(Uri.parse(result.outputUriString)) }.getOrNull()
    }
    return null
}

/** Saves the verified copy to Pictures/MetaVault (images) or Downloads/MetaVault (other files). Needs Android 10+. */
private suspend fun saveToPublicFolder(
    context: Context,
    result: OperationResult,
    displayName: String,
    mime: String,
    isImage: Boolean
): String {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        return "Saving to a public folder needs Android 10 or newer. Use \"Save in folder\" instead."
    }
    return withContext(Dispatchers.IO) { insertIntoMediaStore(context, result, displayName, mime, isImage) }
}

@RequiresApi(Build.VERSION_CODES.Q)
private fun insertIntoMediaStore(
    context: Context,
    result: OperationResult,
    displayName: String,
    mime: String,
    isImage: Boolean
): String = runCatching {
    val resolver = context.contentResolver
    val collection = if (isImage) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI
    val relativePath = (if (isImage) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS) + "/MetaVault"
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(collection, values) ?: error("Could not create the new file")
    try {
        val input = openResultStream(context, result) ?: error("The prepared copy is no longer available")
        input.use { source ->
            val output = resolver.openOutputStream(uri) ?: error("Could not open the new file for writing")
            output.use { sink -> source.copyTo(sink, 32 * 1024) }
        }
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
    "Saved to $relativePath. Original file is untouched."
}.getOrElse { "Save failed: ${it.message}" }

/**
 * Replaces the original with the verified copy. A backup of the original is written to the app's private
 * storage first. Android only allows this when the original was opened with write access; otherwise nothing changes.
 */
private suspend fun overwriteOriginal(context: Context, result: OperationResult): String =
    withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val originalUri = runCatching { Uri.parse(result.originalUriString) }.getOrNull()
            ?: return@withContext "The original location is unknown. Use \"Save in folder\" instead."
        val newBytes = runCatching { openResultStream(context, result)?.use { it.readBytes() } }.getOrNull()
            ?: return@withContext "The prepared copy is no longer available. Nothing was changed."

        val backup = runCatching {
            val dir = File(context.filesDir, "backups").apply { mkdirs() }
            val file = File(dir, "${System.currentTimeMillis()}__${sanitizeFileBase(result.originalFileName)}.bak")
            val input = resolver.openInputStream(originalUri) ?: error("Could not read the original")
            input.use { source -> file.outputStream().use { sink -> source.copyTo(sink) } }
            file
        }.getOrElse { return@withContext "Could not back up the original, so nothing was overwritten: ${it.message}" }

        val written = runCatching {
            val output = resolver.openOutputStream(originalUri, "wt") ?: error("Could not open the original for writing")
            output.use { it.write(newBytes); it.flush() }
        }
        if (written.isSuccess) {
            return@withContext "Original replaced. A backup of the original is kept inside MetaVault."
        }

        val reason = written.exceptionOrNull()
        if (reason is SecurityException || reason is java.io.FileNotFoundException) {
            backup.delete()
            return@withContext "Android does not allow overwriting this file (it was opened without write access). " +
                "Your original is unchanged. Use \"Save in folder\" instead."
        }
        runCatching {
            val output = resolver.openOutputStream(originalUri, "wt")
            output?.use { sink -> backup.inputStream().use { it.copyTo(sink) } }
        }
        "Overwrite failed: ${reason?.message}. MetaVault tried to restore the original from its backup."
    }
