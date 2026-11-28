package com.appforge.app.ai.generation

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Step-by-step log of the prompt-to-app pipeline (logcat tag `AppForge-Gen`) plus an in-memory
 * ring buffer the app shows in "Generation log" (Settings) and can copy to the clipboard.
 *
 * Never pass tokens, API keys, Authorization headers or full prompt/reply bodies here — log
 * lengths instead. As a second line of defence every line goes through [redact].
 */
object GenLog {
    const val TAG = "AppForge-Gen"
    private const val MAX_LINES = 500

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    /** Set to false in JVM unit tests (android.util.Log is not available there). */
    @Volatile var useLogcat: Boolean = true

    private val time = ThreadLocal.withInitial { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }

    fun i(msg: String) = add('I', msg, null)
    fun w(msg: String, e: Throwable? = null) = add('W', msg, e)

    /** "IOException: message" with the message redacted and shortened. */
    fun describe(e: Throwable): String {
        val m = e.message?.let { redact(it).take(200) }
        return if (m.isNullOrBlank()) e.javaClass.simpleName else "${e.javaClass.simpleName}: $m"
    }

    fun clear() { _lines.value = emptyList() }

    fun text(): String = _lines.value.joinToString("\n")

    private fun add(level: Char, raw: String, e: Throwable?) {
        val msg = redact(if (e != null) "$raw — ${describe(e)}" else raw)
        if (useLogcat) {
            try {
                if (level == 'W') Log.w(TAG, msg) else Log.i(TAG, msg)
            } catch (ignored: Throwable) {
                useLogcat = false
            }
        }
        val line = "${time.get()!!.format(Date())} $level $msg"
        synchronized(this) {
            val next = _lines.value + line
            _lines.value = if (next.size > MAX_LINES) next.takeLast(MAX_LINES) else next
        }
    }

    private val bearer = Regex("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]+")
    private val jwt = Regex("eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}(\\.[A-Za-z0-9_-]*)?")
    private val skKey = Regex("\\b(sk|rk)-[A-Za-z0-9_-]{8,}")
    private val kv = Regex("(?i)\\b(access_token|refresh_token|id_token|api_key|apikey|authorization|code|client_secret)(\"?\\s*[:=]\\s*\"?)[^\"&\\s,}]+")

    /** Removes anything that looks like a credential. */
    fun redact(s: String): String = s
        .replace(bearer, "$1[redacted]")
        .replace(jwt, "[redacted-jwt]")
        .replace(skKey, "$1-[redacted]")
        .replace(kv, "$1$2[redacted]")
}

/** Small stopwatch for "took N ms" log lines. */
class StepTimer {
    private val start = System.nanoTime()
    fun ms(): Long = (System.nanoTime() - start) / 1_000_000
}
