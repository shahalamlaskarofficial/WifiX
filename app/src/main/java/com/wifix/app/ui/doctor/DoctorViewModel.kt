package com.wifix.app.ui.doctor

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wifix.app.core.automation.AutomationConfig
import com.wifix.app.core.automation.AutomationScheduler
import com.wifix.app.core.automation.OptimisationProfile
import com.wifix.app.core.bonding.DualNetworkAcquisitionManager
import com.wifix.app.core.doctor.DoctorRecommendedAction
import com.wifix.app.core.doctor.NetworkDoctorEngine
import com.wifix.app.core.doctor.NetworkDoctorInput
import com.wifix.app.core.doctor.NetworkDoctorReport
import com.wifix.app.core.network.AppBandwidthUsage
import com.wifix.app.core.network.AppUsageMonitor
import com.wifix.app.data.prefs.AutomationPrefsStore
import com.wifix.app.data.prefs.DownloadPrefsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DoctorTab(val label: String) {
    DIAGNOSTICS("AI Doctor"),
    AUTOMATION("Smart Profiles"),
    APP_USAGE("App Usage")
}

data class DoctorUiState(
    val selectedTab: DoctorTab = DoctorTab.DIAGNOSTICS,
    val isAnalyzing: Boolean = false,
    val report: NetworkDoctorReport? = null,
    val automationConfig: AutomationConfig = AutomationConfig(),
    val hasUsageAccess: Boolean = false,
    val isLoadingAppUsage: Boolean = false,
    val topApps: List<AppBandwidthUsage> = emptyList(),
    val pendingApprovalAction: DoctorRecommendedAction? = null,
    val statusMessage: String? = null
)

class DoctorViewModel(application: Application) : AndroidViewModel(application) {

    private val automationStore = AutomationPrefsStore(application)
    private val downloadPrefsStore = DownloadPrefsStore(application)
    private val appUsageMonitor = AppUsageMonitor(application)

    private val _uiState = MutableStateFlow(
        DoctorUiState(hasUsageAccess = appUsageMonitor.hasUsageAccessPermission())
    )
    val uiState: StateFlow<DoctorUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            automationStore.configFlow.collect { cfg ->
                _uiState.update { it.copy(automationConfig = cfg) }
            }
        }
        refreshAppUsage()
    }

    fun selectTab(tab: DoctorTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        if (tab == DoctorTab.APP_USAGE) {
            refreshAppUsage()
        }
    }

    fun runFullDiagnosis(inputProvider: (List<AppBandwidthUsage>) -> NetworkDoctorInput) {
        if (_uiState.value.isAnalyzing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzing = true, statusMessage = null) }
            val hasUsage = appUsageMonitor.hasUsageAccessPermission()
            val apps = if (hasUsage) appUsageMonitor.queryLast24HoursTopApps(8) else emptyList()
            val input = inputProvider(apps)
            val report = NetworkDoctorEngine.diagnose(input)
            _uiState.update {
                it.copy(
                    isAnalyzing = false,
                    hasUsageAccess = hasUsage,
                    topApps = apps,
                    report = report
                )
            }
        }
    }

    fun refreshAppUsage() {
        viewModelScope.launch {
            val granted = appUsageMonitor.hasUsageAccessPermission()
            _uiState.update { it.copy(hasUsageAccess = granted, isLoadingAppUsage = granted) }
            if (granted) {
                val apps = appUsageMonitor.queryLast24HoursTopApps(10)
                _uiState.update { it.copy(isLoadingAppUsage = false, topApps = apps) }
            } else {
                _uiState.update { it.copy(isLoadingAppUsage = false, topApps = emptyList()) }
            }
        }
    }

    fun requestActionApproval(action: DoctorRecommendedAction) {
        _uiState.update { it.copy(pendingApprovalAction = action) }
    }

    fun dismissActionApproval() {
        _uiState.update { it.copy(pendingApprovalAction = null) }
    }

    fun activateProfile(profile: OptimisationProfile, onRouterProfileSync: ((OptimisationProfile) -> Unit)? = null) {
        viewModelScope.launch {
            automationStore.setActiveProfile(profile)
            val currentDl = downloadPrefsStore.settingsFlow.first()
            downloadPrefsStore.updateSettings(
                currentDl.copy(
                    defaultThreads = profile.recommendedThreads,
                    maxConcurrentDownloads = profile.maxConcurrentDownloads
                )
            )

            // Balanced mode avoids keeping idle dual-path cellular leases awake
            if (profile == OptimisationProfile.BALANCED) {
                runCatching {
                    DualNetworkAcquisitionManager.getInstance(getApplication()).releaseLease()
                }
            }

            onRouterProfileSync?.invoke(profile)
            _uiState.update {
                it.copy(
                    statusMessage = "Activated ${profile.displayName} (${profile.recommendedThreads}x download threads, max ${profile.maxConcurrentDownloads} concurrent)."
                )
            }
        }
    }

    fun updateAutomationConfig(updated: AutomationConfig) {
        viewModelScope.launch {
            automationStore.updateAutomationSettings(updated)
            AutomationScheduler.syncHealthMonitor(getApplication(), updated.healthMonitorEnabled)
            AutomationScheduler.syncSchedule(getApplication(), updated)
            _uiState.update {
                it.copy(statusMessage = "Automation rules updated and scheduled with WorkManager.")
            }
        }
    }

    fun setStatusMessage(msg: String) {
        _uiState.update { it.copy(statusMessage = msg) }
    }
}
