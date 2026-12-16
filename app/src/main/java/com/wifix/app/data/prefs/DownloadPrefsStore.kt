package com.wifix.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.downloadPrefsDataStore by preferencesDataStore(name = "wifix_download_prefs")

data class DownloadSettings(
    val defaultThreads: Int = 4,
    val maxConcurrentDownloads: Int = 2,
    val wifiOnlyGlobal: Boolean = false,
    val mobileDataWarnThresholdMb: Int = 25,
    val saveSubfolder: String = "WiFiX",
    val totalMobileBytesTracked: Long = 0L
)

class DownloadPrefsStore(private val context: Context) {

    private val keyThreads = intPreferencesKey("default_threads")
    private val keyConcurrent = intPreferencesKey("max_concurrent")
    private val keyWifiOnly = booleanPreferencesKey("wifi_only_global")
    private val keyMobileThreshold = intPreferencesKey("mobile_warn_mb")
    private val keySubfolder = stringPreferencesKey("save_subfolder")
    private val keyMobileBytes = longPreferencesKey("total_mobile_bytes")

    val settingsFlow: Flow<DownloadSettings> = context.downloadPrefsDataStore.data.map { prefs ->
        DownloadSettings(
            defaultThreads = (prefs[keyThreads] ?: 4).coerceIn(1, 8),
            maxConcurrentDownloads = (prefs[keyConcurrent] ?: 2).coerceIn(1, 4),
            wifiOnlyGlobal = prefs[keyWifiOnly] ?: false,
            mobileDataWarnThresholdMb = (prefs[keyMobileThreshold] ?: 25).coerceIn(1, 2048),
            saveSubfolder = (prefs[keySubfolder] ?: "WiFiX").ifBlank { "WiFiX" },
            totalMobileBytesTracked = prefs[keyMobileBytes] ?: 0L
        )
    }

    suspend fun updateSettings(settings: DownloadSettings) {
        context.downloadPrefsDataStore.edit { prefs ->
            prefs[keyThreads] = settings.defaultThreads.coerceIn(1, 8)
            prefs[keyConcurrent] = settings.maxConcurrentDownloads.coerceIn(1, 4)
            prefs[keyWifiOnly] = settings.wifiOnlyGlobal
            prefs[keyMobileThreshold] = settings.mobileDataWarnThresholdMb.coerceIn(1, 2048)
            prefs[keySubfolder] = settings.saveSubfolder.trim().replace(Regex("[^a-zA-Z0-9_-]"), "").ifEmpty { "WiFiX" }
        }
    }

    suspend fun addMobileBytes(deltaBytes: Long) {
        if (deltaBytes <= 0L) return
        context.downloadPrefsDataStore.edit { prefs ->
            val current = prefs[keyMobileBytes] ?: 0L
            prefs[keyMobileBytes] = current + deltaBytes
        }
    }
}
