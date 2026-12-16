package com.wifix.app.core.wifi

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.wifix.app.core.network.ActiveTransportType
import com.wifix.app.core.network.NetworkMath
import com.wifix.app.core.network.TcpLatencyProbe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

data class WifiScanSnapshot(
    val accessPoints: List<ScannedAccessPoint> = emptyList(),
    val scanInitiated: Boolean = false,
    val note: String? = null
)

class WifiAnalyzerEngine(context: Context) {

    private val appContext = context.applicationContext
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val latencyProbe = TcpLatencyProbe()

    fun supports6Ghz(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { wifiManager.is6GHzBandSupported }.getOrDefault(false)
        } else {
            false
        }
    }

    fun supports5Ghz(): Boolean {
        return runCatching { wifiManager.is5GHzBandSupported }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun scanNearbyNetworks(triggerFreshScan: Boolean): WifiScanSnapshot {
        val hasLocation = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasLocation) {
            return WifiScanSnapshot(
                accessPoints = emptyList(),
                scanInitiated = false,
                note = "Grant Fine Location permission to scan nearby Wi-Fi channels."
            )
        }

        val started = if (triggerFreshScan) {
            runCatching { wifiManager.startScan() }.getOrDefault(false)
        } else {
            false
        }

        val rawResults = runCatching { wifiManager.scanResults }.getOrDefault(emptyList())
        val mapped = rawResults.mapNotNull { sr ->
            val freq = sr.frequency
            if (freq <= 0) return@mapNotNull null
            val ssid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                sr.wifiSsid?.toString()?.removeSurrounding("\"") ?: ""
            } else {
                sr.SSID.orEmpty()
            }.ifBlank { "<Hidden SSID>" }

            ScannedAccessPoint(
                ssid = ssid,
                bssid = sr.BSSID.orEmpty(),
                frequencyMhz = freq,
                channel = WifiOptimizationMath.frequencyToChannel(freq),
                band = NetworkMath.classifyWifiBand(freq),
                rssiDbm = sr.level,
                capabilities = sr.capabilities.orEmpty()
            )
        }.sortedByDescending { it.rssiDbm }

        val note = when {
            triggerFreshScan && !started ->
                "Showing cached Wi-Fi scan results (Android throttles active scans to 4 per 2 minutes)."
            mapped.isEmpty() ->
                "No nearby Wi-Fi networks returned. Ensure Wi-Fi and Location Services are enabled."
            else ->
                "Detected ${mapped.size} nearby access point(s)."
        }

        return WifiScanSnapshot(
            accessPoints = mapped,
            scanInitiated = started,
            note = note
        )
    }

    fun readRouterLinkDetails(wifiNetwork: Network?): RouterLinkDetails {
        val net = wifiNetwork ?: connectivityManager.activeNetwork ?: return RouterLinkDetails()
        val lp = connectivityManager.getLinkProperties(net) ?: return RouterLinkDetails()

        val ipv4Link = lp.linkAddresses.firstOrNull { it.address is Inet4Address }
        val localIp = ipv4Link?.address?.hostAddress
        val prefix = ipv4Link?.prefixLength

        val gateway = lp.routes
            .firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
            ?.gateway
            ?.hostAddress
            ?: lp.routes
                .firstOrNull { it.gateway is Inet4Address && it.gateway?.isAnyLocalAddress == false }
                ?.gateway
                ?.hostAddress

        val dnsList = lp.dnsServers.mapNotNull { it.hostAddress }

        return RouterLinkDetails(
            gatewayIp = gateway,
            localIpv4 = localIp,
            subnetPrefixLength = prefix,
            dnsServers = dnsList,
            interfaceName = lp.interfaceName
        )
    }

    suspend fun runDiagnostics(
        wifiNetwork: Network?,
        gatewayIp: String?,
        wifiRssiDbm: Int?
    ): WifiDiagnosticsResult = withContext(Dispatchers.IO) {
        val gwPing = if (!gatewayIp.isNullOrBlank()) {
            measureGatewayPingMs(gatewayIp, wifiNetwork)
        } else {
            null
        }

        val internetReport = latencyProbe.measure(
            host = "1.1.1.1",
            port = 443,
            samples = 6,
            timeoutMs = 2_000,
            network = wifiNetwork,
            transport = ActiveTransportType.WIFI
        )

        val internetPing = internetReport.averageRttMs
        val jitter = internetReport.jitterMs
        val loss = internetReport.lossPercent
        val stability = NetworkMath.calculateStabilityScore(
            isValidated = internetPing != null,
            lossPercent = loss,
            jitterMs = jitter,
            averageRttMs = internetPing,
            wifiRssiDbm = wifiRssiDbm
        )

        val diagnosis = when {
            internetPing == null && gwPing != null ->
                "Router ($gatewayIp) responded in ${String.format("%.1f", gwPing)} ms, but Internet (1.1.1.1) timed out. Likely ISP/WAN outage."
            internetPing == null ->
                "Neither router nor internet responded. Check Wi-Fi association."
            gwPing != null && gwPing > 25.0 ->
                "High local Wi-Fi latency to router (${String.format("%.1f", gwPing)} ms). Signal interference or channel congestion is likely."
            gwPing != null && internetPing - gwPing > 90.0 ->
                "Local Wi-Fi hop is fast (${String.format("%.1f", gwPing)} ms), but ISP latency is elevated (${String.format("%.1f", internetPing)} ms)."
            loss > 0f ->
                "Detected ${String.format("%.0f%%", loss)} probe loss. Check Wi-Fi signal strength or router stability."
            else ->
                "Wi-Fi hop and internet routing are both healthy."
        }

        WifiDiagnosticsResult(
            gatewayPingMs = gwPing,
            internetPingMs = internetPing,
            jitterMs = jitter,
            packetLossPercent = loss,
            stabilityScore = stability,
            diagnosis = diagnosis
        )
    }

    private fun measureGatewayPingMs(gatewayIp: String, network: Network?): Double? {
        val ports = listOf(80, 443, 53)
        val samples = mutableListOf<Double>()

        for (port in ports) {
            repeat(2) {
                val sock = runCatching { network?.socketFactory?.createSocket() ?: Socket() }.getOrNull()
                if (sock != null) {
                    try {
                        val startNs = System.nanoTime()
                        sock.connect(InetSocketAddress(gatewayIp, port), 800)
                        samples.add((System.nanoTime() - startNs) / 1_000_000.0)
                    } catch (_: Exception) {
                    } finally {
                        runCatching { sock.close() }
                    }
                }
            }
            if (samples.isNotEmpty()) break
        }

        if (samples.isNotEmpty()) return samples.average()

        // Fallback: Java InetAddress.isReachable (uses ICMP or TCP port 7)
        return runCatching {
            val addr = network?.getByName(gatewayIp) ?: InetAddress.getByName(gatewayIp)
            val startNs = System.nanoTime()
            if (addr.isReachable(1_000)) {
                (System.nanoTime() - startNs) / 1_000_000.0
            } else {
                null
            }
        }.getOrNull()
    }
}
