package com.wifix.app.core.automation

import com.wifix.app.core.router.RouterQosProfile

enum class OptimisationProfile(
    val id: String,
    val displayName: String,
    val summary: String,
    val recommendedThreads: Int,
    val maxConcurrentDownloads: Int,
    val preferredRouterProfile: RouterQosProfile?
) {
    BALANCED(
        id = "balanced",
        displayName = "Balanced Mode",
        summary = "Optimises stability, releases idle dual-path cellular leases, and avoids unnecessary background load.",
        recommendedThreads = 4,
        maxConcurrentDownloads = 2,
        preferredRouterProfile = RouterQosProfile.BALANCED
    ),
    GAMING(
        id = "gaming",
        displayName = "Gaming Mode",
        summary = "Prioritises low latency and jitter, throttles parallel download concurrency, and applies OpenWrt Gaming SQM if available.",
        recommendedThreads = 1,
        maxConcurrentDownloads = 1,
        preferredRouterProfile = RouterQosProfile.GAMING
    ),
    DOWNLOAD(
        id = "download",
        displayName = "Download Mode",
        summary = "Raises parallel HTTP Range threads to 6x, allows up to 3 concurrent transfers, and enables Wi-Fi + Mobile path readiness.",
        recommendedThreads = 6,
        maxConcurrentDownloads = 3,
        preferredRouterProfile = null
    ),
    STREAMING(
        id = "streaming",
        displayName = "Streaming Stability Mode",
        summary = "Caps background download aggression (2x threads) to keep steady throughput and prevent video rebuffering.",
        recommendedThreads = 2,
        maxConcurrentDownloads = 1,
        preferredRouterProfile = RouterQosProfile.BALANCED
    ),
    WORK_PRIORITY(
        id = "work_priority",
        displayName = "Work Priority Mode",
        summary = "Balances steady calls and browsing with conservative 2x downloads and DNS/latency health checks.",
        recommendedThreads = 2,
        maxConcurrentDownloads = 1,
        preferredRouterProfile = RouterQosProfile.BALANCED
    ),
    PERSONAL_PRIORITY(
        id = "personal_priority",
        displayName = "Personal Priority Mode",
        summary = "Prioritises selected personal devices using supported OpenWrt router QoS/SQM controls.",
        recommendedThreads = 4,
        maxConcurrentDownloads = 2,
        preferredRouterProfile = RouterQosProfile.PERSONAL_PRIORITY
    );

    companion object {
        fun fromId(id: String?): OptimisationProfile {
            return entries.firstOrNull { it.id == id } ?: BALANCED
        }
    }
}

data class AutomationConfig(
    val activeProfile: OptimisationProfile = OptimisationProfile.BALANCED,
    val healthMonitorEnabled: Boolean = false,
    val outageAlertsEnabled: Boolean = false,
    val scheduleEnabled: Boolean = false,
    val scheduledProfile: OptimisationProfile = OptimisationProfile.GAMING,
    val scheduleHour24: Int = 20,
    val scheduleMinute: Int = 0,
    val lastHealthCheckStatus: String = "Background health monitor idle",
    val lastHealthCheckMs: Long = 0L
)
