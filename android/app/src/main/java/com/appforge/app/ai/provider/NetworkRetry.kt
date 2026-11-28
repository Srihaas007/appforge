package com.appforge.app.ai.provider

import android.util.Log
import kotlinx.coroutines.delay
import java.net.UnknownHostException
import java.io.IOException

/**
 * Retries transient network/DNS failures with exponential backoff.
 * Never logs secrets.
 */
object NetworkRetry {
    private const val TAG = "AppForge-Auth"

    suspend fun <T> withBackoff(
        attempts: Int = 4,
        initialDelayMs: Long = 400,
        label: String,
        block: suspend () -> T
    ): T {
        var delayMs = initialDelayMs
        var lastError: Exception? = null
        repeat(attempts) { index ->
            try {
                return block()
            } catch (e: Exception) {
                lastError = e
                val transient = e is UnknownHostException ||
                    e is IOException ||
                    e.message?.contains("Unable to resolve host", ignoreCase = true) == true ||
                    e.message?.contains("failed to connect", ignoreCase = true) == true
                Log.w(
                    TAG,
                    "$label attempt ${index + 1}/$attempts failed: ${e.javaClass.simpleName}: ${e.message} transient=$transient"
                )
                if (!transient || index == attempts - 1) throw e
                delay(delayMs)
                delayMs = (delayMs * 2).coerceAtMost(8_000)
            }
        }
        throw lastError ?: IllegalStateException("$label failed")
    }
}
