package com.wifix.app.ui.wifi

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wifix.app.core.dns.DnsBenchmarkEngine
import com.wifix.app.core.dns.DnsBenchmarkResult
import com.wifix.app.core.dns.DnsProviderSpec
import com.wifix.app.core.network.NetworkSnapshot
import com.wifix.app.core.network.WifiBand
import com.wifix.app.core.wifi.BandCongestionReport
import com.wifix.app.core.wifi.RouterLinkDetails
import com.wifix.app.core.wifi.ScannedAccessPoint
import com.wifix.app.core.wifi.WifiAnalyzerEngine
import com.wifix.app.core.wifi.WifiDiagnosticsResult
import com.wifix.app.core.wifi.WifiOptimizationMath
import com.wifix.app.data.db.SpeedTestRecord
import com.wifix.app.data.db.WiFiXDatabase
import com.wifix.app.data.db.WifiPerformanceEntity
import com.wifix.app.data.prefs.DnsPreferences
import com.wifix.app.data.prefs.DnsPrefsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class WifiOptTab(val label: String) {
    WIFI_CHANNELS("Wi-Fi & Channels"),
    SMART_DNS("Smart DNS"),
    MOBILE_COMPARE("Mobile Data")
}

data class WifiOptUiState(
    val selectedTab: WifiOptTab = WifiOptTab.WIFI_CHANNELS,
    val selectedBand: WifiBand = WifiBand.BAND_2_4_GHZ,
    val supports5Ghz: Boolean = false,
    val supports6Ghz: Boolean = false,
    val routerLink: RouterLinkDetails = RouterLinkDetails(),
    val accessPoints: List<ScannedAccessPoint> = emptyList(),
    val scanNote: String? = null,
    val isScanning: Boolean = false,
    val band24Report: BandCongestionReport = WifiOptimizationMath.analyzeBandCongestion(WifiBand.BAND_2_4_GHZ, emptyList()),
    val band5Report: BandCongestionReport = WifiOptimizationMath.analyzeBandCongestion(WifiBand.BAND_5_GHZ, emptyList()),
    val band6Report: BandCongestionReport = WifiOptimizationMath.analyzeBandCongestion(WifiBand.BAND_6_GHZ, emptyList()),
    val isRunningDiagnostics: Boolean = false,
    val diagnostics: WifiDiagnosticsResult = WifiDiagnosticsResult(),
    val wifiHistory: List<WifiPerformanceEntity> = emptyList(),
    val speedHistory: List<SpeedTestRecord> = emptyList(),
    val dnsPrefs: DnsPreferences = DnsPreferences(),
    val isBenchmarkingDns: Boolean = false,
    val dnsProgressText: String = "",
    val dnsResults: List<DnsBenchmarkResult> = emptyList(),
    val statusNotice: String? = null
) {
    val activeBandReport: BandCongestionReport
        get() = when (selectedBand) {
            WifiBand.BAND_2_4_GHZ -> band24Report
            WifiBand.BAND_5_GHZ -> band5Report
            WifiBand.BAND_6_GHZ -> band6Report
            WifiBand.UNKNOWN -> band24Report
        }

    val recommendedDns: DnsBenchmarkResult?
        get() = dnsResults.firstOrNull { it.avgMs != null && it.reliabilityPercent >= 75 }
}

class WifiOptViewModel(application: Application) : AndroidViewModel(application) {

    private val db = WiFiXDatabase.getInstance(application)
    private val wifiRouterDao = db.wifiRouterDao()
    private val speedTestDao = db.speedTestDao()
    private val dnsPrefsStore = DnsPrefsStore(application)
    private val wifiAnalyzer = WifiAnalyzerEngine(application)
    private val dnsEngine = DnsBenchmarkEngine()

    private val _uiState = MutableStateFlow(
        WifiOptUiState(
            supports5Ghz = wifiAnalyzer.supports5Ghz(),
            supports6Ghz = wifiAnalyzer.supports6Ghz()
        )
    )
    val uiState: StateFlow<WifiOptUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                wifiRouterDao.observeWifiHistory(),
                speedTestDao.observeRecent(),
                dnsPrefsStore.prefsFlow
            ) { wifiHist, speedHist, dnsPrefs ->
                Triple(wifiHist, speedHist, dnsPrefs)
            }.collect { (wifiHist, speedHist, dnsPrefs) ->
                _uiState.update { state ->
                    state.copy(
                        wifiHistory = wifiHist,
                        speedHistory = speedHist,
                        dnsPrefs = dnsPrefs
                    )
                }
            }
        }
        refreshWifiScan(triggerFreshScan = false, snapshot = null)
    }

    fun selectTab(tab: WifiOptTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun selectBand(band: WifiBand) {
        _uiState.update { it.copy(selectedBand = band) }
    }

    fun refreshRouterLink(snapshot: NetworkSnapshot) {
        val link = wifiAnalyzer.readRouterLinkDetails(snapshot.wifi.networkHandle)
        _uiState.update { it.copy(routerLink = link) }
    }

    fun refreshWifiScan(triggerFreshScan: Boolean, snapshot: NetworkSnapshot?) {
        if (_uiState.value.isScanning) return
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true) }
            val scan = wifiAnalyzer.scanNearbyNetworks(triggerFreshScan)
            val link = wifiAnalyzer.readRouterLinkDetails(snapshot?.wifi?.networkHandle)
            val r24 = WifiOptimizationMath.analyzeBandCongestion(WifiBand.BAND_2_4_GHZ, scan.accessPoints)
            val r5 = WifiOptimizationMath.analyzeBandCongestion(WifiBand.BAND_5_GHZ, scan.accessPoints)
            val r6 = WifiOptimizationMath.analyzeBandCongestion(WifiBand.BAND_6_GHZ, scan.accessPoints)

            _uiState.update { state ->
                state.copy(
                    isScanning = false,
                    routerLink = link,
                    accessPoints = scan.accessPoints,
                    scanNote = scan.note,
                    band24Report = r24,
                    band5Report = r5,
                    band6Report = r6
                )
            }
        }
    }

    fun runWifiDiagnostics(snapshot: NetworkSnapshot) {
        if (_uiState.value.isRunningDiagnostics) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningDiagnostics = true) }
            val link = wifiAnalyzer.readRouterLinkDetails(snapshot.wifi.networkHandle)
            val diag = wifiAnalyzer.runDiagnostics(
                wifiNetwork = snapshot.wifi.networkHandle ?: snapshot.defaultNetworkHandle,
                gatewayIp = link.gatewayIp,
                wifiRssiDbm = snapshot.wifi.rssiDbm
            )

            // Persist diagnostic snapshot to Room when Wi-Fi is connected
            if (snapshot.wifi.isConnected) {
                val freq = snapshot.wifi.frequencyMhz ?: 0
                val ch = WifiOptimizationMath.frequencyToChannel(freq)
                val bandReport = when (snapshot.wifi.band) {
                    WifiBand.BAND_5_GHZ -> _uiState.value.band5Report
                    WifiBand.BAND_6_GHZ -> _uiState.value.band6Report
                    else -> _uiState.value.band24Report
                }
                wifiRouterDao.insertWifiSnapshot(
                    WifiPerformanceEntity(
                        ssid = snapshot.wifi.ssid ?: "Connected Wi-Fi",
                        band = snapshot.wifi.band.label,
                        channel = ch,
                        rssiDbm = snapshot.wifi.rssiDbm ?: 0,
                        linkSpeedMbps = snapshot.wifi.linkSpeedMbps ?: 0,
                        gatewayPingMs = diag.gatewayPingMs,
                        internetPingMs = diag.internetPingMs,
                        jitterMs = diag.jitterMs,
                        packetLossPercent = diag.packetLossPercent,
                        stabilityScore = diag.stabilityScore,
                        congestionNote = bandReport.summary
                    )
                )
            }

            _uiState.update { state ->
                state.copy(
                    isRunningDiagnostics = false,
                    routerLink = link,
                    diagnostics = diag
                )
            }
        }
    }

    fun clearWifiHistory() {
        viewModelScope.launch { wifiRouterDao.clearWifiHistory() }
    }

    fun runDnsBenchmark(snapshot: NetworkSnapshot) {
        if (_uiState.value.isBenchmarkingDns) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBenchmarkingDns = true,
                    dnsProgressText = "Preparing UDP DNS probes...",
                    statusNotice = null
                )
            }
            val link = wifiAnalyzer.readRouterLinkDetails(snapshot.defaultNetworkHandle)
            val systemDns = link.dnsServers.firstOrNull { it.contains('.') }

            val results = dnsEngine.benchmarkAll(
                activeNetwork = snapshot.defaultNetworkHandle,
                systemDnsIp = systemDns
            ) { done, total, current ->
                _uiState.update {
                    it.copy(dnsProgressText = "Testing $current ($done/$total)...")
                }
            }

            val totalFailures = results.sumOf { it.totalQueries - it.successCount }
            if (totalFailures > 0) {
                dnsPrefsStore.recordFailures(totalFailures)
            }

            val best = results.firstOrNull { it.avgMs != null && it.reliabilityPercent >= 75 }
            _uiState.update { state ->
                state.copy(
                    isBenchmarkingDns = false,
                    dnsProgressText = "",
                    dnsResults = results,
                    statusNotice = if (best != null) {
                        "Fastest reliable resolver: ${best.provider.name} (${String.format("%.1f", best.avgMs)} ms, ${best.reliabilityPercent}% reliable)."
                    } else {
                        "Direct UDP port 53 DNS probes timed out (your ISP or VPN may force DNS interception)."
                    }
                )
            }
        }
    }

    fun selectPreferredDns(provider: DnsProviderSpec) {
        viewModelScope.launch {
            dnsPrefsStore.selectProvider(
                id = provider.id,
                name = provider.name,
                primaryIp = provider.primaryIp,
                dotHostname = provider.dotHostname
            )
            _uiState.update {
                it.copy(
                    statusNotice = if (provider.dotHostname.isNotEmpty()) {
                        "Selected ${provider.name}. Copy '${provider.dotHostname}' into Android Private DNS settings for system-wide encrypted DNS."
                    } else {
                        "Selected ${provider.name}."
                    }
                )
            }
        }
    }
}
