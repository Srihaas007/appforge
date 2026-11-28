package com.appforge.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.appforge.app.ai.provider.AppForegroundGate
import com.appforge.app.ai.provider.AuthCallbackBus
import com.appforge.app.ui.AppRoot
import com.appforge.app.ui.theme.AfTheme
import com.appforge.app.ui.theme.AppForgeTheme
import com.appforge.app.ui.theme.ThemePreference

/**
 * launchMode=singleTop so OAuth deep links deliver via onNewIntent.
 * Deep links appforge://chatgpt|openrouter/callback-done return from Custom Tabs
 * after the loopback HTML redirect so token exchange runs in the foreground.
 */
class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "AppForge-Auth"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleAuthIntent(intent, source = "onCreate")
        setContent {
            val themePreference = remember { ThemePreference(this) }
            val themeMode by themePreference.mode.collectAsState()
            AppForgeTheme(themeMode = themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = AfTheme.colors.background
                ) {
                    AppRoot(
                        themePreference = themePreference,
                        themeMode = themeMode
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAuthIntent(intent, source = "onNewIntent")
    }

    override fun onResume() {
        super.onResume()
        AppForegroundGate.onResume()
        handleAuthIntent(intent, source = "onResume")
    }

    override fun onPause() {
        AppForegroundGate.onPause()
        super.onPause()
    }

    private fun handleAuthIntent(intent: Intent?, source: String) {
        val data: Uri = intent?.data ?: return
        if (data.scheme != "appforge") return

        when (data.host) {
            "chatgpt", "openrouter" -> {
                Log.i(TAG, "MainActivity $source auth deep link host=${data.host} path=${data.path}")
                AuthCallbackBus.emit(data)
                intent.data = null
            }
            "debug" -> {
                // Debug-only deep links for emulator screenshot coverage
                Log.i(TAG, "MainActivity $source debug deep link path=${data.path}")
                AuthCallbackBus.emit(data)
                intent.data = null
            }
            else -> Log.i(TAG, "MainActivity $source ignored host=${data.host}")
        }
    }
}
