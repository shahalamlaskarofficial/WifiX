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
        summary = "Balanced speed & battery; releases idle cellular leases.",
        recommendedThreads = 4,
        maxConcurrentDownloads = 2,
        preferredRouterProfile = RouterQosProfile.BALANCED
    ),
    GAMING(
        id = "gaming",
        displayName = "Gaming Mode",
        summary = "Low latency & jitter; caps downloads to 1 stream + OpenWrt CAKE SQM.",
        recommendedThreads = 1,
        maxConcurrentDownloads = 1,
        preferredRouterProfile = RouterQosProfile.GAMING
    ),
    DOWNLOAD(
        id = "download",
        displayName = "Download Mode",
        summary = "6x parallel HTTP Range threads and up to 3 concurrent downloads.",
        recommendedThreads = 6,
        maxConcurrentDownloads = 3,
        preferredRouterProfile = null
    ),
    STREAMING(
        id = "streaming",
        displayName = "Streaming Stability Mode",
        summary = "Caps background downloads (2x) for smooth buffer-free streaming.",
        recommendedThreads = 2,
        maxConcurrentDownloads = 1,
        preferredRouterProfile = RouterQosProfile.BALANCED
    ),
    WORK_PRIORITY(
        id = "work_priority",
        displayName = "Work Priority Mode",
        summary = "Steady video calls and browsing with conservative 2x downloads.",
        recommendedThreads = 2,
        maxConcurrentDownloads = 1,
        preferredRouterProfile = RouterQosProfile.BALANCED
    ),
    PERSONAL_PRIORITY(
        id = "personal_priority",
        displayName = "Personal Priority Mode",
        summary = "Prioritises personal devices via supported OpenWrt QoS.",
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
