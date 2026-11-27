package com.appforge.app

import android.app.Application
import android.util.Log

class AppForgeApplication : Application() {
    
    companion object {
        private const val TAG = "AppForge"
        
        lateinit var instance: AppForgeApplication
            private set
    }
    
    override fun onCreate() {
        super.onCreate()
        instance = this
        Log.i(TAG, "AppForge initialized")
    }
}
