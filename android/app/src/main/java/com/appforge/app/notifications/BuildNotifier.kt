package com.appforge.app.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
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
        const val CHANNEL_GENERATION = "appforge_generation"
        const val ID_GENERATION_ONGOING = 1101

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
                CHANNEL_GENERATION,
                "App generation in progress",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Ongoing notification while AppForge writes and builds an app in the background"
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

    /** Ongoing notification for the generation foreground service (shown even if the user taps away). */
    fun generationOngoing(title: String, text: String, progressPercent: Int, indeterminate: Boolean): android.app.Notification =
        NotificationCompat.Builder(context, CHANNEL_GENERATION)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(100, progressPercent.coerceIn(0, 100), indeterminate)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    fun updateGenerationOngoing(notification: android.app.Notification) {
        if (!PermissionStatus.areNotificationsEnabled(context)) return
        try {
            NotificationManagerCompat.from(context).notify(ID_GENERATION_ONGOING, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot post notification: ${e.message}")
        }
    }

    /**
     * "Ready to install — tap". Tapping opens Android's package installer for the APK, where the
     * user must confirm. Nothing is installed without that confirmation.
     */
    fun notifyReadyToInstall(projectName: String, apk: File) {
        if (!PermissionStatus.areNotificationsEnabled(context)) {
            Log.i(TAG, "Skip install-ready notification — notifications not granted")
            return
        }
        val tap = try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
            val install = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
            PendingIntent.getActivity(context, 7, install, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        } catch (e: Exception) {
            Log.w(TAG, "Install intent unavailable, falling back to opening AppForge: ${e.message}")
            openAppIntent()
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_BUILDS)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("$projectName is ready to install")
            .setContentText("Tap to install — Android will ask you to confirm")
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        safelyNotify(ID_INSTALL, builder)
    }

    fun notifyGenerationFailed(projectName: String, reason: String) {
        if (!PermissionStatus.areNotificationsEnabled(context)) return
        post(ID_BUILD, CHANNEL_BUILDS, "$projectName: generation failed", "$reason — tap to see details")
    }

    fun cancelInstallReady() {
        try { NotificationManagerCompat.from(context).cancel(ID_INSTALL) } catch (ignored: Exception) { }
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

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
