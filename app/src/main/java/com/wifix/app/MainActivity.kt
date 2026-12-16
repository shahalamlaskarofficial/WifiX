package com.wifix.app

import android.app.Activity
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wifix.app.core.permissions.PermissionHelper
import com.wifix.app.data.prefs.TermsPrefsStore
import com.wifix.app.ui.bonding.BondingViewModel
import com.wifix.app.ui.browser.BrowserViewModel
import com.wifix.app.ui.components.WiFiXBackdrop
import com.wifix.app.ui.dashboard.DashboardViewModel
import com.wifix.app.ui.doctor.DoctorViewModel
import com.wifix.app.ui.downloads.DownloadsViewModel
import com.wifix.app.ui.navigation.WiFiXApp
import com.wifix.app.ui.router.RouterViewModel
import com.wifix.app.ui.settings.SettingsViewModel
import com.wifix.app.ui.speedtest.SpeedTestViewModel
import com.wifix.app.ui.terms.TermsGateScreen
import com.wifix.app.ui.theme.WiFiXTheme
import com.wifix.app.ui.wifi.WifiOptViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val dashboardViewModel: DashboardViewModel by viewModels()
    private val speedTestViewModel: SpeedTestViewModel by viewModels()
    private val downloadsViewModel: DownloadsViewModel by viewModels()
    private val bondingViewModel: BondingViewModel by viewModels()
    private val browserViewModel: BrowserViewModel by viewModels()
    private val wifiOptViewModel: WifiOptViewModel by viewModels()
    private val routerViewModel: RouterViewModel by viewModels()
    private val doctorViewModel: DoctorViewModel by viewModels()
    private val settingsViewModel: SettingsViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        dashboardViewModel.refreshPermissions()
    }

    private val vpnConsentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            bondingViewModel.startRelayVpnTunnel()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        val termsStore = TermsPrefsStore(applicationContext)

        setContent {
            WiFiXTheme {
                // Null while loading from DataStore so the main app never flashes before acceptance
                val termsAccepted: Boolean? by termsStore.isAcceptedFlow.collectAsStateWithLifecycle(initialValue = null)
                val scope = rememberCoroutineScope()

                when (termsAccepted) {
                    null -> WiFiXBackdrop {}
                    false -> TermsGateScreen(
                        onAccept = {
                            scope.launch { termsStore.acceptCurrentTerms() }
                        },
                        onDeclineExit = {
                            finishAffinity()
                        }
                    )
                    true -> WiFiXApp(
                        dashboardViewModel = dashboardViewModel,
                        speedTestViewModel = speedTestViewModel,
                        downloadsViewModel = downloadsViewModel,
                        bondingViewModel = bondingViewModel,
                        browserViewModel = browserViewModel,
                        wifiOptViewModel = wifiOptViewModel,
                        routerViewModel = routerViewModel,
                        doctorViewModel = doctorViewModel,
                        settingsViewModel = settingsViewModel,
                        onRequestPermissions = {
                            permissionLauncher.launch(PermissionHelper.requiredRuntimePermissions())
                        },
                        onRequestStartBondingVpn = {
                            val prepareIntent = VpnService.prepare(this)
                            if (prepareIntent != null) {
                                vpnConsentLauncher.launch(prepareIntent)
                            } else {
                                bondingViewModel.startRelayVpnTunnel()
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        dashboardViewModel.refreshPermissions()
        doctorViewModel.refreshAppUsage()
    }
}
