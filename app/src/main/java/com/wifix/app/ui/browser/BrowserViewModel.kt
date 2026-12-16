package com.wifix.app.ui.browser

import android.app.Application
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wifix.app.core.browser.AdBlockFilterEngine
import com.wifix.app.core.browser.BrowserUtils
import com.wifix.app.core.browser.InterceptedDownload
import com.wifix.app.core.browser.MaintainedFilterSource
import com.wifix.app.core.download.DownloadMath
import com.wifix.app.core.network.NetworkMath
import com.wifix.app.core.security.CacheManager
import com.wifix.app.data.db.BrowserHistoryEntity
import com.wifix.app.data.db.WiFiXDatabase
import com.wifix.app.data.prefs.BrowserPrefsStore
import com.wifix.app.data.prefs.BrowserSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class BrowserTabState(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New Tab",
    val url: String = "https://duckduckgo.com",
    val isPrivate: Boolean = false,
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val isSecureHttps: Boolean = true,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val blockedCount: Int = 0,
    val lastLoadDurationMs: Long? = null,
    val sslWarningHost: String? = null,
    val securityNotice: String? = null,
    val navigationRequestId: Long = 0L
)

data class BrowserUiState(
    val tabs: List<BrowserTabState> = listOf(BrowserTabState()),
    val activeTabId: String = "",
    val settings: BrowserSettings = BrowserSettings(),
    val history: List<BrowserHistoryEntity> = emptyList(),
    val totalBlockedSession: Int = 0,
    val activeFilterRuleCount: Int = 0,
    val browserCacheBytes: Long = 0L,
    val isUpdatingFilters: Boolean = false,
    val filterStatusMessage: String? = null,
    val pendingDownload: InterceptedDownload? = null,
    val toastMessage: String? = null
) {
    val activeTab: BrowserTabState
        get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
}

class BrowserViewModel(application: Application) : AndroidViewModel(application) {

    private val browserDao = WiFiXDatabase.getInstance(application).browserDao()
    private val prefsStore = BrowserPrefsStore(application)
    private val cacheManager = CacheManager(application)
    val filterEngine = AdBlockFilterEngine.getInstance(application)

    private val initialTab = BrowserTabState(
        title = "DuckDuckGo",
        url = "https://duckduckgo.com",
        isPrivate = false
    )

    private val _uiState = MutableStateFlow(
        BrowserUiState(
            tabs = listOf(initialTab),
            activeTabId = initialTab.id,
            activeFilterRuleCount = filterEngine.ruleCount()
        )
    )
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                prefsStore.settingsFlow,
                browserDao.observeHistory()
            ) { settings, history ->
                Pair(settings, history)
            }.collect { (settings, history) ->
                _uiState.update { state ->
                    state.copy(
                        settings = settings,
                        history = history,
                        activeFilterRuleCount = filterEngine.ruleCount()
                    )
                }
            }
        }
        refreshCacheSize()
    }

    fun refreshCacheSize() {
        viewModelScope.launch {
            val info = cacheManager.inspectCaches()
            _uiState.update { it.copy(browserCacheBytes = info.webViewCacheBytes) }
        }
    }

    fun navigateActiveTab(rawInput: String) {
        val state = _uiState.value
        val resolvedUrl = BrowserUtils.resolveNavigationInput(
            rawInput = rawInput,
            searchEngine = state.settings.searchEngine,
            httpsOnlyMode = state.settings.httpsOnlyMode
        )
        val tabId = state.activeTab.id
        _uiState.update { cur ->
            cur.copy(
                tabs = cur.tabs.map { tab ->
                    if (tab.id == tabId) {
                        tab.copy(
                            url = resolvedUrl,
                            isSecureHttps = BrowserUtils.isSecureHttps(resolvedUrl),
                            sslWarningHost = null,
                            securityNotice = null,
                            navigationRequestId = tab.navigationRequestId + 1L
                        )
                    } else tab
                }
            )
        }
    }

    fun openNewTab(isPrivate: Boolean, initialUrl: String? = null) {
        val home = initialUrl ?: _uiState.value.settings.searchEngine.homeUrl
        val tab = BrowserTabState(
            title = if (isPrivate) "Private Tab" else (BrowserUtils.extractHost(home) ?: _uiState.value.settings.searchEngine.displayName),
            url = home,
            isPrivate = isPrivate,
            isSecureHttps = BrowserUtils.isSecureHttps(home),
            navigationRequestId = 1L
        )
        _uiState.update { state ->
            state.copy(
                tabs = state.tabs + tab,
                activeTabId = tab.id,
                toastMessage = if (isPrivate) "Opened Private Tab (history & cookies isolated)" else null
            )
        }
    }

    fun selectTab(tabId: String) {
        if (_uiState.value.tabs.none { it.id == tabId }) return
        _uiState.update { it.copy(activeTabId = tabId) }
    }

    fun closeTab(tabId: String): Boolean {
        val state = _uiState.value
        val closingTab = state.tabs.firstOrNull { it.id == tabId } ?: return false
        val remaining = state.tabs.filterNot { it.id == tabId }
        val remainingPrivateCount = remaining.count { it.isPrivate }

        if (closingTab.isPrivate && remainingPrivateCount == 0) {
            clearCookiesAndSiteStorage()
            clearBrowserCache()
        }

        if (remaining.isEmpty()) {
            val fresh = BrowserTabState(
                title = state.settings.searchEngine.displayName,
                url = state.settings.searchEngine.homeUrl,
                isPrivate = false,
                navigationRequestId = 1L
            )
            _uiState.update {
                it.copy(tabs = listOf(fresh), activeTabId = fresh.id)
            }
        } else {
            val nextActive = if (state.activeTabId == tabId) remaining.last().id else state.activeTabId
            _uiState.update {
                it.copy(tabs = remaining, activeTabId = nextActive)
            }
        }
        return true
    }

    fun onPageStarted(tabId: String, url: String) {
        _uiState.update { state ->
            state.copy(
                tabs = state.tabs.map { tab ->
                    if (tab.id == tabId) {
                        tab.copy(
                            url = url,
                            isLoading = true,
                            progress = 10,
                            isSecureHttps = BrowserUtils.isSecureHttps(url),
                            blockedCount = 0,
                            sslWarningHost = null,
                            securityNotice = null
                        )
                    } else tab
                }
            )
        }
    }

    fun onProgressChanged(tabId: String, progress: Int, title: String?, canGoBack: Boolean, canGoForward: Boolean) {
        val existing = _uiState.value.tabs.firstOrNull { it.id == tabId } ?: return
        // Avoid noisy recompositions for tiny 1-2% increments during fast page loads
        val significantProgress = progress == 100 || kotlin.math.abs(progress - existing.progress) >= 12
        val titleChanged = !title.isNullOrBlank() && title != existing.title
        val navChanged = canGoBack != existing.canGoBack || canGoForward != existing.canGoForward
        if (!significantProgress && !titleChanged && !navChanged) return

        _uiState.update { state ->
            state.copy(
                tabs = state.tabs.map { tab ->
                    if (tab.id == tabId) {
                        tab.copy(
                            progress = progress.coerceIn(0, 100),
                            isLoading = progress < 100,
                            title = title?.takeIf { it.isNotBlank() } ?: tab.title,
                            canGoBack = canGoBack,
                            canGoForward = canGoForward
                        )
                    } else tab
                }
            )
        }
    }

    fun onPageFinished(
        tabId: String,
        url: String,
        title: String?,
        loadDurationMs: Long?,
        canGoBack: Boolean,
        canGoForward: Boolean,
        blockedOnPage: Int
    ) {
        val currentTab = _uiState.value.tabs.firstOrNull { it.id == tabId }
        val cleanTitle = title?.takeIf { it.isNotBlank() } ?: BrowserUtils.extractHost(url) ?: url
        val deltaBlocked = (blockedOnPage - (currentTab?.blockedCount ?: 0)).coerceAtLeast(0)

        _uiState.update { state ->
            state.copy(
                totalBlockedSession = state.totalBlockedSession + deltaBlocked,
                tabs = state.tabs.map { tab ->
                    if (tab.id == tabId) {
                        tab.copy(
                            url = url,
                            title = cleanTitle,
                            isLoading = false,
                            progress = 100,
                            isSecureHttps = BrowserUtils.isSecureHttps(url),
                            blockedCount = blockedOnPage,
                            lastLoadDurationMs = loadDurationMs,
                            canGoBack = canGoBack,
                            canGoForward = canGoForward
                        )
                    } else tab
                }
            )
        }

        val settings = _uiState.value.settings
        if (currentTab != null && !currentTab.isPrivate && settings.saveHistory && url.startsWith("https://")) {
            viewModelScope.launch {
                browserDao.insert(
                    BrowserHistoryEntity(
                        url = url,
                        title = cleanTitle,
                        visitedAtMs = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun flushTrackerCount(tabId: String, blockedOnPage: Int) {
        val currentTab = _uiState.value.tabs.firstOrNull { it.id == tabId } ?: return
        val delta = (blockedOnPage - currentTab.blockedCount).coerceAtLeast(0)
        if (delta == 0) return
        _uiState.update { state ->
            state.copy(
                totalBlockedSession = state.totalBlockedSession + delta,
                tabs = state.tabs.map { tab ->
                    if (tab.id == tabId) tab.copy(blockedCount = blockedOnPage) else tab
                }
            )
        }
    }

    fun onSslErrorBlocked(tabId: String, failingHost: String, isLocalLan: Boolean) {
        _uiState.update { state ->
            state.copy(
                tabs = state.tabs.map { tab ->
                    if (tab.id == tabId) {
                        tab.copy(
                            isLoading = false,
                            isSecureHttps = false,
                            sslWarningHost = failingHost,
                            securityNotice = if (isLocalLan) {
                                "Local router ($failingHost) uses a self-signed certificate. Connection was cancelled."
                            } else {
                                "TLS certificate verification failed for $failingHost. Connection blocked for safety."
                            }
                        )
                    } else tab
                }
            )
        }
    }

    fun onLocalRouterSslApproved(tabId: String, host: String) {
        _uiState.update { state ->
            state.copy(
                tabs = state.tabs.map { tab ->
                    if (tab.id == tabId) {
                        tab.copy(
                            sslWarningHost = null,
                            securityNotice = null
                        )
                    } else tab
                },
                toastMessage = "Approved local router self-signed certificate for $host (this session only)."
            )
        }
    }

    fun onCleartextBlocked(tabId: String, blockedUrl: String) {
        _uiState.update { state ->
            state.copy(
                tabs = state.tabs.map { tab ->
                    if (tab.id == tabId) {
                        tab.copy(
                            isLoading = false,
                            securityNotice = "Upgraded insecure HTTP navigation ($blockedUrl) under HTTPS-Only policy."
                        )
                    } else tab
                }
            )
        }
    }

    fun onDownloadDetected(
        url: String,
        contentDisposition: String?,
        mimeType: String?,
        contentLength: Long,
        sourceTab: BrowserTabState
    ) {
        val rawName = DownloadMath.extractFileNameFromContentDisposition(contentDisposition)
        val fileName = DownloadMath.sanitizeFileName(rawName, url)
        val intercepted = BrowserUtils.classifyInterceptedDownload(
            url = url,
            suggestedFileName = fileName,
            mimeType = mimeType,
            contentLength = contentLength,
            sourcePageUrl = sourceTab.url,
            isPrivateTab = sourceTab.isPrivate
        )
        _uiState.update { it.copy(pendingDownload = intercepted) }
    }

    fun dismissPendingDownload() {
        _uiState.update { it.copy(pendingDownload = null) }
    }

    fun updateSettings(settings: BrowserSettings) {
        viewModelScope.launch {
            prefsStore.updateSettings(settings)
        }
    }

    fun updateFilterList(source: MaintainedFilterSource) {
        if (_uiState.value.isUpdatingFilters) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isUpdatingFilters = true,
                    filterStatusMessage = "Downloading ${source.name}..."
                )
            }
            val result = filterEngine.updateFromSource(source)
            if (result.success) {
                prefsStore.recordFilterListUpdate(result.sourceName, System.currentTimeMillis())
            }
            _uiState.update {
                it.copy(
                    isUpdatingFilters = false,
                    activeFilterRuleCount = result.ruleCount,
                    filterStatusMessage = result.message
                )
            }
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch { browserDao.deleteById(id) }
    }

    fun clearHistory() {
        viewModelScope.launch {
            browserDao.clearAll()
            _uiState.update { it.copy(toastMessage = "Browsing history cleared.") }
        }
    }

    fun clearBrowserCache() {
        viewModelScope.launch {
            val freed = cacheManager.clearBrowserCache()
            val updated = cacheManager.inspectCaches()
            _uiState.update {
                it.copy(
                    browserCacheBytes = updated.webViewCacheBytes,
                    toastMessage = "Browser cache cleared (${NetworkMath.formatByteSize(freed)} freed)."
                )
            }
        }
    }

    fun clearCookiesAndSiteStorage() {
        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
            WebStorage.getInstance().deleteAllData()
        }
        _uiState.update { it.copy(toastMessage = "Cookies and site storage cleared.") }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }
}
