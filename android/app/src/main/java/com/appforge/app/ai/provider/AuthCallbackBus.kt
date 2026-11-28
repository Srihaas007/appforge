package com.appforge.app.ai.provider

import android.net.Uri
import android.util.Log
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Bridges MainActivity deep-link intents to Compose UI.
 * Survives configuration changes; buffered so a callback is not lost
 * if the collector is briefly inactive during process restore.
 */
object AuthCallbackBus {
    private const val TAG = "AppForge-Auth"

    private val _events = MutableSharedFlow<Uri>(
        replay = 1,
        extraBufferCapacity = 1
    )
    val events: SharedFlow<Uri> = _events.asSharedFlow()

    fun emit(uri: Uri) {
        Log.i(
            TAG,
            "Auth callback bus emit: scheme=${uri.scheme} host=${uri.host} path=${uri.path}"
        )
        val accepted = _events.tryEmit(uri)
        if (!accepted) {
            Log.w(TAG, "Auth callback bus dropped event (buffer full)")
        }
    }

    fun clearReplay() {
        // Consume replay by resetting — SharedFlow has no clear; collectors
        // should ignore duplicate handled URIs via local remembered set.
    }
}
