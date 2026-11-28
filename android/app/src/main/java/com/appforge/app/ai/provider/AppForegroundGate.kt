package com.appforge.app.ai.provider

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tracks whether [com.appforge.app.MainActivity] is resumed so OAuth token
 * exchange can wait until the app is foregrounded (Samsung MARs/Freecess).
 */
object AppForegroundGate {
    private const val TAG = "AppForge-Auth"

    private val foreground = MutableStateFlow(false)

    fun onResume() {
        foreground.value = true
        Log.i(TAG, "App foreground=true")
    }

    fun onPause() {
        foreground.value = false
        Log.i(TAG, "App foreground=false")
    }

    fun isForeground(): Boolean = foreground.value

    /**
     * Suspend until the activity is resumed, or [timeoutMs] elapses.
     * @return true if foreground was reached
     */
    suspend fun awaitForeground(timeoutMs: Long = 60_000L): Boolean {
        if (foreground.value) return true
        Log.i(TAG, "Waiting for app foreground (timeout=${timeoutMs}ms)")
        val reached = withTimeoutOrNull(timeoutMs) {
            foreground.first { it }
            true
        } == true
        Log.i(TAG, "Foreground wait result=$reached")
        return reached
    }
}
