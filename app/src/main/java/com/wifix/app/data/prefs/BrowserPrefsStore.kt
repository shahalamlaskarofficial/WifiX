package com.wifix.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.browserPrefsDataStore by preferencesDataStore(name = "wifix_browser_prefs")

enum class BrowserSearchEngine(
    val id: String,
    val displayName: String,
    val homeUrl: String,
    val queryTemplate: String
) {
    DUCKDUCKGO(
        id = "duckduckgo",
        displayName = "DuckDuckGo",
        homeUrl = "https://duckduckgo.com",
        queryTemplate = "https://duckduckgo.com/?q=%s"
    ),
    STARTPAGE(
        id = "startpage",
        displayName = "Startpage",
        homeUrl = "https://www.startpage.com",
        queryTemplate = "https://www.startpage.com/do/search?q=%s"
    ),
    BRAVE(
        id = "brave",
        displayName = "Brave Search",
        homeUrl = "https://search.brave.com",
        queryTemplate = "https://search.brave.com/search?q=%s"
    ),
    GOOGLE(
        id = "google",
        displayName = "Google",
        homeUrl = "https://www.google.com",
        queryTemplate = "https://www.google.com/search?q=%s"
    );

    companion object {
        fun fromId(id: String?): BrowserSearchEngine {
            return entries.firstOrNull { it.id == id } ?: DUCKDUCKGO
        }
    }
}

data class BrowserSettings(
    val searchEngine: BrowserSearchEngine = BrowserSearchEngine.DUCKDUCKGO,
    val adBlockEnabled: Boolean = true,
    val httpsOnlyMode: Boolean = true,
    val acceptCookies: Boolean = true,
    val blockThirdPartyCookies: Boolean = true,
    val javascriptEnabled: Boolean = true,
    val saveHistory: Boolean = true,
    val filterSourceName: String = "Built-in Baseline",
    val filterUpdatedAtMs: Long = 0L
)

class BrowserPrefsStore(private val context: Context) {

    private val keySearchEngine = stringPreferencesKey("search_engine")
    private val keyAdBlock = booleanPreferencesKey("adblock_enabled")
    private val keyHttpsOnly = booleanPreferencesKey("https_only")
    private val keyAcceptCookies = booleanPreferencesKey("accept_cookies")
    private val keyBlock3pCookies = booleanPreferencesKey("block_3p_cookies")
    private val keyJsEnabled = booleanPreferencesKey("js_enabled")
    private val keySaveHistory = booleanPreferencesKey("save_history")
    private val keyFilterSource = stringPreferencesKey("filter_source")
    private val keyFilterUpdated = longPreferencesKey("filter_updated_ms")

    val settingsFlow: Flow<BrowserSettings> = context.browserPrefsDataStore.data.map { prefs ->
        BrowserSettings(
            searchEngine = BrowserSearchEngine.fromId(prefs[keySearchEngine]),
            adBlockEnabled = prefs[keyAdBlock] ?: true,
            httpsOnlyMode = prefs[keyHttpsOnly] ?: true,
            acceptCookies = prefs[keyAcceptCookies] ?: true,
            blockThirdPartyCookies = prefs[keyBlock3pCookies] ?: true,
            javascriptEnabled = prefs[keyJsEnabled] ?: true,
            saveHistory = prefs[keySaveHistory] ?: true,
            filterSourceName = prefs[keyFilterSource] ?: "Built-in Baseline",
            filterUpdatedAtMs = prefs[keyFilterUpdated] ?: 0L
        )
    }

    suspend fun updateSettings(settings: BrowserSettings) {
        context.browserPrefsDataStore.edit { prefs ->
            prefs[keySearchEngine] = settings.searchEngine.id
            prefs[keyAdBlock] = settings.adBlockEnabled
            prefs[keyHttpsOnly] = settings.httpsOnlyMode
            prefs[keyAcceptCookies] = settings.acceptCookies
            prefs[keyBlock3pCookies] = settings.blockThirdPartyCookies
            prefs[keyJsEnabled] = settings.javascriptEnabled
            prefs[keySaveHistory] = settings.saveHistory
        }
    }

    suspend fun recordFilterListUpdate(sourceName: String, timestampMs: Long) {
        context.browserPrefsDataStore.edit { prefs ->
            prefs[keyFilterSource] = sourceName
            prefs[keyFilterUpdated] = timestampMs
        }
    }
}
