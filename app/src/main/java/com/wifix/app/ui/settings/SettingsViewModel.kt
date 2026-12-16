package com.wifix.app.ui.settings

import android.app.Application
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wifix.app.core.network.NetworkMath
import com.wifix.app.core.security.CacheBreakdown
import com.wifix.app.core.security.CacheManager
import com.wifix.app.core.security.RouterCredentialStore
import com.wifix.app.core.security.SecureTokenStore
import com.wifix.app.data.db.WiFiXDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val cache: CacheBreakdown = CacheBreakdown(),
    val isBusy: Boolean = false,
    val statusNotice: String? = null
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val cacheManager = CacheManager(application)
    private val relayStore = SecureTokenStore(application)
    private val routerStore = RouterCredentialStore(application)
    private val db = WiFiXDatabase.getInstance(application)

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        refreshCaches()
    }

    fun refreshCaches() {
        viewModelScope.launch {
            val info = cacheManager.inspectCaches()
            _uiState.update { it.copy(cache = info) }
        }
    }

    fun clearBrowserCache() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val freed = cacheManager.clearBrowserCache()
            val updated = cacheManager.inspectCaches()
            _uiState.update {
                it.copy(
                    isBusy = false,
                    cache = updated,
                    statusNotice = "Cleared browser cache (${NetworkMath.formatByteSize(freed)} freed)."
                )
            }
        }
    }

    fun clearAllAppCaches() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val freed = cacheManager.clearAllAppCaches()
            val updated = cacheManager.inspectCaches()
            _uiState.update {
                it.copy(
                    isBusy = false,
                    cache = updated,
                    statusNotice = "Cleared app and browser caches (${NetworkMath.formatByteSize(freed)} freed)."
                )
            }
        }
    }

    fun wipeSensitiveCredentialsAndBrowserData() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            relayStore.clearConfig()
            routerStore.clearCredentials()
            db.browserDao().clearAll()
            runCatching {
                val cm = CookieManager.getInstance()
                cm.removeAllCookies(null)
                cm.flush()
                WebStorage.getInstance().deleteAllData()
            }
            cacheManager.clearAllAppCaches()
            val updated = cacheManager.inspectCaches()
            _uiState.update {
                it.copy(
                    isBusy = false,
                    cache = updated,
                    statusNotice = "Wiped encrypted router/relay credentials, cookies, browser history, and caches."
                )
            }
        }
    }
}
