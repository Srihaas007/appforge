package com.appforge.app

import android.app.Application
import android.util.Log
import com.appforge.app.notifications.BuildNotifier

class AppForgeApplication : Application() {

    companion object {
        private const val TAG = "AppForge"

        lateinit var instance: AppForgeApplication
            private set
    }

    lateinit var buildNotifier: BuildNotifier
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        buildNotifier = BuildNotifier(this).also { it.ensureChannels() }
        Log.i(TAG, "AppForge initialized")
    }
}
