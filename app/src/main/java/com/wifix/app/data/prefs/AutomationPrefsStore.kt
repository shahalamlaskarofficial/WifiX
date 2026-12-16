package com.wifix.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.wifix.app.core.automation.AutomationConfig
import com.wifix.app.core.automation.OptimisationProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.automationDataStore by preferencesDataStore(name = "wifix_automation_prefs")

class AutomationPrefsStore(private val context: Context) {

    private val keyActiveProfile = stringPreferencesKey("active_profile")
    private val keyHealthEnabled = booleanPreferencesKey("health_monitor_enabled")
    private val keyOutageAlerts = booleanPreferencesKey("outage_alerts_enabled")
    private val keySchedEnabled = booleanPreferencesKey("schedule_enabled")
    private val keySchedProfile = stringPreferencesKey("schedule_profile")
    private val keySchedHour = intPreferencesKey("schedule_hour")
    private val keySchedMin = intPreferencesKey("schedule_minute")
    private val keyLastHealthStatus = stringPreferencesKey("last_health_status")
    private val keyLastHealthMs = longPreferencesKey("last_health_ms")

    val configFlow: Flow<AutomationConfig> = context.automationDataStore.data.map { prefs ->
        AutomationConfig(
            activeProfile = OptimisationProfile.fromId(prefs[keyActiveProfile]),
            healthMonitorEnabled = prefs[keyHealthEnabled] ?: false,
            outageAlertsEnabled = prefs[keyOutageAlerts] ?: false,
            scheduleEnabled = prefs[keySchedEnabled] ?: false,
            scheduledProfile = OptimisationProfile.fromId(prefs[keySchedProfile] ?: OptimisationProfile.GAMING.id),
            scheduleHour24 = (prefs[keySchedHour] ?: 20).coerceIn(0, 23),
            scheduleMinute = (prefs[keySchedMin] ?: 0).coerceIn(0, 59),
            lastHealthCheckStatus = prefs[keyLastHealthStatus] ?: "Background health monitor idle",
            lastHealthCheckMs = prefs[keyLastHealthMs] ?: 0L
        )
    }

    suspend fun setActiveProfile(profile: OptimisationProfile) {
        context.automationDataStore.edit { prefs ->
            prefs[keyActiveProfile] = profile.id
        }
    }

    suspend fun updateAutomationSettings(config: AutomationConfig) {
        context.automationDataStore.edit { prefs ->
            prefs[keyActiveProfile] = config.activeProfile.id
            prefs[keyHealthEnabled] = config.healthMonitorEnabled
            prefs[keyOutageAlerts] = config.outageAlertsEnabled
            prefs[keySchedEnabled] = config.scheduleEnabled
            prefs[keySchedProfile] = config.scheduledProfile.id
            prefs[keySchedHour] = config.scheduleHour24.coerceIn(0, 23)
            prefs[keySchedMin] = config.scheduleMinute.coerceIn(0, 59)
        }
    }

    suspend fun recordHealthCheck(status: String, timestampMs: Long = System.currentTimeMillis()) {
        context.automationDataStore.edit { prefs ->
            prefs[keyLastHealthStatus] = status
            prefs[keyLastHealthMs] = timestampMs
        }
    }
}
