package com.wifix.app.ui.router

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wifix.app.core.network.NetworkSnapshot
import com.wifix.app.core.router.DevicePriorityTier
import com.wifix.app.core.router.RouterClientDevice
import com.wifix.app.core.router.RouterCompatibilityReport
import com.wifix.app.core.router.RouterManagementClient
import com.wifix.app.core.router.RouterQosProfile
import com.wifix.app.core.router.SqmConfigSnapshot
import com.wifix.app.core.security.RouterConnectionConfig
import com.wifix.app.core.security.RouterCredentialStore
import com.wifix.app.core.wifi.WifiAnalyzerEngine
import com.wifix.app.data.db.RouterBackupEntity
import com.wifix.app.data.db.WiFiXDatabase
import com.wifix.app.data.prefs.IspPlanConfig
import com.wifix.app.data.prefs.IspPlanStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RouterUiState(
    val config: RouterConnectionConfig = RouterConnectionConfig(),
    val ispPlan: IspPlanConfig = IspPlanConfig(),
    val detectedGatewayIp: String? = null,
    val isBusy: Boolean = false,
    val isAuthenticated: Boolean = false,
    val sessionToken: String? = null,
    val compatibility: RouterCompatibilityReport = RouterCompatibilityReport(),
    val currentSqm: SqmConfigSnapshot? = null,
    val clients: List<RouterClientDevice> = emptyList(),
    val backups: List<RouterBackupEntity> = emptyList(),
    val actionNote: String? = null,
    val isError: Boolean = false
)

class RouterViewModel(application: Application) : AndroidViewModel(application) {

    private val db = WiFiXDatabase.getInstance(application)
    private val dao = db.wifiRouterDao()
    private val credStore = RouterCredentialStore(application)
    private val ispStore = IspPlanStore(application)
    private val wifiAnalyzer = WifiAnalyzerEngine(application)
    private val client = RouterManagementClient(dao)

    private val _uiState = MutableStateFlow(RouterUiState())
    val uiState: StateFlow<RouterUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                credStore.configFlow,
                ispStore.planFlow,
                dao.observeRouterBackups()
            ) { config, plan, backups ->
                Triple(config, plan, backups)
            }.collect { (config, plan, backups) ->
                _uiState.update { state ->
                    state.copy(
                        config = config,
                        ispPlan = plan,
                        backups = backups
                    )
                }
            }
        }
    }

    fun refreshGatewayDetection(snapshot: NetworkSnapshot) {
        val link = wifiAnalyzer.readRouterLinkDetails(snapshot.wifi.networkHandle)
        val gw = link.gatewayIp
        _uiState.update { it.copy(detectedGatewayIp = gw) }

        // Auto-adopt live Wi-Fi gateway when still on factory default 192.168.1.1 without a saved password
        val curConfig = _uiState.value.config
        if (!gw.isNullOrBlank() && curConfig.host == "192.168.1.1" && curConfig.password.isEmpty() && gw != "192.168.1.1") {
            saveConnectionConfig(curConfig.copy(host = gw, port = 80, useHttps = false))
        }
    }

    fun saveConnectionConfig(config: RouterConnectionConfig) {
        viewModelScope.launch {
            credStore.saveConfig(config)
            _uiState.update {
                it.copy(
                    actionNote = "Router connection saved (${if (config.useHttps) "https" else "http"}://${config.host}:${config.port}).",
                    isError = false
                )
            }
        }
    }

    fun detectCompatibility(snapshot: NetworkSnapshot) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, actionNote = "Probing HTTP (80) and HTTPS (443)...", isError = false) }
            val currentConfig = _uiState.value.config
            val report = client.detectCompatibility(
                config = currentConfig,
                wifiNetwork = snapshot.wifi.networkHandle
            )
            // If fallback scheme succeeded, align stored scheme/port cleanly
            if (report.isReachable && report.portalUrl != null) {
                val detectedHttps = report.portalUrl.startsWith("https://")
                if (detectedHttps != currentConfig.useHttps) {
                    credStore.saveConfig(
                        currentConfig.copy(
                            useHttps = detectedHttps,
                            port = if (detectedHttps) 443 else 80
                        )
                    )
                }
            }
            _uiState.update {
                it.copy(
                    isBusy = false,
                    compatibility = report,
                    isAuthenticated = false,
                    sessionToken = null,
                    actionNote = null,
                    isError = !report.isReachable
                )
            }
        }
    }

    fun connectAndSync(snapshot: NetworkSnapshot) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, actionNote = "Authenticating with local router...", isError = false) }
            val sync = client.authenticateAndSyncOpenWrt(
                config = _uiState.value.config,
                wifiNetwork = snapshot.wifi.networkHandle
            )
            _uiState.update {
                it.copy(
                    isBusy = false,
                    isAuthenticated = sync.authenticated,
                    sessionToken = sync.sessionToken,
                    compatibility = sync.compatibility,
                    clients = sync.clients,
                    currentSqm = sync.currentSqm,
                    actionNote = if (sync.statusNote != sync.compatibility.summary) sync.statusNote else null,
                    isError = !sync.authenticated
                )
            }
        }
    }

    fun applyQosProfile(profile: RouterQosProfile, snapshot: NetworkSnapshot) {
        val state = _uiState.value
        val token = state.sessionToken ?: return
        if (state.isBusy || !state.compatibility.supportsSqm) return

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, actionNote = "Backing up & applying ${profile.title}...", isError = false) }
            val res = client.applyOpenWrtQosProfile(
                config = state.config,
                sessionToken = token,
                profile = profile,
                ispDownloadMbps = state.ispPlan.subscribedDownloadMbps,
                ispUploadMbps = state.ispPlan.subscribedUploadMbps,
                existingSqm = state.currentSqm,
                wifiNetwork = snapshot.wifi.networkHandle
            )
            _uiState.update {
                it.copy(
                    isBusy = false,
                    actionNote = res.message,
                    isError = !res.success
                )
            }
        }
    }

    fun applyDevicePolicy(
        device: RouterClientDevice,
        priority: DevicePriorityTier,
        downloadKbps: Int,
        uploadKbps: Int,
        snapshot: NetworkSnapshot
    ) {
        val state = _uiState.value
        val token = state.sessionToken ?: return
        if (state.isBusy || !state.compatibility.supportsDeviceQos) return

        val updatedDevice = device.copy(
            priority = priority,
            downloadLimitKbps = downloadKbps,
            uploadLimitKbps = uploadKbps
        )
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, actionNote = "Updating device QoS for ${device.hostname}...", isError = false) }
            val res = client.applyDeviceBandwidthPolicy(
                config = state.config,
                sessionToken = token,
                device = updatedDevice,
                wifiNetwork = snapshot.wifi.networkHandle
            )
            _uiState.update { cur ->
                cur.copy(
                    isBusy = false,
                    clients = cur.clients.map { if (it.ipAddress == device.ipAddress) updatedDevice else it },
                    actionNote = res.message,
                    isError = !res.success
                )
            }
        }
    }

    fun createManualBackup(snapshot: NetworkSnapshot) {
        val state = _uiState.value
        val token = state.sessionToken ?: return
        if (state.isBusy || !state.compatibility.supportsSqm) return

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, actionNote = "Saving router backup...", isError = false) }
            val res = client.backupCurrentSqmConfig(
                config = state.config,
                sessionToken = token,
                label = "Manual SQM backup",
                wifiNetwork = snapshot.wifi.networkHandle
            )
            _uiState.update { it.copy(isBusy = false, actionNote = res.message, isError = !res.success) }
        }
    }

    fun rollbackBackup(backupId: Long, snapshot: NetworkSnapshot) {
        val state = _uiState.value
        val token = state.sessionToken ?: return
        if (state.isBusy) return

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, actionNote = "Rolling back router configuration...", isError = false) }
            val res = client.rollbackFromBackup(
                config = state.config,
                sessionToken = token,
                backupId = backupId,
                wifiNetwork = snapshot.wifi.networkHandle
            )
            _uiState.update { it.copy(isBusy = false, actionNote = res.message, isError = !res.success) }
        }
    }

    fun deleteBackup(backupId: Long) {
        viewModelScope.launch { dao.deleteRouterBackupById(backupId) }
    }
}
