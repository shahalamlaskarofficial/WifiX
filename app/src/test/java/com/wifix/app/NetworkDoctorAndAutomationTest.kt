package com.wifix.app

import com.wifix.app.core.automation.AutomationScheduler
import com.wifix.app.core.automation.OptimisationProfile
import com.wifix.app.core.doctor.BottleneckSource
import com.wifix.app.core.doctor.DoctorActionType
import com.wifix.app.core.doctor.NetworkDoctorEngine
import com.wifix.app.core.doctor.NetworkDoctorInput
import com.wifix.app.core.network.ActiveTransportType
import com.wifix.app.core.network.LatencyReport
import com.wifix.app.core.network.NetworkSnapshot
import com.wifix.app.core.network.WifiBand
import com.wifix.app.core.network.WifiLinkInfo
import com.wifix.app.core.router.RouterCompatibilityReport
import com.wifix.app.core.router.RouterPlatform
import com.wifix.app.core.speedtest.SpeedAnalytics
import com.wifix.app.core.wifi.WifiDiagnosticsResult
import com.wifix.app.core.wifi.WifiOptimizationMath
import com.wifix.app.data.db.SpeedTestRecord
import com.wifix.app.data.prefs.DnsPreferences
import com.wifix.app.data.prefs.IspPlanConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class NetworkDoctorAndAutomationTest {

    @Test
    fun doctorEngine_identifiesWeakWifiBeforeBlamingIsp() {
        val snap = NetworkSnapshot(
            activeTransport = ActiveTransportType.WIFI,
            isInternetValidated = true,
            wifi = WifiLinkInfo(isConnected = true, isValidated = true, ssid = "HomeWiFi", rssiDbm = -82, band = WifiBand.BAND_2_4_GHZ, linkSpeedMbps = 39)
        )
        val input = NetworkDoctorInput(
            snapshot = snap,
            latency = LatencyReport(averageRttMs = 45.0, jitterMs = 12.0, lossPercent = 0f),
            liveDownloadMbps = 2.0,
            activeDownloadsCount = 0,
            ispPlan = IspPlanConfig("MyISP", 50.0, 50.0),
            ispSummary = SpeedAnalytics.buildIspVerification(emptyList(), IspPlanConfig("MyISP", 50.0, 50.0)),
            latestSpeedTest = null,
            wifiDiagnostics = WifiDiagnosticsResult(gatewayPingMs = 32.0, internetPingMs = 48.0, jitterMs = 10.0, packetLossPercent = 0f, stabilityScore = 62),
            activeBandCongestion = WifiOptimizationMath.analyzeBandCongestion(WifiBand.BAND_2_4_GHZ, emptyList()),
            dnsPrefs = DnsPreferences(),
            bestBenchmarkedDns = null,
            routerCompatibility = RouterCompatibilityReport(host = "192.168.31.1", portalUrl = "http://192.168.31.1", platform = RouterPlatform.XIAOMI_MIWIFI, isReachable = true),
            routerAuthenticated = false,
            topAppUsage = emptyList()
        )

        val report = NetworkDoctorEngine.diagnose(input)
        assertEquals(BottleneckSource.WIFI_SIGNAL_OR_CHANNEL, report.primaryBottleneck)
        assertTrue(report.healthScore < 75)
        // SQM must be flagged unsupported on stock MiWiFi while Open Router Portal is supported
        val sqmAction = report.actions.first { it.actionType == DoctorActionType.APPLY_OPENWRT_GAMING_SQM }
        assertFalse(sqmAction.isSupportedOnDevice)
        val portalAction = report.actions.first { it.actionType == DoctorActionType.OPEN_ROUTER_PORTAL }
        assertTrue(portalAction.isSupportedOnDevice)
    }

    @Test
    fun doctorEngine_flagsBufferbloatAndRecommendsGamingProfile() {
        val snap = NetworkSnapshot(
            activeTransport = ActiveTransportType.WIFI,
            isInternetValidated = true,
            wifi = WifiLinkInfo(isConnected = true, isValidated = true, ssid = "Jio 5g", rssiDbm = -55, band = WifiBand.BAND_5_GHZ, linkSpeedMbps = 433)
        )
        val bloatedTest = SpeedTestRecord(
            timestampMs = System.currentTimeMillis(),
            serverName = "Cloudflare Edge",
            transportType = "Wi-Fi",
            networkLabel = "Jio 5g",
            downloadMbps = 30.0,
            uploadMbps = 28.0,
            idlePingMs = 18.0,
            jitterMs = 4.0,
            loadedDownloadPingMs = 260.0,
            loadedUploadPingMs = 210.0,
            bufferbloatGrade = "D",
            packetLossPercent = 0f,
            dnsLookupMs = 15.0,
            consistencyScore = 88,
            stabilityScore = 92,
            isPeakHour = false
        )
        val plan = IspPlanConfig("Jio", 30.0, 30.0)
        val input = NetworkDoctorInput(
            snapshot = snap,
            latency = LatencyReport(averageRttMs = 20.0, jitterMs = 3.0, lossPercent = 0f),
            liveDownloadMbps = 1.0,
            activeDownloadsCount = 0,
            ispPlan = plan,
            ispSummary = SpeedAnalytics.buildIspVerification(listOf(bloatedTest, bloatedTest, bloatedTest), plan),
            latestSpeedTest = bloatedTest,
            wifiDiagnostics = WifiDiagnosticsResult(gatewayPingMs = 3.0, internetPingMs = 22.0, jitterMs = 2.0, packetLossPercent = 0f, stabilityScore = 96),
            activeBandCongestion = WifiOptimizationMath.analyzeBandCongestion(WifiBand.BAND_5_GHZ, emptyList()),
            dnsPrefs = DnsPreferences(),
            bestBenchmarkedDns = null,
            routerCompatibility = RouterCompatibilityReport(host = "192.168.1.1", platform = RouterPlatform.OPENWRT_UBUS, isReachable = true, supportsSqm = true),
            routerAuthenticated = true,
            topAppUsage = emptyList()
        )

        val report = NetworkDoctorEngine.diagnose(input)
        assertEquals(BottleneckSource.ROUTER_BUFFERBLOAT, report.primaryBottleneck)
        assertTrue(report.actions.any { it.actionType == DoctorActionType.APPLY_GAMING_PROFILE && it.isSupportedOnDevice })
        assertTrue(report.actions.any { it.actionType == DoctorActionType.APPLY_OPENWRT_GAMING_SQM && it.isSupportedOnDevice })
    }

    @Test
    fun automationScheduler_computesFutureDelaySafely() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 16, 18, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMs = cal.timeInMillis

        // 20:00 same day = 2 hours (7,200,000 ms)
        val delaySameDay = AutomationScheduler.computeDelayUntilNextOccurrenceMs(20, 0, nowMs)
        assertEquals(2L * 3_600_000L, delaySameDay)

        // 17:00 already passed -> next day (23 hours)
        val delayNextDay = AutomationScheduler.computeDelayUntilNextOccurrenceMs(17, 0, nowMs)
        assertEquals(23L * 3_600_000L, delayNextDay)

        assertEquals(OptimisationProfile.GAMING, OptimisationProfile.fromId("gaming"))
        assertEquals(OptimisationProfile.BALANCED, OptimisationProfile.fromId("unknown_id"))
    }
}
