package com.wifix.app.core.doctor

import com.wifix.app.core.automation.OptimisationProfile
import com.wifix.app.core.dns.DnsBenchmarkResult
import com.wifix.app.core.network.ActiveTransportType
import com.wifix.app.core.network.AppBandwidthUsage
import com.wifix.app.core.network.LatencyReport
import com.wifix.app.core.network.NetworkMath
import com.wifix.app.core.network.NetworkSnapshot
import com.wifix.app.core.network.WifiBand
import com.wifix.app.core.router.RouterCompatibilityReport
import com.wifix.app.core.router.RouterPlatform
import com.wifix.app.core.router.RouterQosProfile
import com.wifix.app.core.speedtest.IspVerificationSummary
import com.wifix.app.core.wifi.BandCongestionReport
import com.wifix.app.core.wifi.WifiDiagnosticsResult
import com.wifix.app.data.db.SpeedTestRecord
import com.wifix.app.data.prefs.DnsPreferences
import com.wifix.app.data.prefs.IspPlanConfig
import java.util.Locale

enum class DiagnosticSeverity {
    GOOD,
    WARNING,
    CRITICAL
}

enum class BottleneckSource(val label: String) {
    NONE("No Major Bottleneck Detected"),
    OFFLINE("No Validated Internet Connection"),
    WIFI_SIGNAL_OR_CHANNEL("Local Wi-Fi Signal / Channel Congestion"),
    ROUTER_BUFFERBLOAT("Router / Local Hop Bufferbloat"),
    ISP_UNDERDELIVERY("ISP Throughput / Routing Bottleneck"),
    DNS_RESOLVER("Slow or Failing DNS Resolver"),
    LOCAL_CONGESTION("High Local Device Bandwidth Usage")
}

enum class DoctorActionType {
    APPLY_GAMING_PROFILE,
    APPLY_DOWNLOAD_PROFILE,
    APPLY_BALANCED_PROFILE,
    SELECT_FASTEST_DNS,
    OPEN_PRIVATE_DNS_SETTINGS,
    APPLY_OPENWRT_GAMING_SQM,
    OPEN_ROUTER_PORTAL,
    RUN_SPEED_TEST,
    RUN_WIFI_SCAN,
    OPEN_BONDING_BENCHMARK
}

data class DiagnosticFinding(
    val category: String,
    val title: String,
    val explanation: String,
    val severity: DiagnosticSeverity
)

data class DoctorRecommendedAction(
    val id: String,
    val title: String,
    val description: String,
    val actionType: DoctorActionType,
    val isSupportedOnDevice: Boolean,
    val supportReason: String,
    val routerQosProfile: RouterQosProfile? = null,
    val targetProfile: OptimisationProfile? = null
)

data class NetworkDoctorInput(
    val snapshot: NetworkSnapshot,
    val latency: LatencyReport,
    val liveDownloadMbps: Double,
    val activeDownloadsCount: Int,
    val ispPlan: IspPlanConfig,
    val ispSummary: IspVerificationSummary,
    val latestSpeedTest: SpeedTestRecord?,
    val wifiDiagnostics: WifiDiagnosticsResult,
    val activeBandCongestion: BandCongestionReport,
    val dnsPrefs: DnsPreferences,
    val bestBenchmarkedDns: DnsBenchmarkResult?,
    val routerCompatibility: RouterCompatibilityReport,
    val routerAuthenticated: Boolean,
    val topAppUsage: List<AppBandwidthUsage>
)

data class NetworkDoctorReport(
    val healthScore: Int,
    val primaryBottleneck: BottleneckSource,
    val executiveSummary: String,
    val ispDeliveryAssessment: String,
    val routerVsIspExplanation: String,
    val findings: List<DiagnosticFinding>,
    val actions: List<DoctorRecommendedAction>,
    val generatedAtMs: Long = System.currentTimeMillis()
)

/**
 * Deterministic, telemetry-grounded AI Network Doctor.
 * Evaluates live Wi-Fi/Cellular radio metrics, Speed Test history vs ISP plan, Router vs ISP hops,
 * Bufferbloat, DNS performance, Channel Congestion, and Per-App bandwidth consumption.
 * Never fabricates unsupported capabilities; all suggested actions require explicit user approval.
 */
object NetworkDoctorEngine {

    fun diagnose(input: NetworkDoctorInput): NetworkDoctorReport {
        val findings = mutableListOf<DiagnosticFinding>()
        val actions = mutableListOf<DoctorRecommendedAction>()
        var penalty = 0
        var primaryBottleneck = BottleneckSource.NONE

        fun elevateBottleneck(candidate: BottleneckSource) {
            if (primaryBottleneck == BottleneckSource.NONE || candidate == BottleneckSource.OFFLINE) {
                primaryBottleneck = candidate
            }
        }

        // 1. Connectivity Check
        if (!input.snapshot.isInternetValidated && input.snapshot.activeTransport == ActiveTransportType.NONE) {
            findings.add(
                DiagnosticFinding(
                    category = "Connectivity",
                    title = "No Validated Internet Route",
                    explanation = "Android reports neither Wi-Fi nor Mobile Data has validated internet access.",
                    severity = DiagnosticSeverity.CRITICAL
                )
            )
            return NetworkDoctorReport(
                healthScore = 0,
                primaryBottleneck = BottleneckSource.OFFLINE,
                executiveSummary = "Your device is currently offline. Reconnect to Wi-Fi or enable Mobile Data to run diagnostics.",
                ispDeliveryAssessment = "Cannot evaluate ISP delivery while offline.",
                routerVsIspExplanation = "No active local gateway or WAN link detected.",
                findings = findings,
                actions = emptyList()
            )
        }

        // 2. Wi-Fi Signal, Band & Channel Congestion Analysis
        if (input.snapshot.activeTransport == ActiveTransportType.WIFI) {
            val rssi = input.snapshot.wifi.rssiDbm
            val band = input.snapshot.wifi.band
            val linkMbps = input.snapshot.wifi.linkSpeedMbps

            if (rssi != null && rssi < -75) {
                penalty += 24
                elevateBottleneck(BottleneckSource.WIFI_SIGNAL_OR_CHANNEL)
                findings.add(
                    DiagnosticFinding(
                        category = "Wi-Fi Signal",
                        title = "Weak Wi-Fi Signal ($rssi dBm)",
                        explanation = "Signals weaker than -75 dBm trigger Wi-Fi retransmissions, reducing speed and spiking ping regardless of your ISP plan.",
                        severity = DiagnosticSeverity.CRITICAL
                    )
                )
            } else if (rssi != null && rssi < -67) {
                penalty += 10
                findings.add(
                    DiagnosticFinding(
                        category = "Wi-Fi Signal",
                        title = "Moderate Wi-Fi Signal ($rssi dBm)",
                        explanation = "Signal is usable but below optimal (-65 dBm or stronger). Moving closer to the router or switching rooms improves stability.",
                        severity = DiagnosticSeverity.WARNING
                    )
                )
            } else if (rssi != null) {
                findings.add(
                    DiagnosticFinding(
                        category = "Wi-Fi Signal",
                        title = "Strong Wi-Fi Signal ($rssi dBm on ${band.label})",
                        explanation = "Physical Wi-Fi link (${linkMbps ?: "--"} Mbps PHY) is strong and unlikely to be limiting speeds.",
                        severity = DiagnosticSeverity.GOOD
                    )
                )
            }

            if (band == WifiBand.BAND_2_4_GHZ) {
                penalty += 8
                findings.add(
                    DiagnosticFinding(
                        category = "Wi-Fi Band",
                        title = "Connected on 2.4 GHz Band",
                        explanation = "2.4 GHz has only 3 non-overlapping channels (1, 6, 11) and suffers interference from neighbors and Bluetooth. Prefer 5 GHz or 6 GHz when nearby.",
                        severity = DiagnosticSeverity.WARNING
                    )
                )
            }

            if (input.activeBandCongestion.totalAps >= 5) {
                penalty += 10
                elevateBottleneck(BottleneckSource.WIFI_SIGNAL_OR_CHANNEL)
                val rec = input.activeBandCongestion.recommendedChannel
                findings.add(
                    DiagnosticFinding(
                        category = "Channel Congestion",
                        title = "Crowded ${input.activeBandCongestion.band.label} Airspace (${input.activeBandCongestion.totalAps} APs)",
                        explanation = "Multiple nearby routers overlap on this band. Setting your router to channel ${rec ?: "least loaded"} reduces contention.",
                        severity = DiagnosticSeverity.WARNING
                    )
                )
            }
        }

        // 3. Router vs ISP Bottleneck & Bufferbloat Analysis
        val gwPing = input.wifiDiagnostics.gatewayPingMs
        val netPing = input.wifiDiagnostics.internetPingMs ?: input.latency.averageRttMs
        val jitter = input.wifiDiagnostics.jitterMs ?: input.latency.jitterMs
        val loss = maxOf(input.wifiDiagnostics.packetLossPercent, input.latency.lossPercent)
        val latestBloat = input.latestSpeedTest?.bufferbloatGrade

        val routerVsIsp = when {
            gwPing != null && gwPing > 20.0 -> {
                penalty += 18
                elevateBottleneck(BottleneckSource.WIFI_SIGNAL_OR_CHANNEL)
                "Local Wi-Fi / Router bottleneck: Gateway ping is ${String.format(Locale.US, "%.1f", gwPing)} ms (should be <5 ms on healthy Wi-Fi). Interference or router CPU load is slowing traffic before it reaches your ISP."
            }
            latestBloat in setOf("C", "D", "F") -> {
                penalty += 20
                elevateBottleneck(BottleneckSource.ROUTER_BUFFERBLOAT)
                "Router queue bufferbloat detected (Grade $latestBloat): Latency spikes under download/upload load. Enabling SQM (CAKE/FQ-CoDel) on a compatible router or limiting concurrent downloads fixes this."
            }
            gwPing != null && netPing != null && (netPing - gwPing) > 85.0 -> {
                penalty += 14
                elevateBottleneck(BottleneckSource.ISP_UNDERDELIVERY)
                "ISP routing bottleneck: Local hop to router is fast (${String.format(Locale.US, "%.1f", gwPing)} ms), while internet RTT is ${String.format(Locale.US, "%.1f", netPing)} ms."
            }
            gwPing != null && netPing != null -> {
                "Local router hop (${String.format(Locale.US, "%.1f", gwPing)} ms) and internet RTT (${String.format(Locale.US, "%.1f", netPing)} ms) are well-balanced."
            }
            else -> {
                "Run Wi-Fi Diagnostics and a Speed Test to isolate router hop latency vs ISP routing."
            }
        }

        if (loss > 0f) {
            penalty += if (loss >= 10f) 25 else 12
            findings.add(
                DiagnosticFinding(
                    category = "Packet Loss",
                    title = String.format(Locale.US, "%.0f%% Probe Loss Detected", loss),
                    explanation = "Even small packet loss causes TCP slowdowns and voice/gaming stutters.",
                    severity = if (loss >= 10f) DiagnosticSeverity.CRITICAL else DiagnosticSeverity.WARNING
                )
            )
        }

        if (jitter != null && jitter > 15.0) {
            penalty += 10
            findings.add(
                DiagnosticFinding(
                    category = "Latency Stability",
                    title = String.format(Locale.US, "Elevated Jitter (%.1f ms)", jitter),
                    explanation = "High latency variance disrupts gaming and video calls. Switch to Gaming Mode or check router congestion.",
                    severity = DiagnosticSeverity.WARNING
                )
            )
        }

        if (latestBloat in setOf("C", "D", "F")) {
            findings.add(
                DiagnosticFinding(
                    category = "Bufferbloat",
                    title = "Bufferbloat Grade $latestBloat Under Load",
                    explanation = "Loaded ping rose sharply during your latest speed test. Router SQM (CAKE/FQ-CoDel) or reducing download thread concurrency keeps ping steady.",
                    severity = if (latestBloat == "F" || latestBloat == "D") DiagnosticSeverity.CRITICAL else DiagnosticSeverity.WARNING
                )
            )
        }

        // 4. ISP Plan Delivery Verification
        val ispAssessment = when {
            input.ispSummary.totalTests == 0 -> {
                "No speed tests recorded yet. Run at least 3 tests across peak and off-peak hours to verify your ${String.format(Locale.US, "%.0f", input.ispPlan.subscribedDownloadMbps)} Mbps plan."
            }
            input.ispSummary.repeatedDropsDetected -> {
                penalty += 20
                elevateBottleneck(BottleneckSource.ISP_UNDERDELIVERY)
                findings.add(
                    DiagnosticFinding(
                        category = "ISP Speed Plan",
                        title = "Repeated Under-Delivery vs ${String.format(Locale.US, "%.0f", input.ispPlan.subscribedDownloadMbps)} Mbps Plan",
                        explanation = "Average measured speed is ${String.format(Locale.US, "%.1f", input.ispSummary.averageDownloadMbps)} Mbps (${String.format(Locale.US, "%.2f", input.ispSummary.averageDownloadMbps / 8.0)} MB/s), which is ${String.format(Locale.US, "%.1f", input.ispSummary.downloadDeficitMbps)} Mbps below your plan across ${input.ispSummary.totalTests} tests.",
                        severity = DiagnosticSeverity.CRITICAL
                    )
                )
                "ISP under-delivery pattern detected across ${input.ispSummary.totalTests} tests (${String.format(Locale.US, "%.1f%%", input.ispSummary.deliveredPercent)} of subscribed speed). Export the ISP Complaint Report from Speed Test."
            }
            input.ispSummary.totalTests < 3 -> {
                "Preliminary average: ${String.format(Locale.US, "%.1f", input.ispSummary.averageDownloadMbps)} Mbps vs ${String.format(Locale.US, "%.0f", input.ispPlan.subscribedDownloadMbps)} Mbps plan (${input.ispSummary.totalTests}/3 tests needed for reliable ISP verification)."
            }
            else -> {
                findings.add(
                    DiagnosticFinding(
                        category = "ISP Speed Plan",
                        title = "ISP Plan Delivery Healthy (${String.format(Locale.US, "%.0f%%", input.ispSummary.deliveredPercent)})",
                        explanation = "Measured average ${String.format(Locale.US, "%.1f", input.ispSummary.averageDownloadMbps)} Mbps closely matches your ${String.format(Locale.US, "%.0f", input.ispPlan.subscribedDownloadMbps)} Mbps subscription.",
                        severity = DiagnosticSeverity.GOOD
                    )
                )
                "ISP is delivering ${String.format(Locale.US, "%.1f%%", input.ispSummary.deliveredPercent)} of your ${String.format(Locale.US, "%.0f", input.ispPlan.subscribedDownloadMbps)} Mbps plan."
            }
        }

        // 5. DNS Performance & Failures
        val bestDns = input.bestBenchmarkedDns
        if (input.dnsPrefs.totalFailuresObserved >= 3) {
            penalty += 10
            elevateBottleneck(BottleneckSource.DNS_RESOLVER)
            findings.add(
                DiagnosticFinding(
                    category = "DNS Reliability",
                    title = "DNS Resolution Failures Observed (${input.dnsPrefs.totalFailuresObserved})",
                    explanation = "Unreliable DNS causes slow page starts and timeouts. Switching to a top-ranked Private DNS provider improves lookup reliability (note: DNS does not raise raw download Mbps).",
                    severity = DiagnosticSeverity.WARNING
                )
            )
        } else if (bestDns != null && bestDns.avgMs != null) {
            findings.add(
                DiagnosticFinding(
                    category = "DNS Performance",
                    title = "Fastest Benchmarked DNS: ${bestDns.provider.name} (${String.format(Locale.US, "%.1f", bestDns.avgMs)} ms)",
                    explanation = "Reliability ${bestDns.reliabilityPercent}%. Using ${bestDns.provider.dotHostname.ifEmpty { bestDns.provider.primaryIp }} minimizes domain lookup delay.",
                    severity = DiagnosticSeverity.GOOD
                )
            )
        }

        // 6. Device Bandwidth & Active Downloads
        if (input.activeDownloadsCount > 0 || input.liveDownloadMbps > 15.0) {
            if (primaryBottleneck == BottleneckSource.NONE && (netPing ?: 0.0) > 60.0) {
                elevateBottleneck(BottleneckSource.LOCAL_CONGESTION)
            }
            findings.add(
                DiagnosticFinding(
                    category = "Device Bandwidth",
                    title = "Active Local Traffic (${String.format(Locale.US, "%.1f", input.liveDownloadMbps)} Mbps, ${input.activeDownloadsCount} downloads)",
                    explanation = "Heavy local transfers consume bandwidth and can raise ping for other apps. Gaming or Streaming Stability Mode caps background concurrency.",
                    severity = DiagnosticSeverity.WARNING
                )
            )
        }

        val topApp = input.topAppUsage.firstOrNull()
        if (topApp != null && topApp.totalBytes > 500L * 1_048_576L) {
            findings.add(
                DiagnosticFinding(
                    category = "Per-App Consumption",
                    title = "Top 24h Consumer: ${topApp.appLabel} (${NetworkMath.formatByteSize(topApp.totalBytes)})",
                    explanation = "Wi-Fi: ${NetworkMath.formatByteSize(topApp.wifiBytes)} | Mobile: ${NetworkMath.formatByteSize(topApp.mobileBytes)}.",
                    severity = DiagnosticSeverity.GOOD
                )
            )
        }

        // 7. Build Supported vs Unsupported User-Approved Actions
        if (latestBloat in setOf("C", "D", "F") || (jitter != null && jitter > 15.0)) {
            actions.add(
                DoctorRecommendedAction(
                    id = "profile_gaming",
                    title = "Activate Gaming Low-Latency Profile",
                    description = "Caps background download concurrency to 1 stream to prevent local queue spikes.",
                    actionType = DoctorActionType.APPLY_GAMING_PROFILE,
                    isSupportedOnDevice = true,
                    supportReason = "Fully supported natively in WiFiX.",
                    targetProfile = OptimisationProfile.GAMING
                )
            )
        }

        val sqmSupported = input.routerAuthenticated && input.routerCompatibility.supportsSqm
        actions.add(
            DoctorRecommendedAction(
                id = "router_sqm",
                title = "Apply Router SQM (CAKE Anti-Bufferbloat)",
                description = "Configures CAKE queue management at ~88% of ISP line rate with automatic config backup.",
                actionType = DoctorActionType.APPLY_OPENWRT_GAMING_SQM,
                isSupportedOnDevice = sqmSupported,
                supportReason = if (sqmSupported) {
                    "Supported on your authenticated OpenWrt router."
                } else {
                    "Unsupported on ${input.routerCompatibility.platform.displayName} (requires OpenWrt + luci-app-sqm)."
                },
                routerQosProfile = RouterQosProfile.GAMING
            )
        )

        if (!sqmSupported && input.routerCompatibility.portalUrl != null) {
            actions.add(
                DoctorRecommendedAction(
                    id = "open_router_portal",
                    title = "Open Local Router Admin Portal",
                    description = "Opens ${input.routerCompatibility.portalUrl} in WiFiX Browser to change Wi-Fi channel or built-in QoS manually.",
                    actionType = DoctorActionType.OPEN_ROUTER_PORTAL,
                    isSupportedOnDevice = true,
                    supportReason = "Supported via built-in WiFiX Browser."
                )
            )
        }

        if (bestDns != null && bestDns.provider.id != input.dnsPrefs.selectedProviderId) {
            actions.add(
                DoctorRecommendedAction(
                    id = "select_best_dns",
                    title = "Select Fastest DNS (${bestDns.provider.name})",
                    description = "Saves ${bestDns.provider.name} (${bestDns.provider.primaryIp}) and copies its Private DNS hostname for Android.",
                    actionType = DoctorActionType.SELECT_FASTEST_DNS,
                    isSupportedOnDevice = true,
                    supportReason = "Preference saved in WiFiX; Android Private DNS requires 1 paste in system settings."
                )
            )
        }

        if (input.snapshot.dualPathAvailable) {
            actions.add(
                DoctorRecommendedAction(
                    id = "profile_download",
                    title = "Activate Download Acceleration Mode",
                    description = "Sets 6x parallel HTTP Range segments and evaluates Wi-Fi + Mobile Data bonding paths.",
                    actionType = DoctorActionType.APPLY_DOWNLOAD_PROFILE,
                    isSupportedOnDevice = true,
                    supportReason = "Supported natively for HTTP Range downloads.",
                    targetProfile = OptimisationProfile.DOWNLOAD
                )
            )
        }

        if (input.ispSummary.totalTests < 3) {
            actions.add(
                DoctorRecommendedAction(
                    id = "run_speed_test",
                    title = "Run Speed & Bufferbloat Test",
                    description = "Collects real multi-stream Mbps and loaded-latency evidence against your ISP plan.",
                    actionType = DoctorActionType.RUN_SPEED_TEST,
                    isSupportedOnDevice = true,
                    supportReason = "Supported natively in WiFiX Speed Test Laboratory."
                )
            )
        }

        val healthScore = (100 - penalty).coerceIn(10, 100)
        val execSummary = when (primaryBottleneck) {
            BottleneckSource.NONE -> "Network health is strong ($healthScore/100). No critical bottlenecks detected."
            BottleneckSource.WIFI_SIGNAL_OR_CHANNEL -> "Primary issue is local Wi-Fi signal/channel quality ($healthScore/100). Improve band/channel before blaming your ISP."
            BottleneckSource.ROUTER_BUFFERBLOAT -> "Router bufferbloat under load ($healthScore/100) is causing latency spikes. Limit concurrent downloads or enable router SQM."
            BottleneckSource.ISP_UNDERDELIVERY -> "Local Wi-Fi looks fine, pointing toward ISP throughput or routing ($healthScore/100)."
            BottleneckSource.DNS_RESOLVER -> "DNS lookups are slowing page loads ($healthScore/100). Switch to the fastest benchmarked DNS resolver."
            BottleneckSource.LOCAL_CONGESTION -> "Active traffic on this device is saturating your link ($healthScore/100)."
            BottleneckSource.OFFLINE -> "Device offline."
        }

        return NetworkDoctorReport(
            healthScore = healthScore,
            primaryBottleneck = primaryBottleneck,
            executiveSummary = execSummary,
            ispDeliveryAssessment = ispAssessment,
            routerVsIspExplanation = routerVsIsp,
            findings = findings,
            actions = actions
        )
    }
}
