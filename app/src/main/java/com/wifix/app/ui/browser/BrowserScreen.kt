package com.wifix.app.ui.browser

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wifix.app.core.browser.AdBlockFilterEngine
import com.wifix.app.core.browser.BrowserUtils
import com.wifix.app.core.browser.InterceptedDownload
import com.wifix.app.core.browser.MaintainedFilterSource
import com.wifix.app.core.browser.MaintainedFilterSources
import com.wifix.app.core.network.NetworkMath
import com.wifix.app.core.router.RouterProtocolUtils
import com.wifix.app.data.db.BrowserHistoryEntity
import com.wifix.app.data.db.DownloadConnectionPolicy
import com.wifix.app.data.prefs.BrowserSearchEngine
import com.wifix.app.data.prefs.BrowserSettings
import com.wifix.app.ui.dashboard.DashboardUiState
import com.wifix.app.ui.theme.WiFiXColors
import kotlinx.coroutines.flow.StateFlow
import java.io.ByteArrayInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

private data class LocalRouterSslPrompt(
    val tabId: String,
    val host: String,
    val issuer: String,
    val handler: SslErrorHandler
)

/**
 * Isolated telemetry strip so 1-second traffic updates ONLY recompose this tiny Text row
 * and NEVER trigger a recomposition of the WebView, omnibox, or tab list.
 */
@Composable
private fun BrowserTelemetryStrip(
    dashboardStateFlow: StateFlow<DashboardUiState>,
    lastLoadDurationMs: Long?,
    adBlockEnabled: Boolean,
    blockedCount: Int,
    onOpenSettings: () -> Unit
) {
    val dash by dashboardStateFlow.collectAsStateWithLifecycle()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val transport = dash.snapshot.activeTransport.displayLabel
        val liveMbps = dash.traffic.downloadMbps
        val pingText = dash.latency.averageRttMs?.let { String.format(Locale.US, "%.0fms", it) } ?: "--"
        val loadText = lastLoadDurationMs?.let { " | ${it}ms" } ?: ""
        Text(
            text = "$transport | ${String.format(Locale.US, "%.1f", liveMbps)} Mbps | $pingText$loadText",
            color = WiFiXColors.TextSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable(onClick = onOpenSettings)
        ) {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = null,
                tint = if (adBlockEnabled) WiFiXColors.StatusGood else WiFiXColors.TextMuted,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (adBlockEnabled) "$blockedCount blocked" else "Shield Off",
                color = if (adBlockEnabled) WiFiXColors.StatusGood else WiFiXColors.TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    state: BrowserUiState,
    dashboardStateFlow: StateFlow<DashboardUiState>,
    filterEngine: AdBlockFilterEngine,
    onNavigate: (String) -> Unit,
    onOpenNewTab: (isPrivate: Boolean, initialUrl: String?) -> Unit,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onPageStarted: (String, String) -> Unit,
    onProgressChanged: (String, Int, String?, Boolean, Boolean) -> Unit,
    onPageFinished: (String, String, String?, Long?, Boolean, Boolean, Int) -> Unit,
    onFlushTrackerCount: (String, Int) -> Unit,
    onSslErrorBlocked: (String, String, Boolean) -> Unit,
    onLocalRouterSslApproved: (String, String) -> Unit,
    onCleartextBlocked: (String, String) -> Unit,
    onDownloadDetected: (String, String?, String?, Long, BrowserTabState) -> Unit,
    onDismissPendingDownload: () -> Unit,
    onAccelerateDownload: (
        url: String,
        fileName: String?,
        threads: Int,
        policy: String
    ) -> Unit,
    onUpdateSettings: (BrowserSettings) -> Unit,
    onUpdateFilterList: (MaintainedFilterSource) -> Unit,
    onDeleteHistoryItem: (Long) -> Unit,
    onClearHistory: () -> Unit,
    onClearCache: () -> Unit,
    onRefreshCacheSize: () -> Unit,
    onClearCookies: () -> Unit,
    onClearToast: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeTab = state.activeTab
    val focusManager = LocalFocusManager.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var addressInput by remember(activeTab.id, activeTab.url) { mutableStateOf(activeTab.url) }
    var showTabsDialog by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var pendingLocalSsl by remember { mutableStateOf<LocalRouterSslPrompt?>(null) }

    // Approved RFC 1918 local router hosts for this session ONLY (never public internet)
    val approvedLocalSslHosts = remember { ConcurrentHashMap.newKeySet<String>() }

    // Keep at most 2 warm WebView instances in RAM to eliminate lag & memory bloat
    val webViews = remember { mutableStateMapOf<String, WebView>() }
    val lruTabOrder = remember { mutableStateListOf<String>() }
    val loadStartTimes = remember { ConcurrentHashMap<String, Long>() }
    val perTabBlockedCounters = remember { ConcurrentHashMap<String, AtomicInteger>() }
    val lastHandledNavReq = remember { mutableStateMapOf<String, Long>() }

    val latestSettings by rememberUpdatedState(state.settings)
    val latestTabs by rememberUpdatedState(state.tabs)

    fun destroyWebViewSafely(tabId: String) {
        webViews.remove(tabId)?.let { wv ->
            runCatching {
                wv.onPause()
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.removeAllViews()
                wv.destroy()
            }
        }
        lruTabOrder.remove(tabId)
        loadStartTimes.remove(tabId)
        perTabBlockedCounters.remove(tabId)
        lastHandledNavReq.remove(tabId)
    }

    // Pause background WebViews, resume active WebView, and enforce LRU max 2 warm tabs in RAM
    LaunchedEffect(activeTab.id, state.tabs.map { it.id }) {
        val aliveIds = state.tabs.map { it.id }.toSet()
        webViews.keys.filterNot { it in aliveIds }.forEach { destroyWebViewSafely(it) }

        lruTabOrder.remove(activeTab.id)
        lruTabOrder.add(activeTab.id)

        // Pause inactive tabs immediately to cut CPU/JS lag
        webViews.forEach { (id, wv) ->
            if (id == activeTab.id) {
                runCatching { wv.onResume() }
            } else {
                runCatching { wv.onPause() }
            }
        }

        // Evict oldest background WebViews beyond 2 warm tabs (tab URL stays in BrowserTabState)
        while (lruTabOrder.size > 2) {
            val oldest = lruTabOrder.firstOrNull() ?: break
            if (oldest != activeTab.id) {
                destroyWebViewSafely(oldest)
            } else {
                break
            }
        }
    }

    // Apply live WebSettings / Cookie policy changes to open WebViews
    LaunchedEffect(
        state.settings.javascriptEnabled,
        state.settings.acceptCookies,
        state.settings.blockThirdPartyCookies,
        activeTab.id,
        activeTab.isPrivate
    ) {
        val cm = CookieManager.getInstance()
        webViews.forEach { (tabId, wv) ->
            val tab = latestTabs.firstOrNull { it.id == tabId }
            val isPriv = tab?.isPrivate == true
            wv.settings.javaScriptEnabled = latestSettings.javascriptEnabled
            wv.settings.cacheMode = if (isPriv) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            cm.setAcceptCookie(!isPriv && latestSettings.acceptCookies)
            cm.setAcceptThirdPartyCookies(
                wv,
                !isPriv && latestSettings.acceptCookies && !latestSettings.blockThirdPartyCookies
            )
        }
    }

    // Trigger WebView navigation when ViewModel increments navigationRequestId
    LaunchedEffect(activeTab.id, activeTab.navigationRequestId) {
        val wv = webViews[activeTab.id]
        val prevReq = lastHandledNavReq[activeTab.id] ?: -1L
        if (wv != null && activeTab.navigationRequestId != prevReq) {
            lastHandledNavReq[activeTab.id] = activeTab.navigationRequestId
            if (wv.url != activeTab.url) {
                wv.loadUrl(activeTab.url)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingLocalSsl?.handler?.cancel()
            pendingLocalSsl = null
            webViews.keys.toList().forEach { destroyWebViewSafely(it) }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        // 1. Glass Omnibox + Tab Counter
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    if (activeTab.isPrivate) {
                        WiFiXColors.AccentViolet.copy(alpha = 0.22f)
                    } else {
                        Color.White.copy(alpha = 0.08f)
                    }
                )
                .border(
                    width = 1.dp,
                    color = if (activeTab.isPrivate) {
                        WiFiXColors.AccentViolet.copy(alpha = 0.55f)
                    } else {
                        Color.White.copy(alpha = 0.16f)
                    },
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = when {
                    activeTab.sslWarningHost != null -> Icons.Rounded.WarningAmber
                    activeTab.isPrivate -> Icons.Rounded.VisibilityOff
                    activeTab.isSecureHttps -> Icons.Rounded.Lock
                    else -> Icons.Rounded.WarningAmber
                },
                contentDescription = null,
                tint = when {
                    activeTab.sslWarningHost != null -> WiFiXColors.StatusError
                    activeTab.isPrivate -> WiFiXColors.AccentViolet
                    activeTab.isSecureHttps -> WiFiXColors.StatusGood
                    else -> WiFiXColors.StatusWarn
                },
                modifier = Modifier.size(17.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))

            BasicTextField(
                value = addressInput,
                onValueChange = { addressInput = it },
                singleLine = true,
                textStyle = TextStyle(
                    color = WiFiXColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Normal
                ),
                cursorBrush = SolidColor(WiFiXColors.AccentBlue),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(
                    onGo = {
                        focusManager.clearFocus()
                        onNavigate(addressInput)
                    }
                ),
                modifier = Modifier.weight(1f)
            )

            IconButton(
                onClick = {
                    val wv = webViews[activeTab.id]
                    if (activeTab.isLoading) wv?.stopLoading() else wv?.reload()
                },
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = if (activeTab.isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                    contentDescription = "Reload or Stop",
                    tint = WiFiXColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.10f))
                    .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                    .clickable { showTabsDialog = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${state.tabs.size}",
                    color = WiFiXColors.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // 2. Isolated Telemetry Strip (1Hz updates stay strictly inside this Composable)
        BrowserTelemetryStrip(
            dashboardStateFlow = dashboardStateFlow,
            lastLoadDurationMs = activeTab.lastLoadDurationMs,
            adBlockEnabled = state.settings.adBlockEnabled,
            blockedCount = activeTab.blockedCount,
            onOpenSettings = {
                onRefreshCacheSize()
                showSettingsDialog = true
            }
        )

        activeTab.securityNotice?.let { notice ->
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(WiFiXColors.StatusError.copy(alpha = 0.18f))
                    .border(1.dp, WiFiXColors.StatusError.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Security,
                    contentDescription = null,
                    tint = WiFiXColors.StatusError,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = notice,
                    color = WiFiXColors.TextPrimary,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        state.toastMessage?.let { msg ->
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(WiFiXColors.AccentBlue.copy(alpha = 0.18f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = msg, color = WiFiXColors.TextPrimary, fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text(
                    text = "Dismiss",
                    color = WiFiXColors.AccentBlueSoft,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable(onClick = onClearToast)
                )
            }
        }

        if (activeTab.isLoading) {
            Spacer(modifier = Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { (activeTab.progress / 100f).coerceIn(0.05f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(50)),
                color = if (activeTab.isPrivate) WiFiXColors.AccentViolet else WiFiXColors.AccentBlue,
                trackColor = Color.White.copy(alpha = 0.08f)
            )
        } else {
            Spacer(modifier = Modifier.height(6.dp))
        }

        // 3. Hardware-Accelerated WebView Viewport
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
        ) {
            androidx.compose.runtime.key(activeTab.id) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val existing = webViews[activeTab.id]
                        if (existing != null) {
                            (existing.parent as? ViewGroup)?.removeView(existing)
                            existing.onResume()
                            existing
                        } else {
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                setLayerType(View.LAYER_TYPE_HARDWARE, null)
                                overScrollMode = View.OVER_SCROLL_NEVER

                                settings.javaScriptEnabled = latestSettings.javascriptEnabled
                                settings.domStorageEnabled = true
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.setGeolocationEnabled(false)
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                settings.cacheMode = if (activeTab.isPrivate) {
                                    WebSettings.LOAD_NO_CACHE
                                } else {
                                    WebSettings.LOAD_DEFAULT
                                }
                                settings.setSupportMultipleWindows(false)

                                val cm = CookieManager.getInstance()
                                cm.setAcceptCookie(!activeTab.isPrivate && latestSettings.acceptCookies)
                                cm.setAcceptThirdPartyCookies(
                                    this,
                                    !activeTab.isPrivate &&
                                        latestSettings.acceptCookies &&
                                        !latestSettings.blockThirdPartyCookies
                                )

                                val tabCounter = perTabBlockedCounters.computeIfAbsent(activeTab.id) { AtomicInteger(0) }

                                webViewClient = object : WebViewClient() {
                                    override fun shouldInterceptRequest(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): WebResourceResponse? {
                                        val reqUrl = request?.url?.toString() ?: return null
                                        if (request.isForMainFrame) return null
                                        if (!latestSettings.adBlockEnabled) return null

                                        val currentTab = latestTabs.firstOrNull { it.id == activeTab.id }
                                        if (filterEngine.shouldBlock(reqUrl, currentTab?.url)) {
                                            val newCount = tabCounter.incrementAndGet()
                                            // Batch UI updates every 3 blocked hits so ad-heavy pages stay silky smooth
                                            if (newCount == 1 || newCount % 3 == 0) {
                                                mainHandler.post {
                                                    onFlushTrackerCount(activeTab.id, newCount)
                                                }
                                            }
                                            return WebResourceResponse(
                                                "text/plain",
                                                "utf-8",
                                                204,
                                                "No Content",
                                                mapOf("X-WiFiX-Blocked" to "true"),
                                                ByteArrayInputStream(ByteArray(0))
                                            )
                                        }
                                        return null
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val targetUrl = request?.url?.toString() ?: return false
                                        val currentTab = latestTabs.firstOrNull { it.id == activeTab.id } ?: activeTab

                                        val targetHost = BrowserUtils.extractHost(targetUrl)
                                        val isLocalRouter = targetHost != null && RouterProtocolUtils.isLocalLanHost(targetHost)
                                        if (targetUrl.startsWith("http://", ignoreCase = true) &&
                                            latestSettings.httpsOnlyMode &&
                                            !isLocalRouter
                                        ) {
                                            val upgraded = "https://" + targetUrl.substring(7)
                                            onCleartextBlocked(activeTab.id, targetUrl)
                                            view?.loadUrl(upgraded)
                                            return true
                                        }

                                        if (BrowserUtils.isLikelyDownloadUrl(targetUrl)) {
                                            onDownloadDetected(targetUrl, null, null, -1L, currentTab)
                                            return true
                                        }

                                        if (!targetUrl.startsWith("https://", ignoreCase = true) &&
                                            !targetUrl.startsWith("http://", ignoreCase = true)
                                        ) {
                                            return true
                                        }
                                        return false
                                    }

                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        super.onPageStarted(view, url, favicon)
                                        val u = url ?: return
                                        loadStartTimes[activeTab.id] = System.currentTimeMillis()
                                        tabCounter.set(0)
                                        onPageStarted(activeTab.id, u)
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        val u = url ?: return
                                        val started = loadStartTimes[activeTab.id]
                                        val elapsed = started?.let { (System.currentTimeMillis() - it).coerceAtLeast(1L) }
                                        onPageFinished(
                                            activeTab.id,
                                            u,
                                            view?.title,
                                            elapsed,
                                            view?.canGoBack() == true,
                                            view?.canGoForward() == true,
                                            tabCounter.get()
                                        )
                                    }

                                    override fun onReceivedSslError(
                                        view: WebView?,
                                        handler: SslErrorHandler?,
                                        error: SslError?
                                    ) {
                                        if (handler == null) return
                                        val host = BrowserUtils.extractHost(error?.url) ?: "unknown host"
                                        val isLocalLan = RouterProtocolUtils.isLocalLanHost(host)

                                        // Public internet sites: ALWAYS strictly cancel invalid TLS certificates
                                        if (!isLocalLan) {
                                            handler.cancel()
                                            onSslErrorBlocked(activeTab.id, host, false)
                                            return
                                        }

                                        // Verified RFC 1918 local LAN router: proceed if already approved this session,
                                        // otherwise ask for explicit user consent in a clear certificate dialog.
                                        if (approvedLocalSslHosts.contains(host)) {
                                            handler.proceed()
                                            return
                                        }

                                        val issuer = error?.certificate?.issuedBy?.cName?.takeIf { it.isNotBlank() }
                                            ?: "Self-Signed Local Router Certificate"
                                        mainHandler.post {
                                            pendingLocalSsl?.handler?.cancel()
                                            pendingLocalSsl = LocalRouterSslPrompt(
                                                tabId = activeTab.id,
                                                host = host,
                                                issuer = issuer,
                                                handler = handler
                                            )
                                        }
                                    }
                                }

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        super.onProgressChanged(view, newProgress)
                                        onProgressChanged(
                                            activeTab.id,
                                            newProgress,
                                            view?.title,
                                            view?.canGoBack() == true,
                                            view?.canGoForward() == true
                                        )
                                    }
                                }

                                setDownloadListener { downloadUrl, _, contentDisposition, mimeType, contentLength ->
                                    val currentTab = latestTabs.firstOrNull { it.id == activeTab.id } ?: activeTab
                                    onDownloadDetected(
                                        downloadUrl,
                                        contentDisposition,
                                        mimeType,
                                        contentLength,
                                        currentTab
                                    )
                                }

                                webViews[activeTab.id] = this
                                lastHandledNavReq[activeTab.id] = activeTab.navigationRequestId
                                loadUrl(activeTab.url)
                            }
                        }
                    }
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // 4. Compact Browser Action Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.07f))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { webViews[activeTab.id]?.goBack() },
                enabled = activeTab.canGoBack,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = if (activeTab.canGoBack) WiFiXColors.TextPrimary else WiFiXColors.TextMuted,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = { webViews[activeTab.id]?.goForward() },
                enabled = activeTab.canGoForward,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowForward,
                    contentDescription = "Forward",
                    tint = if (activeTab.canGoForward) WiFiXColors.TextPrimary else WiFiXColors.TextMuted,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = { onNavigate(state.settings.searchEngine.homeUrl) },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Home,
                    contentDescription = "Home",
                    tint = WiFiXColors.TextPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = {
                    onDownloadDetected(activeTab.url, null, null, -1L, activeTab)
                },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = "Send Current URL to WiFiX Downloader",
                    tint = WiFiXColors.AccentBlueSoft,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = { onOpenNewTab(true, null) },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.VisibilityOff,
                    contentDescription = "New Private Tab",
                    tint = WiFiXColors.AccentViolet,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = { showHistoryDialog = true },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = "Browsing History",
                    tint = WiFiXColors.TextPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = {
                    onRefreshCacheSize()
                    showSettingsDialog = true
                },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Browser Privacy & Cache Settings",
                    tint = WiFiXColors.TextPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        Spacer(modifier = Modifier.navigationBarsPadding().height(92.dp))
    }

    // Explicit Consent Dialog for Local RFC 1918 Router Self-Signed HTTPS Certificates ONLY
    pendingLocalSsl?.let { sslPrompt ->
        AlertDialog(
            onDismissRequest = {
                sslPrompt.handler.cancel()
                onSslErrorBlocked(sslPrompt.tabId, sslPrompt.host, true)
                pendingLocalSsl = null
            },
            containerColor = WiFiXColors.SurfaceDeep,
            title = { Text("Local Router Self-Signed Certificate") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Your local LAN router (${sslPrompt.host}) uses a self-signed HTTPS certificate (Issuer: ${sslPrompt.issuer}).",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Public internet sites with invalid certificates are always blocked. Proceed only if you recognize ${sslPrompt.host} as your own router.",
                        color = WiFiXColors.StatusWarn,
                        fontSize = 12.sp
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        approvedLocalSslHosts.add(sslPrompt.host)
                        sslPrompt.handler.proceed()
                        onLocalRouterSslApproved(sslPrompt.tabId, sslPrompt.host)
                        pendingLocalSsl = null
                    }
                ) { Text("Proceed to Local Router") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        sslPrompt.handler.cancel()
                        onSslErrorBlocked(sslPrompt.tabId, sslPrompt.host, true)
                        pendingLocalSsl = null
                    }
                ) { Text("Cancel") }
            }
        )
    }

    if (showTabsDialog) {
        TabsManagerDialog(
            tabs = state.tabs,
            activeTabId = activeTab.id,
            onSelect = {
                onSelectTab(it)
                showTabsDialog = false
            },
            onClose = { onCloseTab(it) },
            onNewNormal = {
                onOpenNewTab(false, null)
                showTabsDialog = false
            },
            onNewPrivate = {
                onOpenNewTab(true, null)
                showTabsDialog = false
            },
            onDismiss = { showTabsDialog = false }
        )
    }

    if (showHistoryDialog) {
        HistoryDialog(
            history = state.history,
            onOpenUrl = { url ->
                showHistoryDialog = false
                onNavigate(url)
            },
            onDelete = onDeleteHistoryItem,
            onClearAll = onClearHistory,
            onDismiss = { showHistoryDialog = false }
        )
    }

    if (showSettingsDialog) {
        BrowserSettingsDialog(
            settings = state.settings,
            ruleCount = state.activeFilterRuleCount,
            totalBlockedSession = state.totalBlockedSession,
            browserCacheBytes = state.browserCacheBytes,
            isUpdatingFilters = state.isUpdatingFilters,
            filterStatusMessage = state.filterStatusMessage,
            onUpdateSettings = onUpdateSettings,
            onUpdateFilterList = onUpdateFilterList,
            onClearCache = {
                webViews.values.forEach { runCatching { it.clearCache(true) } }
                onClearCache()
            },
            onClearCookies = onClearCookies,
            onClearHistory = onClearHistory,
            onDismiss = { showSettingsDialog = false }
        )
    }

    state.pendingDownload?.let { intercepted ->
        InterceptedDownloadDialog(
            download = intercepted,
            onConfirm = { threads, policy ->
                onDismissPendingDownload()
                onAccelerateDownload(intercepted.url, intercepted.suggestedFileName, threads, policy)
            },
            onDismiss = onDismissPendingDownload
        )
    }
}

@Composable
private fun TabsManagerDialog(
    tabs: List<BrowserTabState>,
    activeTabId: String,
    onSelect: (String) -> Unit,
    onClose: (String) -> Unit,
    onNewNormal: () -> Unit,
    onNewPrivate: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WiFiXColors.SurfaceDeep,
        title = { Text("Tabs (${tabs.size})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Background tabs automatically pause and hibernate beyond 2 warm tabs to keep RAM and battery low.",
                    style = MaterialTheme.typography.labelMedium
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onNewNormal, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Tab", maxLines = 1)
                    }
                    OutlinedButton(onClick = onNewPrivate, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Private", maxLines = 1)
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(tabs, key = { it.id }) { tab ->
                        val selected = tab.id == activeTabId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    when {
                                        selected && tab.isPrivate -> WiFiXColors.AccentViolet.copy(alpha = 0.28f)
                                        selected -> WiFiXColors.AccentBlue.copy(alpha = 0.24f)
                                        else -> Color.White.copy(alpha = 0.05f)
                                    }
                                )
                                .clickable { onSelect(tab.id) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (tab.isPrivate) Icons.Rounded.VisibilityOff else Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = if (tab.isPrivate) WiFiXColors.AccentViolet else WiFiXColors.AccentBlueSoft,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tab.title,
                                    color = WiFiXColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = tab.url,
                                    color = WiFiXColors.TextMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { onClose(tab.id) }, modifier = Modifier.size(28.dp)) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Close Tab",
                                    tint = WiFiXColors.TextMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
private fun HistoryDialog(
    history: List<BrowserHistoryEntity>,
    onOpenUrl: (String) -> Unit,
    onDelete: (Long) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val formatter = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.US) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WiFiXColors.SurfaceDeep,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("History (${history.size})")
                if (history.isNotEmpty()) {
                    TextButton(onClick = onClearAll) { Text("Clear All") }
                }
            }
        },
        text = {
            if (history.isEmpty()) {
                Text(
                    text = "No saved browsing history. Private tabs never write to history.",
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(history, key = { it.id }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .clickable { onOpenUrl(item.url) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    color = WiFiXColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${formatter.format(Date(item.visitedAtMs))} | ${item.url}",
                                    color = WiFiXColors.TextMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { onDelete(item.id) }, modifier = Modifier.size(28.dp)) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Remove History Entry",
                                    tint = WiFiXColors.TextMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun BrowserSettingsDialog(
    settings: BrowserSettings,
    ruleCount: Int,
    totalBlockedSession: Int,
    browserCacheBytes: Long,
    isUpdatingFilters: Boolean,
    filterStatusMessage: String?,
    onUpdateSettings: (BrowserSettings) -> Unit,
    onUpdateFilterList: (MaintainedFilterSource) -> Unit,
    onClearCache: () -> Unit,
    onClearCookies: () -> Unit,
    onClearHistory: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WiFiXColors.SurfaceDeep,
        title = { Text("Browser Privacy & Cache") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(text = "Search Engine", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BrowserSearchEngine.entries.forEach { engine ->
                        FilterChipPill(
                            label = engine.displayName,
                            selected = settings.searchEngine == engine,
                            onClick = { onUpdateSettings(settings.copy(searchEngine = engine)) }
                        )
                    }
                }

                SettingSwitchRow(
                    label = "Ad & Tracker Blocker ($ruleCount domains)",
                    checked = settings.adBlockEnabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(adBlockEnabled = it)) }
                )
                Text(
                    text = "Source: ${settings.filterSourceName} | Blocked: $totalBlockedSession | Cache: ${NetworkMath.formatByteSize(browserCacheBytes)}",
                    style = MaterialTheme.typography.labelMedium
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MaintainedFilterSources.defaults.forEach { src ->
                        OutlinedButton(
                            onClick = { onUpdateFilterList(src) },
                            enabled = !isUpdatingFilters,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (isUpdatingFilters) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Text(src.name.substringBefore(" "), maxLines = 1, fontSize = 11.sp)
                            }
                        }
                    }
                }
                filterStatusMessage?.let { msg ->
                    Text(text = msg, color = WiFiXColors.AccentBlueSoft, fontSize = 11.sp)
                }

                SettingSwitchRow(
                    label = "HTTPS-Only Mode (Public Sites)",
                    checked = settings.httpsOnlyMode,
                    onCheckedChange = { onUpdateSettings(settings.copy(httpsOnlyMode = it)) }
                )
                SettingSwitchRow(
                    label = "Allow First-Party Cookies",
                    checked = settings.acceptCookies,
                    onCheckedChange = { onUpdateSettings(settings.copy(acceptCookies = it)) }
                )
                SettingSwitchRow(
                    label = "Block Third-Party Cookies",
                    checked = settings.blockThirdPartyCookies,
                    onCheckedChange = { onUpdateSettings(settings.copy(blockThirdPartyCookies = it)) }
                )
                SettingSwitchRow(
                    label = "Enable JavaScript",
                    checked = settings.javascriptEnabled,
                    onCheckedChange = { onUpdateSettings(settings.copy(javascriptEnabled = it)) }
                )
                SettingSwitchRow(
                    label = "Save Normal Browsing History",
                    checked = settings.saveHistory,
                    onCheckedChange = { onUpdateSettings(settings.copy(saveHistory = it)) }
                )

                OutlinedButton(onClick = onClearCache, modifier = Modifier.fillMaxWidth()) {
                    Text("Clear WebView Cache (${NetworkMath.formatByteSize(browserCacheBytes)})", maxLines = 1, fontSize = 12.sp)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onClearCookies, modifier = Modifier.weight(1f)) {
                        Text("Clear Cookies", maxLines = 1, fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = onClearHistory, modifier = Modifier.weight(1f)) {
                        Text("Clear History", maxLines = 1, fontSize = 11.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
private fun InterceptedDownloadDialog(
    download: InterceptedDownload,
    onConfirm: (threads: Int, policy: String) -> Unit,
    onDismiss: () -> Unit
) {
    var threads by remember { mutableIntStateOf(4) }
    var policy by remember { mutableStateOf(DownloadConnectionPolicy.AUTO) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WiFiXColors.SurfaceDeep,
        title = { Text("Download Link Detected") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = download.suggestedFileName,
                    color = WiFiXColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                Text(
                    text = download.url,
                    color = WiFiXColors.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val sizeLabel = if (download.contentLength > 0L) {
                    NetworkMath.formatByteSize(download.contentLength)
                } else {
                    "Size probed on start"
                }
                Text(
                    text = "Size: $sizeLabel | MIME: ${download.mimeType ?: "auto-detect"}",
                    color = WiFiXColors.TextSecondary,
                    fontSize = 12.sp
                )

                if (download.canUseMultiThreadHttp) {
                    Text(text = "Parallel Threads", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 4, 6, 8).forEach { count ->
                            FilterChipPill(
                                label = "${count}x",
                                selected = threads == count,
                                onClick = { threads = count }
                            )
                        }
                    }

                    Text(text = "Connection Mode", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            DownloadConnectionPolicy.AUTO to "Auto",
                            DownloadConnectionPolicy.BONDED_WIFI_MOBILE to "Wi-Fi + Mobile",
                            DownloadConnectionPolicy.WIFI_ONLY to "Wi-Fi Only",
                            DownloadConnectionPolicy.MOBILE_DATA to "Mobile"
                        ).forEach { (key, label) ->
                            FilterChipPill(
                                label = label,
                                selected = policy == key,
                                onClick = { policy = key }
                            )
                        }
                    }
                }

                Text(
                    text = download.limitationNote,
                    color = WiFiXColors.StatusWarn,
                    fontSize = 11.sp
                )
            }
        },
        confirmButton = {
            if (download.canUseMultiThreadHttp) {
                TextButton(onClick = { onConfirm(threads, policy) }) {
                    Text("Accelerate in WiFiX")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun SettingSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun FilterChipPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(50)
    Text(
        text = label,
        color = if (selected) Color.White else WiFiXColors.TextSecondary,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) WiFiXColors.AccentBlue.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.06f))
            .border(
                width = 1.dp,
                color = if (selected) WiFiXColors.AccentBlue else Color.White.copy(alpha = 0.14f),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}
