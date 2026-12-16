package com.wifix.app.core.wifi

import com.wifix.app.core.network.WifiBand
import kotlin.math.abs
import kotlin.math.roundToInt

data class ScannedAccessPoint(
    val ssid: String,
    val bssid: String,
    val frequencyMhz: Int,
    val channel: Int,
    val band: WifiBand,
    val rssiDbm: Int,
    val capabilities: String
)

data class ChannelCongestionScore(
    val band: WifiBand,
    val channel: Int,
    val apCount: Int,
    val overlappingCount: Int,
    val congestionPercent: Int,
    val strongestRssiDbm: Int?
)

data class BandCongestionReport(
    val band: WifiBand,
    val totalAps: Int,
    val channels: List<ChannelCongestionScore>,
    val recommendedChannel: Int?,
    val summary: String
)

data class RouterLinkDetails(
    val gatewayIp: String? = null,
    val localIpv4: String? = null,
    val subnetPrefixLength: Int? = null,
    val dnsServers: List<String> = emptyList(),
    val interfaceName: String? = null
)

data class WifiDiagnosticsResult(
    val gatewayPingMs: Double? = null,
    val internetPingMs: Double? = null,
    val jitterMs: Double? = null,
    val packetLossPercent: Float = 0f,
    val stabilityScore: Int = 0,
    val diagnosis: String = "Tap Run Diagnostics to measure router vs ISP latency."
)

data class NetworkSwitchAdvice(
    val recommendation: String,
    val detail: String,
    val preferMobile: Boolean
)

object WifiOptimizationMath {

    /**
     * Exact IEEE 802.11 frequency (MHz) to channel number mapping for 2.4 GHz, 5 GHz, and 6 GHz.
     */
    fun frequencyToChannel(frequencyMhz: Int): Int {
        return when {
            frequencyMhz == 2484 -> 14
            frequencyMhz in 2412..2472 -> ((frequencyMhz - 2412) / 5) + 1
            frequencyMhz in 5160..5885 -> (frequencyMhz - 5000) / 5
            frequencyMhz == 5935 -> 2
            frequencyMhz in 5955..7115 -> ((frequencyMhz - 5955) / 5) + 1
            else -> 0
        }
    }

    fun signalQualityLabel(rssiDbm: Int?): String {
        if (rssiDbm == null) return "Unknown"
        return when {
            rssiDbm >= -55 -> "Excellent"
            rssiDbm >= -67 -> "Good"
            rssiDbm >= -75 -> "Fair"
            rssiDbm >= -84 -> "Weak"
            else -> "Poor"
        }
    }

    fun signalPercent(rssiDbm: Int?): Int {
        if (rssiDbm == null) return 0
        return (((rssiDbm + 95).toDouble() / 55.0) * 100.0).roundToInt().coerceIn(0, 100)
    }

    /**
     * Analyzes channel congestion across a specific band.
     * For 2.4 GHz, factors in both co-channel and adjacent overlapping channels (|chA - chB| <= 4)
     * weighted by RSSI strength, and recommends the cleanest non-overlapping channel (1, 6, or 11).
     */
    fun analyzeBandCongestion(
        band: WifiBand,
        aps: List<ScannedAccessPoint>
    ): BandCongestionReport {
        val bandAps = aps.filter { it.band == band && it.channel > 0 }
        val candidateChannels = when (band) {
            WifiBand.BAND_2_4_GHZ -> (1..13).toList()
            WifiBand.BAND_5_GHZ -> {
                val base = listOf(36, 40, 44, 48, 52, 56, 60, 64, 100, 104, 108, 112, 116, 132, 136, 140, 149, 153, 157, 161, 165)
                (base + bandAps.map { it.channel }).distinct().sorted()
            }
            WifiBand.BAND_6_GHZ -> {
                val base = listOf(1, 5, 9, 13, 17, 21, 25, 29, 33, 37, 45, 53, 61, 69)
                (base + bandAps.map { it.channel }).distinct().sorted()
            }
            WifiBand.UNKNOWN -> emptyList()
        }

        if (candidateChannels.isEmpty()) {
            return BandCongestionReport(
                band = band,
                totalAps = 0,
                channels = emptyList(),
                recommendedChannel = null,
                summary = "Band unavailable."
            )
        }

        val scores = candidateChannels.map { ch ->
            var loadWeight = 0.0
            var exactCount = 0
            var overlapCount = 0
            var strongest: Int? = null

            bandAps.forEach { ap ->
                val diff = abs(ap.channel - ch)
                val strengthWeight = ((ap.rssiDbm + 100).coerceIn(5, 70)) / 70.0
                if (diff == 0) {
                    exactCount++
                    loadWeight += 1.0 * strengthWeight
                    if (strongest == null || ap.rssiDbm > strongest!!) strongest = ap.rssiDbm
                } else if (band == WifiBand.BAND_2_4_GHZ && diff in 1..4) {
                    overlapCount++
                    val overlapFactor = (5 - diff) / 5.0
                    loadWeight += overlapFactor * 0.75 * strengthWeight
                }
            }

            // Normalize load into 0..100 congestion score
            val congestionPct = ((loadWeight / 3.5) * 100.0).roundToInt().coerceIn(0, 100)
            ChannelCongestionScore(
                band = band,
                channel = ch,
                apCount = exactCount,
                overlappingCount = overlapCount,
                congestionPercent = congestionPct,
                strongestRssiDbm = strongest
            )
        }

        val recommended = when (band) {
            WifiBand.BAND_2_4_GHZ -> {
                scores.filter { it.channel in listOf(1, 6, 11) }
                    .minByOrNull { it.congestionPercent }
                    ?.channel ?: 1
            }
            else -> {
                scores.minByOrNull { it.congestionPercent }?.channel
            }
        }

        val summary = if (bandAps.isEmpty()) {
            "No nearby ${band.label} access points detected in last scan."
        } else {
            val bestScore = scores.firstOrNull { it.channel == recommended }
            val bestPct = bestScore?.congestionPercent ?: 0
            "${bandAps.size} AP(s) on ${band.label}. Cleanest recommended channel: Ch $recommended ($bestPct% load)."
        }

        return BandCongestionReport(
            band = band,
            totalAps = bandAps.size,
            channels = scores,
            recommendedChannel = recommended,
            summary = summary
        )
    }

    /**
     * Generates grounded Wi-Fi vs Mobile Data switching advice from live radio metrics + historical speed tests.
     */
    fun buildSwitchAdvice(
        wifiConnected: Boolean,
        wifiRssiDbm: Int?,
        wifiBand: WifiBand,
        wifiAvgMbps: Double?,
        mobileConnected: Boolean,
        mobileGen: String,
        mobileAvgMbps: Double?
    ): NetworkSwitchAdvice {
        if (!wifiConnected && mobileConnected) {
            return NetworkSwitchAdvice(
                recommendation = "Using Mobile Data ($mobileGen)",
                detail = "Wi-Fi is disconnected. Connect to a 5 GHz or 6 GHz Wi-Fi network for unmetered stability.",
                preferMobile = true
            )
        }
        if (!wifiConnected && !mobileConnected) {
            return NetworkSwitchAdvice(
                recommendation = "Offline",
                detail = "Neither Wi-Fi nor Mobile Data is active.",
                preferMobile = false
            )
        }

        val weakWifi = wifiRssiDbm != null && wifiRssiDbm < -78
        if (weakWifi && mobileConnected) {
            return NetworkSwitchAdvice(
                recommendation = "Consider Switching to Mobile Data ($mobileGen)",
                detail = "Wi-Fi signal is weak ($wifiRssiDbm dBm on ${wifiBand.label}), which increases retries and latency. Move closer to the router or switch to $mobileGen.",
                preferMobile = true
            )
        }

        if (wifiAvgMbps != null && mobileAvgMbps != null && mobileAvgMbps > wifiAvgMbps * 1.6 && mobileConnected) {
            return NetworkSwitchAdvice(
                recommendation = "Mobile Data Measured Faster (Metered)",
                detail = "Historical average: Mobile ${String.format("%.1f", mobileAvgMbps)} Mbps vs Wi-Fi ${String.format("%.1f", wifiAvgMbps)} Mbps. Use Mobile Data or Wi-Fi + Mobile Bonding for urgent large downloads.",
                preferMobile = true
            )
        }

        if (wifiBand == WifiBand.BAND_2_4_GHZ && (wifiRssiDbm ?: -90) >= -68) {
            return NetworkSwitchAdvice(
                recommendation = "Stay on Wi-Fi (Upgrade to 5 GHz if available)",
                detail = "Connected on 2.4 GHz ($wifiRssiDbm dBm). If your router broadcasts 5 GHz or 6 GHz, switching bands usually cuts interference and raises throughput.",
                preferMobile = false
            )
        }

        return NetworkSwitchAdvice(
            recommendation = "Stay on Wi-Fi (${wifiBand.label})",
            detail = "Wi-Fi signal (${wifiRssiDbm ?: "--"} dBm) is healthy and unmetered.",
            preferMobile = false
        )
    }
}
