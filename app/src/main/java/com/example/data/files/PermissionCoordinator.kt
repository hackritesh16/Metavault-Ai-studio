package com.example.data.files

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat

data class PermissionSummary(
    val notificationPermissionGranted: Boolean,
    val notificationPermissionRequired: Boolean,
    val persistedFolderCount: Int,
    val photoPickerAvailable: Boolean = true,
    val safAvailable: Boolean = true
)

class PermissionCoordinator(private val context: Context) {

    fun getSummary(): PermissionSummary {
        val notifRequired = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val notifGranted = if (notifRequired) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val persistedFolders = runCatching {
            context.contentResolver.persistedUriPermissions.count { it.isReadPermission }
        }.getOrDefault(0)

        return PermissionSummary(
            notificationPermissionGranted = notifGranted,
            notificationPermissionRequired = notifRequired,
            persistedFolderCount = persistedFolders
        )
    }

    fun hasReadAccess(uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }
}
