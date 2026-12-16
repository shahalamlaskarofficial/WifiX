package com.wifix.app.ui.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.Button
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.wifix.app.data.db.DownloadConnectionPolicy
import com.wifix.app.ui.bonding.BondingScreen
import com.wifix.app.ui.bonding.BondingViewModel
import com.wifix.app.ui.browser.BrowserScreen
import com.wifix.app.ui.browser.BrowserViewModel
import com.wifix.app.ui.components.FloatingGlassNavBar
import com.wifix.app.ui.components.FloatingNavItem
import com.wifix.app.ui.components.GlassCard
import com.wifix.app.ui.components.StatusPill
import com.wifix.app.ui.components.WiFiXBackdrop
import com.wifix.app.ui.dashboard.DashboardScreen
import com.wifix.app.ui.dashboard.DashboardUiState
import com.wifix.app.ui.dashboard.DashboardViewModel
import com.wifix.app.ui.downloads.DownloadsScreen
import com.wifix.app.ui.downloads.DownloadsViewModel
import com.wifix.app.ui.router.RouterScreen
import com.wifix.app.ui.router.RouterViewModel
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
    val icon: ImageVector,
    val phaseNote: String
) {
    DASHBOARD("dashboard", "Home Dashboard", "Home", Icons.Rounded.Dashboard, "Phase 1 Active"),
    SPEED_TEST("speed_test", "Speed Test", "Speed", Icons.Rounded.Speed, "Phase 2 Active"),
    DOWNLOADS("downloads", "Downloads", "Downloads", Icons.Rounded.Download, "Phase 3 Active"),
    BROWSER("browser", "Private Browser", "Browser", Icons.Rounded.Public, "Phase 5 Active"),
    WIFI_OPT("wifi_opt", "Wi-Fi Optimisation", "Wi-Fi", Icons.Rounded.Wifi, "Phase 6 Active"),
    BONDING("bonding", "Network Bonding", "Bonding", Icons.Rounded.Hub, "Phase 4 Active"),
    ROUTER("router", "Router Manager", "Router", Icons.Rounded.Router, "Phase 6 Active"),
    AI_DOCTOR("ai_doctor", "AI Network Doctor", "Doctor", Icons.Rounded.AutoAwesome, "Scheduled for Phase 7"),
    SETTINGS("settings", "Settings", "Settings", Icons.Rounded.Settings, "Phase 6 Active")
}

private val FloatingDockItems = listOf(
    WiFiXDestination.DASHBOARD,
    WiFiXDestination.SPEED_TEST,
    WiFiXDestination.DOWNLOADS,
    WiFiXDestination.BROWSER,
    WiFiXDestination.WIFI_OPT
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
    onRequestPermissions: () -> Unit,
    onRequestStartBondingVpn: () -> Unit
) {
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: WiFiXDestination.DASHBOARD.route

    val dashboardState by dashboardViewModel.uiState.collectAsStateWithLifecycle()
    val speedTestState by speedTestViewModel.uiState.collectAsStateWithLifecycle()
    val downloadsState by downloadsViewModel.uiState.collectAsStateWithLifecycle()
    val bondingState by bondingViewModel.uiState.collectAsStateWithLifecycle()
    val browserState by browserViewModel.uiState.collectAsStateWithLifecycle()
    val wifiOptState by wifiOptViewModel.uiState.collectAsStateWithLifecycle()
    val routerState by routerViewModel.uiState.collectAsStateWithLifecycle()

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
                    text = "Build 0.6.0 - Phase 6",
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
                    NavHost(
                        navController = navController,
                        startDestination = WiFiXDestination.DASHBOARD.route,
                        modifier = Modifier.padding(top = innerPadding.calculateTopPadding())
                    ) {
                        composable(WiFiXDestination.DASHBOARD.route) {
                            DashboardScreen(
                                state = dashboardState,
                                onRunLatencyProbe = { dashboardViewModel.runLatencyProbe() },
                                onRequestPermissions = onRequestPermissions
                            )
                        }

                        composable(WiFiXDestination.SPEED_TEST.route) {
                            SpeedTestScreen(
                                state = speedTestState,
                                networkSnapshot = dashboardState.snapshot,
                                onSelectServer = { speedTestViewModel.selectBuiltInServer(it) },
                                onSelectCustomServer = { speedTestViewModel.enableCustomServer() },
                                onUpdateCustomUrl = { speedTestViewModel.updateCustomUrl(it) },
                                onStartTest = { speedTestViewModel.startTest(dashboardState.snapshot) },
                                onStopTest = { speedTestViewModel.stopTest() },
                                onSaveIspPlan = { name, dl, ul -> speedTestViewModel.saveIspPlan(name, dl, ul) },
                                onClearHistory = { speedTestViewModel.clearHistory() },
                                onBuildReportText = { speedTestViewModel.buildComplaintReportText() },
                                onBuildCsvText = { speedTestViewModel.buildCsvText() }
                            )
                        }

                        composable(WiFiXDestination.DOWNLOADS.route) {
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
                            BrowserScreen(
                                state = browserState,
                                dashboardState = dashboardState,
                                filterEngine = browserViewModel.filterEngine,
                                onNavigate = { browserViewModel.navigateActiveTab(it) },
                                onOpenNewTab = { isPriv, url -> browserViewModel.openNewTab(isPriv, url) },
                                onSelectTab = { browserViewModel.selectTab(it) },
                                onCloseTab = { browserViewModel.closeTab(it) },
                                onPageStarted = { tabId, url -> browserViewModel.onPageStarted(tabId, url) },
                                onProgressChanged = { tabId, p, t, back, fwd ->
                                    browserViewModel.onProgressChanged(tabId, p, t, back, fwd)
                                },
                                onPageFinished = { tabId, url, title, dur, back, fwd ->
                                    browserViewModel.onPageFinished(tabId, url, title, dur, back, fwd)
                                },
                                onTrackerBlocked = { browserViewModel.onTrackerBlocked(it) },
                                onSslErrorBlocked = { tabId, host -> browserViewModel.onSslErrorBlocked(tabId, host) },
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
                                onClearCookies = { browserViewModel.clearCookiesAndSiteStorage() },
                                onClearToast = { browserViewModel.clearToast() }
                            )
                        }

                        composable(WiFiXDestination.WIFI_OPT.route) {
                            WifiOptScreen(
                                state = wifiOptState,
                                networkSnapshot = dashboardState.snapshot,
                                mobileBytesTracked = downloadsState.settings.totalMobileBytesTracked,
                                onSelectTab = { wifiOptViewModel.selectTab(it) },
                                onSelectBand = { wifiOptViewModel.selectBand(it) },
                                onRefreshLink = { wifiOptViewModel.refreshRouterLink(dashboardState.snapshot) },
                                onScanWifi = { wifiOptViewModel.refreshWifiScan(true, dashboardState.snapshot) },
                                onRunDiagnostics = { wifiOptViewModel.runWifiDiagnostics(dashboardState.snapshot) },
                                onClearWifiHistory = { wifiOptViewModel.clearWifiHistory() },
                                onRunDnsBenchmark = { wifiOptViewModel.runDnsBenchmark(dashboardState.snapshot) },
                                onSelectDnsProvider = { wifiOptViewModel.selectPreferredDns(it) },
                                onOpenRouterManager = { navigateTo(WiFiXDestination.ROUTER.route) }
                            )
                        }

                        composable(WiFiXDestination.BONDING.route) {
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
                            RouterScreen(
                                state = routerState,
                                networkSnapshot = dashboardState.snapshot,
                                onRefreshGateway = { routerViewModel.refreshGatewayDetection(dashboardState.snapshot) },
                                onSaveConfig = { routerViewModel.saveConnectionConfig(it) },
                                onDetectCompatibility = { routerViewModel.detectCompatibility(dashboardState.snapshot) },
                                onConnectAndSync = { routerViewModel.connectAndSync(dashboardState.snapshot) },
                                onApplyQosProfile = { routerViewModel.applyQosProfile(it, dashboardState.snapshot) },
                                onApplyDevicePolicy = { dev, tier, dl, ul ->
                                    routerViewModel.applyDevicePolicy(dev, tier, dl, ul, dashboardState.snapshot)
                                },
                                onCreateBackup = { routerViewModel.createManualBackup(dashboardState.snapshot) },
                                onRollbackBackup = { routerViewModel.rollbackBackup(it, dashboardState.snapshot) },
                                onDeleteBackup = { routerViewModel.deleteBackup(it) }
                            )
                        }

                        composable(WiFiXDestination.SETTINGS.route) {
                            SettingsScreen(
                                state = dashboardState,
                                onRequestPermissions = onRequestPermissions
                            )
                        }

                        composable(WiFiXDestination.AI_DOCTOR.route) {
                            UpcomingPhaseScreen(destination = WiFiXDestination.AI_DOCTOR)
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

@Composable
private fun SettingsScreen(
    state: DashboardUiState,
    onRequestPermissions: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(text = "Permission Diagnostics", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(10.dp))
            PermissionLine("Fine Location (Wi-Fi SSID / Channel Scan)", state.permissions.locationGranted)
            PermissionLine("Phone State (4G / 5G Detection)", state.permissions.phoneStateGranted)
            PermissionLine("Notifications (Foreground Services)", state.permissions.notificationsGranted)
            if (!state.permissions.allCoreGranted) {
                Spacer(modifier = Modifier.height(10.dp))
                Button(onClick = onRequestPermissions) {
                    Text("Request Missing Permissions")
                }
            }
        }
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(text = "Build & Architecture", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Phase 6 Active: 2.4/5/6 GHz Wi-Fi Channel Congestion Analyzer, Gateway vs ISP Diagnostics, Room Wi-Fi History, RFC 1035 Smart DNS Benchmarker, Mobile Data Comparison, and Authorized OpenWrt Router QoS/SQM Manager with Automatic Backup & Rollback.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun PermissionLine(label: String, granted: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        StatusPill(
            label = if (granted) "Granted" else "Missing",
            dotColor = if (granted) WiFiXColors.StatusGood else WiFiXColors.StatusWarn
        )
    }
}

@Composable
private fun UpcomingPhaseScreen(destination: WiFiXDestination) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            StatusPill(label = destination.phaseNote, dotColor = WiFiXColors.AccentViolet)
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = destination.label, style = MaterialTheme.typography.headlineSmall)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "This module is intentionally unstubbed until its designated phase so no simulated controls or fake network actions exist.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
