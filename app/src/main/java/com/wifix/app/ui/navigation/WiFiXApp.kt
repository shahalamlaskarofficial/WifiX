package com.wifix.app.ui.navigation

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.wifix.app.BuildConfig
import com.wifix.app.core.security.AppMetadata
import com.wifix.app.core.automation.OptimisationProfile
import com.wifix.app.core.doctor.DoctorActionType
import com.wifix.app.core.doctor.NetworkDoctorInput
import com.wifix.app.data.db.DownloadConnectionPolicy
import com.wifix.app.ui.bonding.BondingScreen
import com.wifix.app.ui.bonding.BondingViewModel
import com.wifix.app.ui.browser.BrowserScreen
import com.wifix.app.ui.browser.BrowserViewModel
import com.wifix.app.ui.components.FloatingGlassNavBar
import com.wifix.app.ui.components.FloatingNavItem
import com.wifix.app.ui.components.WiFiXBackdrop
import com.wifix.app.ui.dashboard.DashboardScreen
import com.wifix.app.ui.dashboard.DashboardViewModel
import com.wifix.app.ui.doctor.DoctorScreen
import com.wifix.app.ui.doctor.DoctorViewModel
import com.wifix.app.ui.downloads.DownloadsScreen
import com.wifix.app.ui.downloads.DownloadsViewModel
import com.wifix.app.ui.router.RouterScreen
import com.wifix.app.ui.router.RouterViewModel
import com.wifix.app.ui.settings.SettingsScreen
import com.wifix.app.ui.settings.SettingsViewModel
import com.wifix.app.ui.speedtest.SpeedTestScreen
import com.wifix.app.ui.speedtest.SpeedTestViewModel
import com.wifix.app.ui.theme.WiFiXColors
import com.wifix.app.ui.wifi.WifiOptScreen
import com.wifix.app.ui.wifi.WifiOptViewModel
import kotlinx.coroutines.launch

enum class WiFiXDestination(
    val route: String,
    val label: String,
    val shortLabel: String,
    val icon: ImageVector
) {
    DASHBOARD("dashboard", "Home Dashboard", "Home", Icons.Rounded.Dashboard),
    SPEED_TEST("speed_test", "Speed Test", "Speed", Icons.Rounded.Speed),
    DOWNLOADS("downloads", "Downloads", "Downloads", Icons.Rounded.Download),
    BROWSER("browser", "Private Browser", "Browser", Icons.Rounded.Public),
    WIFI_OPT("wifi_opt", "Wi-Fi Optimisation", "Wi-Fi", Icons.Rounded.Wifi),
    BONDING("bonding", "Network Bonding", "Bonding", Icons.Rounded.Hub),
    ROUTER("router", "Router Manager", "Router", Icons.Rounded.Router),
    AI_DOCTOR("ai_doctor", "AI Network Doctor", "Doctor", Icons.Rounded.AutoAwesome),
    SETTINGS("settings", "Settings", "Settings", Icons.Rounded.Settings)
}

private val FloatingDockItems = listOf(
    WiFiXDestination.DASHBOARD,
    WiFiXDestination.SPEED_TEST,
    WiFiXDestination.DOWNLOADS,
    WiFiXDestination.WIFI_OPT,
    WiFiXDestination.AI_DOCTOR
).map { FloatingNavItem(route = it.route, label = it.shortLabel, icon = it.icon) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WiFiXApp(
    dashboardViewModel: DashboardViewModel,
    speedTestViewModel: SpeedTestViewModel,
    downloadsViewModel: DownloadsViewModel,
    bondingViewModel: BondingViewModel,
    browserViewModel: BrowserViewModel,
    wifiOptViewModel: WifiOptViewModel,
    routerViewModel: RouterViewModel,
    doctorViewModel: DoctorViewModel,
    settingsViewModel: SettingsViewModel,
    onRequestPermissions: () -> Unit,
    onRequestStartBondingVpn: () -> Unit
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: WiFiXDestination.DASHBOARD.route

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(WiFiXDestination.DASHBOARD.route) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = WiFiXColors.SurfaceDeep,
                drawerContentColor = WiFiXColors.TextPrimary
            ) {
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = "WiFiX Suite",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
                Text(
                    text = "v${BuildConfig.VERSION_NAME} • by ${AppMetadata.DEVELOPER_NAME}",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                WiFiXDestination.entries.forEach { dest ->
                    NavigationDrawerItem(
                        label = { Text(dest.label) },
                        icon = { Icon(dest.icon, contentDescription = null) },
                        selected = currentRoute == dest.route,
                        onClick = {
                            navigateTo(dest.route)
                            scope.launch { drawerState.close() }
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = WiFiXColors.AccentBlue.copy(alpha = 0.2f),
                            unselectedContainerColor = Color.Transparent,
                            selectedTextColor = WiFiXColors.TextPrimary,
                            unselectedTextColor = WiFiXColors.TextSecondary,
                            selectedIconColor = WiFiXColors.AccentBlueSoft,
                            unselectedIconColor = WiFiXColors.TextMuted
                        ),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                    )
                }
            }
        }
    ) {
        WiFiXBackdrop {
            Box(modifier = Modifier.fillMaxSize()) {
                Scaffold(
                    containerColor = Color.Transparent,
                    topBar = {
                        TopAppBar(
                            title = {
                                val activeDest = WiFiXDestination.entries.firstOrNull {
                                    it.route == currentRoute
                                } ?: WiFiXDestination.DASHBOARD
                                Text(text = activeDest.label, style = MaterialTheme.typography.titleMedium)
                            },
                            navigationIcon = {
                                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Menu,
                                        contentDescription = "Open Navigation",
                                        tint = WiFiXColors.TextPrimary
                                    )
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = Color.Transparent
                            )
                        )
                    }
                ) { innerPadding ->
                    // Each composable collects ONLY the state it needs — stops 1Hz traffic recompositions from lagging Browser/Router/Settings
                    NavHost(
                        navController = navController,
                        startDestination = WiFiXDestination.DASHBOARD.route,
                        modifier = Modifier.padding(top = innerPadding.calculateTopPadding())
                    ) {
                        composable(WiFiXDestination.DASHBOARD.route) {
                            val dashboardState by dashboardViewModel.uiState.collectAsStateWithLifecycle()
                            DashboardScreen(
                                state = dashboardState,
                                onRunLatencyProbe = { dashboardViewModel.runLatencyProbe() },
                                onRequestPermissions = onRequestPermissions
                            )
                        }

                        composable(WiFiXDestination.SPEED_TEST.route) {
                            val speedTestState by speedTestViewModel.uiState.collectAsStateWithLifecycle()
                            val dashboardState by dashboardViewModel.uiState.collectAsStateWithLifecycle()
                            SpeedTestScreen(
                                state = speedTestState,
                                networkSnapshot = dashboardState.snapshot,
                                onSelectServer = { speedTestViewModel.selectBuiltInServer(it) },
                                onSelectCustomServer = { speedTestViewModel.enableCustomServer() },
                                onUpdateCustomUrl = { speedTestViewModel.updateCustomUrl(it) },
                                onStartTest = { speedTestViewModel.startTest(dashboardViewModel.uiState.value.snapshot) },
                                onStopTest = { speedTestViewModel.stopTest() },
                                onSaveIspPlan = { name, dl, ul -> speedTestViewModel.saveIspPlan(name, dl, ul) },
                                onClearHistory = { speedTestViewModel.clearHistory() },
                                onBuildReportText = { speedTestViewModel.buildComplaintReportText() },
                                onBuildCsvText = { speedTestViewModel.buildCsvText() }
                            )
                        }

                        composable(WiFiXDestination.DOWNLOADS.route) {
                            val downloadsState by downloadsViewModel.uiState.collectAsStateWithLifecycle()
                            DownloadsScreen(
                                state = downloadsState,
                                downloadFolderPath = downloadsViewModel.currentDownloadFolderPath(),
                                onSelectCategory = { downloadsViewModel.selectCategory(it) },
                                onRequestDownload = { url, name, threads, policy, sha, delay ->
                                    downloadsViewModel.requestNewDownload(url, name, threads, policy, sha, delay)
                                },
                                onPause = { downloadsViewModel.pauseDownload(it) },
                                onResume = { downloadsViewModel.resumeDownload(it) },
                                onDelete = { downloadsViewModel.deleteDownload(it) },
                                onUpdateSettings = { downloadsViewModel.updateSettings(it) },
                                onApproveMobileConsent = { downloadsViewModel.confirmMobileDataConsent() },
                                onSwitchPendingToWifiOnly = { downloadsViewModel.switchPendingToWifiOnly() },
                                onDismissMobileConsent = { downloadsViewModel.dismissMobileConsent() }
                            )
                        }

                        composable(WiFiXDestination.BROWSER.route) {
                            val browserState by browserViewModel.uiState.collectAsStateWithLifecycle()
                            BrowserScreen(
                                state = browserState,
                                dashboardStateFlow = dashboardViewModel.uiState,
                                filterEngine = browserViewModel.filterEngine,
                                onNavigate = { browserViewModel.navigateActiveTab(it) },
                                onOpenNewTab = { isPriv, url -> browserViewModel.openNewTab(isPriv, url) },
                                onSelectTab = { browserViewModel.selectTab(it) },
                                onCloseTab = { browserViewModel.closeTab(it) },
                                onPageStarted = { tabId, url -> browserViewModel.onPageStarted(tabId, url) },
                                onProgressChanged = { tabId, p, t, back, fwd ->
                                    browserViewModel.onProgressChanged(tabId, p, t, back, fwd)
                                },
                                onPageFinished = { tabId, url, title, dur, back, fwd, blocked ->
                                    browserViewModel.onPageFinished(tabId, url, title, dur, back, fwd, blocked)
                                },
                                onFlushTrackerCount = { tabId, count ->
                                    browserViewModel.flushTrackerCount(tabId, count)
                                },
                                onSslErrorBlocked = { tabId, host, isLan ->
                                    browserViewModel.onSslErrorBlocked(tabId, host, isLan)
                                },
                                onLocalRouterSslApproved = { tabId, host ->
                                    browserViewModel.onLocalRouterSslApproved(tabId, host)
                                },
                                onCleartextBlocked = { tabId, url -> browserViewModel.onCleartextBlocked(tabId, url) },
                                onDownloadDetected = { url, disp, mime, len, tab ->
                                    browserViewModel.onDownloadDetected(url, disp, mime, len, tab)
                                },
                                onDismissPendingDownload = { browserViewModel.dismissPendingDownload() },
                                onAccelerateDownload = { url, name, threads, policy ->
                                    downloadsViewModel.requestNewDownload(
                                        rawUrl = url,
                                        customFileName = name,
                                        threadCount = threads,
                                        connectionPolicy = policy,
                                        expectedSha256 = null,
                                        delayMinutes = 0L
                                    )
                                    navigateTo(WiFiXDestination.DOWNLOADS.route)
                                },
                                onUpdateSettings = { browserViewModel.updateSettings(it) },
                                onUpdateFilterList = { browserViewModel.updateFilterList(it) },
                                onDeleteHistoryItem = { browserViewModel.deleteHistoryItem(it) },
                                onClearHistory = { browserViewModel.clearHistory() },
                                onClearCache = { browserViewModel.clearBrowserCache() },
                                onRefreshCacheSize = { browserViewModel.refreshCacheSize() },
                                onClearCookies = { browserViewModel.clearCookiesAndSiteStorage() },
                                onClearToast = { browserViewModel.clearToast() }
                            )
                        }

                        composable(WiFiXDestination.WIFI_OPT.route) {
                            val wifiOptState by wifiOptViewModel.uiState.collectAsStateWithLifecycle()
                            val dashboardState by dashboardViewModel.uiState.collectAsStateWithLifecycle()
                            val downloadsState by downloadsViewModel.uiState.collectAsStateWithLifecycle()
                            WifiOptScreen(
                                state = wifiOptState,
                                networkSnapshot = dashboardState.snapshot,
                                mobileBytesTracked = downloadsState.settings.totalMobileBytesTracked,
                                onSelectTab = { wifiOptViewModel.selectTab(it) },
                                onSelectBand = { wifiOptViewModel.selectBand(it) },
                                onRefreshLink = { wifiOptViewModel.refreshRouterLink(dashboardViewModel.uiState.value.snapshot) },
                                onScanWifi = { wifiOptViewModel.refreshWifiScan(true, dashboardViewModel.uiState.value.snapshot) },
                                onRunDiagnostics = { wifiOptViewModel.runWifiDiagnostics(dashboardViewModel.uiState.value.snapshot) },
                                onClearWifiHistory = { wifiOptViewModel.clearWifiHistory() },
                                onRunDnsBenchmark = { wifiOptViewModel.runDnsBenchmark(dashboardViewModel.uiState.value.snapshot) },
                                onSelectDnsProvider = { wifiOptViewModel.selectPreferredDns(it) },
                                onOpenRouterManager = { navigateTo(WiFiXDestination.ROUTER.route) }
                            )
                        }

                        composable(WiFiXDestination.BONDING.route) {
                            val bondingState by bondingViewModel.uiState.collectAsStateWithLifecycle()
                            BondingScreen(
                                state = bondingState,
                                onToggleDualPathLease = { bondingViewModel.toggleDualPathLease(it) },
                                onRunBenchmark = { bondingViewModel.runDualPathBenchmark() },
                                onLaunchBondedTestDownload = {
                                    downloadsViewModel.requestNewDownload(
                                        rawUrl = "https://speed.cloudflare.com/__down?bytes=50000000",
                                        customFileName = "wifix_bonded_50MB.bin",
                                        threadCount = 6,
                                        connectionPolicy = DownloadConnectionPolicy.BONDED_WIFI_MOBILE,
                                        expectedSha256 = null,
                                        delayMinutes = 0L
                                    )
                                    navigateTo(WiFiXDestination.DOWNLOADS.route)
                                },
                                onSaveRelayConfig = { host, port, token ->
                                    bondingViewModel.saveRelayConfig(host, port, token)
                                },
                                onProbeRelay = { bondingViewModel.probeRelayServer() },
                                onRequestStartVpn = onRequestStartBondingVpn,
                                onStopVpn = { bondingViewModel.stopRelayVpnTunnel() }
                            )
                        }

                        composable(WiFiXDestination.ROUTER.route) {
                            val routerState by routerViewModel.uiState.collectAsStateWithLifecycle()
                            val dashboardState by dashboardViewModel.uiState.collectAsStateWithLifecycle()
                            RouterScreen(
                                state = routerState,
                                networkSnapshot = dashboardState.snapshot,
                                onRefreshGateway = { routerViewModel.refreshGatewayDetection(dashboardViewModel.uiState.value.snapshot) },
                                onSaveConfig = { routerViewModel.saveConnectionConfig(it) },
                                onDetectCompatibility = { routerViewModel.detectCompatibility(dashboardViewModel.uiState.value.snapshot) },
                                onConnectAndSync = { routerViewModel.connectAndSync(dashboardViewModel.uiState.value.snapshot) },
                                onOpenRouterPortal = { portalUrl ->
                                    browserViewModel.openNewTab(isPrivate = false, initialUrl = portalUrl)
                                    navigateTo(WiFiXDestination.BROWSER.route)
                                },
                                onApplyQosProfile = { routerViewModel.applyQosProfile(it, dashboardViewModel.uiState.value.snapshot) },
                                onApplyDevicePolicy = { dev, tier, dl, ul ->
                                    routerViewModel.applyDevicePolicy(dev, tier, dl, ul, dashboardViewModel.uiState.value.snapshot)
                                },
                                onCreateBackup = { routerViewModel.createManualBackup(dashboardViewModel.uiState.value.snapshot) },
                                onRollbackBackup = { routerViewModel.rollbackBackup(it, dashboardViewModel.uiState.value.snapshot) },
                                onDeleteBackup = { routerViewModel.deleteBackup(it) }
                            )
                        }

                        composable(WiFiXDestination.AI_DOCTOR.route) {
                            val doctorState by doctorViewModel.uiState.collectAsStateWithLifecycle()
                            DoctorScreen(
                                state = doctorState,
                                onSelectTab = { doctorViewModel.selectTab(it) },
                                onRunDiagnosis = {
                                    doctorViewModel.runFullDiagnosis { topApps ->
                                        val dState = dashboardViewModel.uiState.value
                                        val sState = speedTestViewModel.uiState.value
                                        val wState = wifiOptViewModel.uiState.value
                                        val rState = routerViewModel.uiState.value
                                        NetworkDoctorInput(
                                            snapshot = dState.snapshot,
                                            latency = dState.latency,
                                            liveDownloadMbps = dState.traffic.downloadMbps,
                                            activeDownloadsCount = dState.activeDownloadsCount,
                                            ispPlan = sState.ispPlan,
                                            ispSummary = sState.ispSummary,
                                            latestSpeedTest = sState.history.firstOrNull(),
                                            wifiDiagnostics = wState.diagnostics,
                                            activeBandCongestion = wState.activeBandReport,
                                            dnsPrefs = wState.dnsPrefs,
                                            bestBenchmarkedDns = wState.recommendedDns,
                                            routerCompatibility = rState.compatibility,
                                            routerAuthenticated = rState.isAuthenticated,
                                            topAppUsage = topApps
                                        )
                                    }
                                },
                                onRequestActionApproval = { doctorViewModel.requestActionApproval(it) },
                                onConfirmAction = { action ->
                                    doctorViewModel.dismissActionApproval()
                                    val rState = routerViewModel.uiState.value
                                    val dSnap = dashboardViewModel.uiState.value.snapshot
                                    when (action.actionType) {
                                        DoctorActionType.APPLY_GAMING_PROFILE -> {
                                            doctorViewModel.activateProfile(OptimisationProfile.GAMING) { p ->
                                                if (rState.isAuthenticated && rState.compatibility.supportsSqm && p.preferredRouterProfile != null) {
                                                    routerViewModel.applyQosProfile(p.preferredRouterProfile, dSnap)
                                                }
                                            }
                                        }
                                        DoctorActionType.APPLY_DOWNLOAD_PROFILE -> {
                                            doctorViewModel.activateProfile(OptimisationProfile.DOWNLOAD)
                                        }
                                        DoctorActionType.APPLY_BALANCED_PROFILE -> {
                                            doctorViewModel.activateProfile(OptimisationProfile.BALANCED)
                                        }
                                        DoctorActionType.SELECT_FASTEST_DNS -> {
                                            val best = wifiOptViewModel.uiState.value.recommendedDns?.provider
                                            if (best != null) {
                                                wifiOptViewModel.selectPreferredDns(best)
                                                if (best.dotHostname.isNotEmpty()) {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                    cm.setPrimaryClip(ClipData.newPlainText("WiFiX Private DNS", best.dotHostname))
                                                }
                                                doctorViewModel.setStatusMessage("Selected ${best.name} and copied Private DNS hostname.")
                                            }
                                        }
                                        DoctorActionType.OPEN_PRIVATE_DNS_SETTINGS -> {
                                            runCatching {
                                                context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                            }
                                        }
                                        DoctorActionType.APPLY_OPENWRT_GAMING_SQM -> {
                                            action.routerQosProfile?.let { q ->
                                                routerViewModel.applyQosProfile(q, dSnap)
                                                doctorViewModel.setStatusMessage("Sent ${q.title} SQM update to OpenWrt with auto-backup.")
                                            }
                                        }
                                        DoctorActionType.OPEN_ROUTER_PORTAL -> {
                                            val url = rState.compatibility.portalUrl ?: rState.detectedGatewayIp?.let { "http://$it" }
                                            if (url != null) {
                                                browserViewModel.openNewTab(isPrivate = false, initialUrl = url)
                                                navigateTo(WiFiXDestination.BROWSER.route)
                                            }
                                        }
                                        DoctorActionType.RUN_SPEED_TEST -> navigateTo(WiFiXDestination.SPEED_TEST.route)
                                        DoctorActionType.RUN_WIFI_SCAN -> navigateTo(WiFiXDestination.WIFI_OPT.route)
                                        DoctorActionType.OPEN_BONDING_BENCHMARK -> navigateTo(WiFiXDestination.BONDING.route)
                                    }
                                },
                                onDismissActionApproval = { doctorViewModel.dismissActionApproval() },
                                onActivateProfile = { profile ->
                                    val rState = routerViewModel.uiState.value
                                    val dSnap = dashboardViewModel.uiState.value.snapshot
                                    doctorViewModel.activateProfile(profile) { p ->
                                        if (rState.isAuthenticated && rState.compatibility.supportsSqm && p.preferredRouterProfile != null) {
                                            routerViewModel.applyQosProfile(p.preferredRouterProfile, dSnap)
                                        }
                                    }
                                },
                                onUpdateAutomation = { doctorViewModel.updateAutomationConfig(it) },
                                onRefreshAppUsage = { doctorViewModel.refreshAppUsage() }
                            )
                        }

                        composable(WiFiXDestination.SETTINGS.route) {
                            val dashboardState by dashboardViewModel.uiState.collectAsStateWithLifecycle()
                            val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
                            val doctorState by doctorViewModel.uiState.collectAsStateWithLifecycle()
                            SettingsScreen(
                                dashboardState = dashboardState,
                                settingsState = settingsState,
                                activeProfile = doctorState.automationConfig.activeProfile.displayName,
                                onRequestPermissions = onRequestPermissions,
                                onRefreshCaches = { settingsViewModel.refreshCaches() },
                                onClearBrowserCache = { settingsViewModel.clearBrowserCache() },
                                onClearAllCaches = { settingsViewModel.clearAllAppCaches() },
                                onWipeAllSensitiveData = { settingsViewModel.wipeSensitiveCredentialsAndBrowserData() }
                            )
                        }
                    }
                }

                FloatingGlassNavBar(
                    items = FloatingDockItems,
                    selectedRoute = currentRoute,
                    onSelect = { navigateTo(it) },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }
}
