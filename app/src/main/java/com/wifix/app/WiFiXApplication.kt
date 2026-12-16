package com.wifix.app

import android.app.Application
import android.content.ComponentCallbacks2
import com.wifix.app.core.security.CacheManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WiFiXApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Keep storage and WebView cache lean automatically on app startup
        appScope.launch {
            runCatching { CacheManager(applicationContext).trimIfExceedsCap(maxMb = 35) }
        }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            appScope.launch {
                runCatching { CacheManager(applicationContext).clearBrowserCache() }
            }
        }
    }
}
