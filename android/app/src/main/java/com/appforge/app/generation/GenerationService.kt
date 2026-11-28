package com.appforge.app.generation

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import com.appforge.app.AppForgeApplication
import com.appforge.app.ai.generation.GenLog
import com.appforge.app.notifications.BuildNotifier
import com.appforge.app.ui.viewmodel.GenerationRunner
import com.appforge.app.ui.viewmodel.PipelinePhase
import com.appforge.app.ui.viewmodel.PipelineState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * dataSync foreground service that keeps AppForge alive (and allowed on the network) while
 * [GenerationRunner] talks to the AI and builds — e.g. after the user presses HOME. Some phones
 * (Samsung) cut a backgrounded app's sockets within seconds otherwise.
 *
 * It does no work itself: it shows an ongoing "stage · attempt n/3" notification, holds a
 * partial wake lock for the duration only, and stops as soon as the pipeline reaches a
 * terminal state (failed, or built and waiting for the user to confirm the install).
 */
class GenerationService : Service() {

    companion object {
        private const val WAKELOCK_TIMEOUT_MS = 20 * 60_000L

        /** Must be called while the app is in the foreground (user tapped Build / Fix / Retry). */
        fun start(context: Context) {
            try {
                val intent = Intent(context, GenerationService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
                else context.startService(intent)
            } catch (e: Exception) {
                // e.g. ForegroundServiceStartNotAllowedException: the pipeline still runs, just
                // without background protection.
                GenLog.w("Could not start the background service; generation continues only while the app is open", e)
            }
        }
    }

    private var scope: CoroutineScope? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val notifier: BuildNotifier
        get() = (application as? AppForgeApplication)?.buildNotifier ?: BuildNotifier(this)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        notifier.ensureChannels()
        val runner = GenerationRunner.get(this)
        try {
            ServiceCompat.startForeground(
                this, BuildNotifier.ID_GENERATION_ONGOING, buildNotification(runner.state.value),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
            )
            GenLog.i("Background service: foreground (dataSync) started")
        } catch (e: Exception) {
            GenLog.w("Background service: startForeground failed", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (wakeLock == null) {
            wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AppForge:generation").apply {
                    setReferenceCounted(false)
                    acquire(WAKELOCK_TIMEOUT_MS)
                }
            GenLog.i("Background service: wake lock held")
        }
        if (scope == null) {
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { sc ->
                sc.launch {
                    var lastKey = ""
                    runner.state.collect { st ->
                        if (GenerationRunner.isTerminal(st)) {
                            GenLog.i("Background service: pipeline ${st?.phase?.label ?: "dismissed"} → stopping")
                            stopEverything()
                            return@collect
                        }
                        val key = "${st!!.phase}|${st.stepIndex}|${st.stage}|${st.attempt}|${(st.progress * 20).toInt()}"
                        if (key != lastKey) {
                            lastKey = key
                            notifier.updateGenerationOngoing(buildNotification(st))
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(st: PipelineState?) = notifier.generationOngoing(
        title = if (st == null) "AppForge" else "${st.phase.label} ${st.appName}",
        text = if (st == null) "Starting…" else (st.stepLabel?.let { "$it · " } ?: "") + "${st.stage} · attempt ${st.attempt}/${st.maxAttempts}",
        progressPercent = ((st?.progress ?: 0f) * 100).toInt(),
        indeterminate = st == null || st.phase == PipelinePhase.GENERATING
    )

    private fun stopEverything() {
        releaseWakeLock()
        try { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) } catch (ignored: Exception) { }
        stopSelf()
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        if (wakeLock != null) GenLog.i("Background service: wake lock released")
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        scope?.cancel()
        scope = null
        super.onDestroy()
    }
}
