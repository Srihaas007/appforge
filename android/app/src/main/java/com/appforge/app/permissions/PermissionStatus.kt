package com.appforge.app.permissions

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Always reads grant state from the system — never from an in-memory cache alone.
 */
object PermissionStatus {

    data class Snapshot(
        val notificationsGranted: Boolean,
        val canRequestPackageInstalls: Boolean,
        val internetDeclared: Boolean = true
    )

    fun snapshot(context: Context): Snapshot {
        return Snapshot(
            notificationsGranted = areNotificationsEnabled(context),
            canRequestPackageInstalls = canInstallPackages(context)
        )
    }

    fun areNotificationsEnabled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val runtime = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            // Also respect the user disabling the channel/app notifications
            return runtime && NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun isRuntimeGranted(context: Context, permission: String): Boolean {
        return when (permission) {
            Manifest.permission.POST_NOTIFICATIONS -> areNotificationsEnabled(context)
            "android.permission.REQUEST_INSTALL_PACKAGES" -> canInstallPackages(context)
            Manifest.permission.INTERNET,
            Manifest.permission.FOREGROUND_SERVICE,
            Manifest.permission.FOREGROUND_SERVICE_DATA_SYNC,
            Manifest.permission.USE_BIOMETRIC -> true // normal / install-time
            else -> ContextCompat.checkSelfPermission(context, permission) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    /** Permissions that still need a user action. */
    fun needingUserAction(context: Context): List<AppForgePermissions.PermissionInfo> {
        return AppForgePermissions.hostPermissions().filter { info ->
            when {
                info.permission == Manifest.permission.POST_NOTIFICATIONS ->
                    !areNotificationsEnabled(context)
                info.permission == "android.permission.REQUEST_INSTALL_PACKAGES" ->
                    !canInstallPackages(context)
                info.requiresRuntimeRequest ->
                    ContextCompat.checkSelfPermission(context, info.permission) !=
                        PackageManager.PERMISSION_GRANTED
                else -> false
            }
        }
    }
}
