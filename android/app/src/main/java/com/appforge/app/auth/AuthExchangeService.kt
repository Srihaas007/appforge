package com.appforge.app.auth

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Short-lived foreground service (dataSync) so OAuth token exchange can use
 * the network while Samsung MARs would otherwise freeze a backgrounded process.
 */
class AuthExchangeService : Service() {

    companion object {
        private const val TAG = "AppForge-Auth"
        private const val CHANNEL_ID = "appforge_auth_exchange"
        private const val NOTIF_ID = 2101

        @Volatile
        private var pendingWork: (suspend () -> Unit)? = null

        @Volatile
        private var result: CompletableDeferred<Boolean>? = null

        /**
         * Run [block] inside a briefly held dataSync foreground service.
         * Falls back to running [block] inline if the service cannot start
         * (e.g. unit tests / missing notification permission).
         */
        suspend fun runExchange(context: Context, block: suspend () -> Unit): Boolean =
            withContext(Dispatchers.Main) {
                val deferred = CompletableDeferred<Boolean>()
                pendingWork = block
                result = deferred
                val intent = Intent(context, AuthExchangeService::class.java)
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(intent)
                    } else {
                        context.startService(intent)
                    }
                    withTimeout(90_000L) { deferred.await() }
                } catch (e: Exception) {
                    Log.w(TAG, "Auth exchange service failed, running inline: ${e.message}")
                    try {
                        withContext(Dispatchers.IO) { block() }
                        true
                    } catch (inner: Exception) {
                        Log.w(TAG, "Inline exchange failed: ${inner.message}")
                        false
                    }
                } finally {
                    pendingWork = null
                    result = null
                }
            }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Finishing sign-in")
            .setContentText("Connecting securely…")
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        var foregroundOk = false
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIF_ID, notification)
            }
            foregroundOk = true
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed (will still run exchange): ${e.message}")
        }

        Thread {
            val work = pendingWork
            val ok = try {
                if (work != null) {
                    runBlocking { work() }
                    true
                } else {
                    false
                }
            } catch (e: Exception) {
                Log.w(TAG, "Exchange work error: ${e.message}")
                false
            }
            result?.complete(ok)
            if (foregroundOk) {
                try {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } catch (_: Exception) {
                }
            }
            stopSelf()
        }.start()

        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Sign-in",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Brief notification while finishing AI account sign-in"
            }
        )
    }
}
