package com.wifix.app.core.bonding

import android.net.Network

enum class BondingPathId(val code: Byte, val label: String) {
    WIFI(1, "Wi-Fi"),
    CELLULAR(2, "Mobile Data")
}

data class DualNetworkHandles(
    val wifiNetwork: Network? = null,
    val cellularNetwork: Network? = null,
    val wifiValidated: Boolean = false,
    val cellularValidated: Boolean = false,
    val isAcquiring: Boolean = false,
    val statusNote: String = "Standby (cellular lease released to save battery)"
) {
    val bothReady: Boolean
        get() = wifiNetwork != null && cellularNetwork != null
}

data class PathBenchmark(
    val path: BondingPathId,
    val isAvailable: Boolean = false,
    val rttMs: Double? = null,
    val jitterMs: Double? = null,
    val estimatedMbps: Double = 0.0,
    val score: Double = 0.0,
    val error: String? = null
)

data class BondingAllocationPlan(
    val wifiWeightPercent: Int = 100,
    val cellularWeightPercent: Int = 0,
    val wifiWorkerCount: Int = 4,
    val cellularWorkerCount: Int = 0,
    val primaryPath: BondingPathId = BondingPathId.WIFI,
    val dualPathEnabled: Boolean = false,
    val summary: String = "Single-path mode"
)

data class RelayProbeResult(
    val isProbing: Boolean = false,
    val wifiReachable: Boolean = false,
    val wifiRttMs: Double? = null,
    val cellularReachable: Boolean = false,
    val cellularRttMs: Double? = null,
    val message: String? = null
)

data class BondingTunnelStats(
    val isRunning: Boolean = false,
    val sessionId: Int = 0,
    val wifiActive: Boolean = false,
    val cellularActive: Boolean = false,
    val wifiPacketsTx: Long = 0L,
    val wifiPacketsRx: Long = 0L,
    val cellularPacketsTx: Long = 0L,
    val cellularPacketsRx: Long = 0L,
    val wifiBytesTotal: Long = 0L,
    val cellularBytesTotal: Long = 0L,
    val statusMessage: String = "Tunnel stopped",
    val errorMessage: String? = null
)
