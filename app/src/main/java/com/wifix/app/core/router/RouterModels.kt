package com.wifix.app.core.router

enum class RouterPlatform(val displayName: String) {
    UNKNOWN("Not Probed"),
    OPENWRT_UBUS("OpenWrt (ubus JSON-RPC)"),
    XIAOMI_MIWIFI("Xiaomi / MiWiFi Router (Read-Only)"),
    JIO_GATEWAY("JioFiber / AirFiber Gateway (Read-Only)"),
    MIKROTIK_REST("MikroTik RouterOS REST"),
    ASUSWRT_DETECTED("AsusWRT (Read-Only Detected)"),
    GENERIC_READONLY("Standard / ISP Router (Read-Only)")
}

enum class RouterQosProfile(
    val id: String,
    val title: String,
    val subtitle: String,
    val qdisc: String,
    val script: String
) {
    GAMING(
        id = "gaming",
        title = "Gaming Priority",
        subtitle = "CAKE + piece_of_cake.qos tuned for minimal bufferbloat and jitter",
        qdisc = "cake",
        script = "piece_of_cake.qos"
    ),
    BALANCED(
        id = "balanced",
        title = "Balanced Profile",
        subtitle = "FQ-CoDel + simple.qos for fair sharing across all home devices",
        qdisc = "fq_codel",
        script = "simple.qos"
    ),
    PERSONAL_PRIORITY(
        id = "personal_priority",
        title = "Personal Device Priority",
        subtitle = "CAKE DiffServ4 + per-device rate limits prioritizing your selected devices",
        qdisc = "cake",
        script = "piece_of_cake.qos"
    )
}

enum class DevicePriorityTier(val label: String, val multiplierPercent: Int) {
    HIGH("High Priority", 100),
    MEDIUM("Medium Priority", 60),
    LOW("Low Priority", 25)
}

data class RouterClientDevice(
    val hostname: String,
    val ipAddress: String,
    val macAddress: String,
    val priority: DevicePriorityTier = DevicePriorityTier.MEDIUM,
    val downloadLimitKbps: Int = 0,
    val uploadLimitKbps: Int = 0
)

data class RouterCompatibilityReport(
    val host: String = "",
    val portalUrl: String? = null,
    val platform: RouterPlatform = RouterPlatform.UNKNOWN,
    val isReachable: Boolean = false,
    val supportsApiAuth: Boolean = false,
    val supportsSqm: Boolean = false,
    val supportsDeviceQos: Boolean = false,
    val supportsClientList: Boolean = false,
    val serverBanner: String? = null,
    val modelInfo: String? = null,
    val summary: String = "Tap Detect API to probe your connected Wi-Fi router safely."
)

data class RouterActionResult(
    val success: Boolean,
    val message: String,
    val backupId: Long? = null
)
