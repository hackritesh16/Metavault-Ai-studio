package com.example.data.files

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import com.example.domain.model.FileCategory
import com.example.domain.model.FormatCapabilities
import com.example.domain.model.StorageOverview
import com.example.domain.model.VaultFileItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.coroutineContext

class FileBrowserRepository(private val context: Context) {

    val tempProcessingDir: File
        get() = File(context.cacheDir, "processing").apply { mkdirs() }

    val vaultExportsDir: File
        get() = File(context.filesDir, "exports").apply { mkdirs() }

    val wallpaperCacheFile: File
        get() = File(context.filesDir, "custom_wallpaper.jpg")

    /**
     * Persist a user-picked wallpaper image locally inside app storage so the URI never expires.
     */
    suspend fun copyWallpaperLocally(sourceUri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(wallpaperCacheFile).use { output ->
                    input.copyTo(output, bufferSize = 16 * 1024)
                }
            } ?: return@withContext null
            Uri.fromFile(wallpaperCacheFile).toString()
        }.getOrNull()
    }

    /**
     * Resolve a single URI picked via Photo Picker or Storage Access Framework.
     */
    suspend fun resolveUri(uri: Uri, sourceLabel: String = "Picked File"): VaultFileItem? =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                var name = "unnamed_file"
                var size = 0L
                var lastModified = System.currentTimeMillis()

                if (uri.scheme == ContentResolver.SCHEME_FILE) {
                    val f = File(uri.path ?: return@withContext null)
                    if (!f.exists()) return@withContext null
                    name = f.name
                    size = f.length()
                    lastModified = f.lastModified()
                } else {
                    resolver.query(uri, null, null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (nameIdx >= 0) {
                                cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
                            }
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                                size = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                            }
                        }
                    }
                    DocumentFile.fromSingleUri(context, uri)?.let { doc ->
                        if (name == "unnamed_file" && !doc.name.isNullOrBlank()) name = doc.name!!
                        if (size == 0L && doc.length() > 0L) size = doc.length()
                        if (doc.lastModified() > 0L) lastModified = doc.lastModified()
                    }
                }

                val mime = resolver.getType(uri)
                    ?: guessMimeFromName(name)
                    ?: "application/octet-stream"
                val ext = extractExtension(name, mime)
                if (!name.contains('.') && ext.isNotBlank()) {
                    name = "$name.$ext"
                }

                val category = FormatCapabilities.detectCategory(ext, mime)
                VaultFileItem(
                    uriString = uri.toString(),
                    name = sanitizeDisplayName(name),
                    extension = ext,
                    mimeType = mime,
                    sizeBytes = size,
                    lastModifiedMillis = lastModified,
                    category = category,
                    sourceLabel = sourceLabel,
                    capability = FormatCapabilities.forExtension(ext, mime)
                )
            }.getOrNull()
        }

    /**
     * Take persistable read permission for a SAF directory tree (supports internal & removable storage).
     */
    fun persistTreePermission(treeUri: Uri): Boolean {
        return runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            true
        }.getOrDefault(false)
    }

    /**
     * Scan all user-connected SAF folders + app-owned MetaVault exports directory.
     * Never fabricates counts; only returns files genuinely accessible to the app.
     */
    suspend fun scanAccessibleFiles(
        connectedTreeUris: Set<String>,
        maxFilesPerTree: Int = 500
    ): List<VaultFileItem> = withContext(Dispatchers.IO) {
        val collected = LinkedHashMap<String, VaultFileItem>()

        // 1. Scan connected SAF folders (including SD cards & document providers)
        for (treeUriStr in connectedTreeUris) {
            coroutineContext.ensureActive()
            val treeUri = runCatching { Uri.parse(treeUriStr) }.getOrNull() ?: continue
            val root = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull()
            if (root == null || !root.exists() || !root.canRead()) continue
            val folderLabel = root.name ?: "Connected Folder"
            scanDocumentTreeRecursive(
                node = root,
                folderLabel = folderLabel,
                collected = collected,
                remainingBudget = maxFilesPerTree,
                depth = 0
            )
        }

        // 2. Scan app-owned exports folder (real processed outputs)
        vaultExportsDir.listFiles()?.forEach { file ->
            coroutineContext.ensureActive()
            if (file.isFile && file.length() > 0L) {
                val uri = Uri.fromFile(file)
                val ext = file.extension.lowercase()
                val mime = guessMimeFromName(file.name) ?: "application/octet-stream"
                collected[uri.toString()] = VaultFileItem(
                    uriString = uri.toString(),
                    name = file.name,
                    extension = ext,
                    mimeType = mime,
                    sizeBytes = file.length(),
                    lastModifiedMillis = file.lastModified(),
                    category = FormatCapabilities.detectCategory(ext, mime),
                    sourceLabel = "MetaVault Exports",
                    capability = FormatCapabilities.forExtension(ext, mime)
                )
            }
        }

        collected.values.sortedByDescending { it.lastModifiedMillis }
    }

    private suspend fun scanDocumentTreeRecursive(
        node: DocumentFile,
        folderLabel: String,
        collected: MutableMap<String, VaultFileItem>,
        remainingBudget: Int,
        depth: Int
    ): Int {
        if (depth > 4 || remainingBudget <= 0) return remainingBudget
        var budget = remainingBudget
        val children = runCatching { node.listFiles() }.getOrNull() ?: return budget
        for (child in children) {
            coroutineContext.ensureActive()
            if (budget <= 0) break
            if (child.isDirectory) {
                budget = scanDocumentTreeRecursive(child, folderLabel, collected, budget, depth + 1)
            } else if (child.isFile) {
                val name = child.name ?: continue
                val mime = child.type ?: guessMimeFromName(name) ?: "application/octet-stream"
                val ext = extractExtension(name, mime)
                val uriStr = child.uri.toString()
                if (uriStr !in collected) {
                    collected[uriStr] = VaultFileItem(
                        uriString = uriStr,
                        name = sanitizeDisplayName(name),
                        extension = ext,
                        mimeType = mime,
                        sizeBytes = child.length().coerceAtLeast(0L),
                        lastModifiedMillis = child.lastModified(),
                        category = FormatCapabilities.detectCategory(ext, mime),
                        sourceLabel = folderLabel,
                        capability = FormatCapabilities.forExtension(ext, mime)
                    )
                    budget--
                }
            }
        }
        return budget
    }

    /**
     * Safely stage a content/file URI into a bounded temporary working file for engine processing.
     */
    suspend fun stageToTempFile(uri: Uri, extension: String): File = withContext(Dispatchers.IO) {
        val safeExt = extension.lowercase().replace(Regex("[^a-z0-9]"), "").take(8)
        val suffix = if (safeExt.isNotBlank()) ".$safeExt" else ".tmp"
        val dest = File(tempProcessingDir, "stage_${UUID.randomUUID()}$suffix")

        val inputStream = if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val f = File(uri.path ?: throw IOException("Invalid file path"))
            if (!f.exists()) throw IOException("Source file no longer exists.")
            f.inputStream()
        } else {
            context.contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to read source file. Permission may have been revoked.")
        }

        try {
            inputStream.use { input ->
                FileOutputStream(dest).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        coroutineContext.ensureActive()
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            if (dest.length() == 0L) {
                dest.delete()
                throw IOException("Source file is empty or unreadable.")
            }
            dest
        } catch (t: Throwable) {
            dest.delete()
            throw t
        }
    }

    fun createTempOutputFile(prefix: String, extension: String): File {
        val safeExt = extension.lowercase().replace(Regex("[^a-z0-9]"), "").take(8)
        val suffix = if (safeExt.isNotBlank()) ".$safeExt" else ".bin"
        return File(tempProcessingDir, "${prefix}_${UUID.randomUUID()}$suffix")
    }

    suspend fun clearTempFiles(): Long = withContext(Dispatchers.IO) {
        var reclaimed = 0L
        tempProcessingDir.listFiles()?.forEach { file ->
            val len = file.length()
            if (file.delete()) reclaimed += len
        }
        reclaimed
    }

    suspend fun getStorageOverview(connectedFolderCount: Int): StorageOverview =
        withContext(Dispatchers.IO) {
            val stat = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
            val available = stat?.availableBytes ?: 0L
            val total = stat?.totalBytes ?: 0L
            val tempBytes = tempProcessingDir.listFiles()?.sumOf { it.length() } ?: 0L
            val exportBytes = vaultExportsDir.listFiles()?.sumOf { it.length() } ?: 0L
            StorageOverview(
                availableBytes = available,
                totalBytes = total,
                tempCacheBytes = tempBytes,
                vaultExportsBytes = exportBytes,
                connectedFolderCount = connectedFolderCount
            )
        }

    fun isOutputAccessible(uriString: String?, filePath: String?): Boolean {
        if (!filePath.isNullOrBlank()) {
            val f = File(filePath)
            if (f.exists() && f.length() > 0L) return true
        }
        if (!uriString.isNullOrBlank()) {
            val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
            if (uri.scheme == ContentResolver.SCHEME_FILE) {
                val f = File(uri.path ?: return false)
                return f.exists() && f.length() > 0L
            }
            return runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length != 0L } ?: false
            }.getOrDefault(false)
        }
        return false
    }

    companion object {
        fun extractExtension(fileName: String, mimeType: String): String {
            val dotIdx = fileName.lastIndexOf('.')
            if (dotIdx > 0 && dotIdx < fileName.length - 1) {
                return fileName.substring(dotIdx + 1).lowercase().replace(Regex("[^a-z0-9]"), "")
            }
            return MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)?.lowercase() ?: ""
        }

        fun guessMimeFromName(fileName: String): String? {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext.isBlank()) return null
            return when (ext) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "mp4", "m4v" -> "video/mp4"
                "mov" -> "video/quicktime"
                "mp3" -> "audio/mpeg"
                "m4a" -> "audio/mp4"
                "flac" -> "audio/flac"
                "ogg", "oga" -> "audio/ogg"
                "opus" -> "audio/opus"
                "pdf" -> "application/pdf"
                "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            }
        }

        fun sanitizeDisplayName(name: String): String {
            return name.replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]"), "_").trim().ifBlank { "file" }
        }
    }
}
