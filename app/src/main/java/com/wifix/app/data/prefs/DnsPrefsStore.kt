package com.wifix.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dnsPrefsDataStore by preferencesDataStore(name = "wifix_dns_prefs")

data class DnsPreferences(
    val selectedProviderId: String = "system",
    val selectedProviderName: String = "System / ISP Default",
    val selectedPrimaryIp: String = "",
    val selectedDotHostname: String = "",
    val totalFailuresObserved: Int = 0
)

class DnsPrefsStore(private val context: Context) {

    private val keyId = stringPreferencesKey("dns_provider_id")
    private val keyName = stringPreferencesKey("dns_provider_name")
    private val keyIp = stringPreferencesKey("dns_primary_ip")
    private val keyDot = stringPreferencesKey("dns_dot_host")
    private val keyFailures = intPreferencesKey("dns_failures_observed")

    val prefsFlow: Flow<DnsPreferences> = context.dnsPrefsDataStore.data.map { prefs ->
        DnsPreferences(
            selectedProviderId = prefs[keyId] ?: "system",
            selectedProviderName = prefs[keyName] ?: "System / ISP Default",
            selectedPrimaryIp = prefs[keyIp].orEmpty(),
            selectedDotHostname = prefs[keyDot].orEmpty(),
            totalFailuresObserved = prefs[keyFailures] ?: 0
        )
    }

    suspend fun selectProvider(id: String, name: String, primaryIp: String, dotHostname: String) {
        context.dnsPrefsDataStore.edit { prefs ->
            prefs[keyId] = id
            prefs[keyName] = name
            prefs[keyIp] = primaryIp
            prefs[keyDot] = dotHostname
        }
    }

    suspend fun recordFailures(delta: Int) {
        if (delta <= 0) return
        context.dnsPrefsDataStore.edit { prefs ->
            val current = prefs[keyFailures] ?: 0
            prefs[keyFailures] = current + delta
        }
    }
}
