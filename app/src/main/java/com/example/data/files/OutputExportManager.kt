package com.example.data.files

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

data class ExportedFileInfo(
    val outputFileName: String,
    val contentUriString: String,
    val localFilePath: String,
    val displayLocation: String,
    val sizeBytes: Long
)

class OutputExportManager(
    private val context: Context,
    private val fileBrowserRepository: FileBrowserRepository
) {

    /**
     * Persists a verified temporary file safely as a NEW copy without ever overwriting the original.
     * Saves both a private verifiable vault copy (for instant Open/Share/Re-inspect) and publishes
     * to public Downloads/MetaVault on Android 10+ (zero permissions needed!).
     */
    suspend fun exportProcessedFile(
        tempVerifiedFile: File,
        originalFileName: String,
        outputSuffix: String,
        targetExtension: String,
        mimeType: String,
        folderPreference: String = "Downloads/MetaVault"
    ): ExportedFileInfo = withContext(Dispatchers.IO) {
        if (!tempVerifiedFile.exists() || tempVerifiedFile.length() == 0L) {
            throw IOException("Processed output file is missing or empty.")
        }

        val baseName = FileBrowserRepository.sanitizeDisplayName(
            originalFileName.substringBeforeLast('.')
        ).take(80)
        val ext = targetExtension.lowercase().trimStart('.')
        val timestamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
            .format(java.util.Date())
        val finalName = if (ext.isNotBlank()) {
            "${baseName}_${outputSuffix}_${timestamp}.$ext"
        } else {
            "${baseName}_${outputSuffix}_${timestamp}"
        }

        // 1. Always save a clean local vault copy in files/exports/ for FileProvider Open/Share & verification
        val localDest = File(fileBrowserRepository.vaultExportsDir, finalName)
        FileInputStream(tempVerifiedFile).use { input ->
            FileOutputStream(localDest).use { output ->
                input.copyTo(output, bufferSize = 32 * 1024)
            }
        }

        val providerUri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", localDest)
        }.getOrElse { Uri.fromFile(localDest) }

        // 2. Also export to public MediaStore Downloads/MetaVault on API 29+ (zero permissions required)
        var publicDisplayLocation = "App Vault / $finalName"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val subFolder = folderPreference
                .removePrefix("Downloads/")
                .replace(Regex("[^a-zA-Z0-9_\\-/]"), "")
                .ifBlank { "MetaVault" }
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, finalName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/$subFolder"
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val mediaUri = runCatching {
                context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            }.getOrNull()

            if (mediaUri != null) {
                val copied = runCatching {
                    context.contentResolver.openOutputStream(mediaUri)?.use { out ->
                        FileInputStream(localDest).use { input ->
                            input.copyTo(out, bufferSize = 32 * 1024)
                        }
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    context.contentResolver.update(mediaUri, values, null, null)
                    true
                }.getOrDefault(false)
                if (copied) {
                    publicDisplayLocation = "Downloads/$subFolder/$finalName"
                }
            }
        }

        ExportedFileInfo(
            outputFileName = finalName,
            contentUriString = providerUri.toString(),
            localFilePath = localDest.absolutePath,
            displayLocation = publicDisplayLocation,
            sizeBytes = localDest.length()
        )
    }

    /**
     * Save Copy to an explicit user-chosen SAF destination URI (from ActivityResultContracts.CreateDocument).
     */
    suspend fun saveCopyToUri(sourceFilePath: String?, sourceUriString: String?, destinationUri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val inputStream = when {
                    !sourceFilePath.isNullOrBlank() && File(sourceFilePath).exists() ->
                        FileInputStream(File(sourceFilePath))
                    !sourceUriString.isNullOrBlank() ->
                        context.contentResolver.openInputStream(Uri.parse(sourceUriString))
                    else -> null
                } ?: return@withContext false

                inputStream.use { input ->
                    context.contentResolver.openOutputStream(destinationUri, "w")?.use { output ->
                        input.copyTo(output, bufferSize = 32 * 1024)
                        output.flush()
                    } ?: return@withContext false
                }
                true
            }.getOrDefault(false)
        }

    fun buildOpenFileIntent(filePath: String?, uriString: String?, mimeType: String): Intent? {
        val uri = resolveShareableUri(filePath, uriString) ?: return null
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildShareFileIntent(filePath: String?, uriString: String?, mimeType: String, title: String): Intent? {
        val uri = resolveShareableUri(filePath, uriString) ?: return null
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(shareIntent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun resolveShareableUri(filePath: String?, uriString: String?): Uri? {
        if (!filePath.isNullOrBlank()) {
            val file = File(filePath)
            if (file.exists()) {
                return runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }.getOrNull()
            }
        }
        return uriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
    }
}
