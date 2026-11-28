package com.appforge.app.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.appforge.app.MainActivity
import com.appforge.app.R
import com.appforge.app.permissions.PermissionStatus

/**
 * Posts user-visible notifications for permission needs, build progress,
 * completion/failure, and install-ready. No-ops when notifications are disabled.
 */
class BuildNotifier(private val context: Context) {

    companion object {
        private const val TAG = "AppForge-Auth"
        const val CHANNEL_BUILDS = "appforge_builds"
        const val CHANNEL_PERMISSIONS = "appforge_permissions"

        private const val ID_BUILD = 1001
        private const val ID_PERMISSION = 1002
        private const val ID_INSTALL = 1003
    }

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_BUILDS,
                "Builds",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Build progress, completion, and failures"
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PERMISSIONS,
                "Permissions",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Reminders when AppForge needs a permission"
            }
        )
        Log.i(TAG, "Notification channels ensured")
    }

    fun notifyPermissionNeeded(title: String, body: String) {
        if (!PermissionStatus.areNotificationsEnabled(context)) {
            Log.i(TAG, "Skip permission notification — not granted")
            return
        }
        post(ID_PERMISSION, CHANNEL_PERMISSIONS, title, body)
    }

    fun notifyBuildProgress(projectName: String, stage: String, progressPercent: Int) {
        if (!PermissionStatus.areNotificationsEnabled(context)) return
        val builder = baseBuilder(CHANNEL_BUILDS, "Building $projectName", stage)
            .setProgress(100, progressPercent.coerceIn(0, 100), progressPercent <= 0)
            .setOngoing(true)
        safelyNotify(ID_BUILD, builder)
    }

    fun notifyBuildSucceeded(projectName: String) {
        if (!PermissionStatus.areNotificationsEnabled(context)) return
        post(ID_BUILD, CHANNEL_BUILDS, "Build finished", "$projectName is ready to install")
    }

    fun notifyBuildFailed(projectName: String, reason: String) {
        if (!PermissionStatus.areNotificationsEnabled(context)) return
        post(ID_BUILD, CHANNEL_BUILDS, "Build failed", "$projectName: $reason")
    }

    fun notifyInstallReady(projectName: String) {
        if (!PermissionStatus.areNotificationsEnabled(context)) return
        post(ID_INSTALL, CHANNEL_BUILDS, "Install ready", "Tap to open AppForge and install $projectName")
    }

    private fun post(id: Int, channel: String, title: String, body: String) {
        safelyNotify(id, baseBuilder(channel, title, body).setOngoing(false))
    }

    private fun baseBuilder(channel: String, title: String, body: String): NotificationCompat.Builder {
        val launch = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(launch)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
    }

    private fun safelyNotify(id: Int, builder: NotificationCompat.Builder) {
        try {
            NotificationManagerCompat.from(context).notify(id, builder.build())
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot post notification: ${e.message}")
        }
    }
}
