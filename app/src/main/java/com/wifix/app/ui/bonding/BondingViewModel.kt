package com.wifix.app.ui.bonding

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wifix.app.core.bonding.BondingAllocationPlan
import com.wifix.app.core.bonding.BondingPathId
import com.wifix.app.core.bonding.BondingTunnelStats
import com.wifix.app.core.bonding.DualNetworkAcquisitionManager
import com.wifix.app.core.bonding.DualNetworkHandles
import com.wifix.app.core.bonding.PathBenchmark
import com.wifix.app.core.bonding.RelayProbeResult
import com.wifix.app.core.bonding.SmartBondingEngine
import com.wifix.app.core.bonding.WiFiXBondingVpnService
import com.wifix.app.core.security.RelayServerConfig
import com.wifix.app.core.security.SecureTokenStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BondingUiState(
    val leaseHeldByScreen: Boolean = false,
    val handles: DualNetworkHandles = DualNetworkHandles(),
    val isBenchmarking: Boolean = false,
    val wifiBenchmark: PathBenchmark = PathBenchmark(BondingPathId.WIFI),
    val cellularBenchmark: PathBenchmark = PathBenchmark(BondingPathId.CELLULAR),
    val allocationPlan: BondingAllocationPlan = BondingAllocationPlan(),
    val relayConfig: RelayServerConfig = RelayServerConfig(),
    val relayProbe: RelayProbeResult = RelayProbeResult(),
    val tunnelStats: BondingTunnelStats = BondingTunnelStats(),
    val statusNotice: String? = null
)

class BondingViewModel(application: Application) : AndroidViewModel(application) {

    private val acquisition = DualNetworkAcquisitionManager.getInstance(application)
    private val bondingEngine = SmartBondingEngine()
    private val tokenStore = SecureTokenStore(application)

    private val _uiState = MutableStateFlow(BondingUiState())
    val uiState: StateFlow<BondingUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                acquisition.handles,
                tokenStore.configFlow,
                WiFiXBondingVpnService.stats
            ) { handles, config, tunnelStats ->
                Triple(handles, config, tunnelStats)
            }.collect { (handles, config, tunnelStats) ->
                _uiState.update { state ->
                    state.copy(
                        handles = handles,
                        relayConfig = config,
                        tunnelStats = tunnelStats
                    )
                }
            }
        }
    }

    fun toggleDualPathLease(enable: Boolean) {
        val current = _uiState.value.leaseHeldByScreen
        if (enable && !current) {
            val acquired = acquisition.acquireLease()
            _uiState.update {
                it.copy(
                    leaseHeldByScreen = acquired,
                    statusNotice = if (acquired) {
                        "Dual-path lease active. Android will hold Mobile Data awake alongside Wi-Fi."
                    } else {
                        "Failed to request dual-path lease."
                    }
                )
            }
        } else if (!enable && current) {
            acquisition.releaseLease()
            _uiState.update {
                it.copy(
                    leaseHeldByScreen = false,
                    statusNotice = "Dual-path lease released to conserve battery."
                )
            }
        }
    }

    fun runDualPathBenchmark() {
        if (_uiState.value.isBenchmarking) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBenchmarking = true,
                    statusNotice = "Measuring Wi-Fi and Mobile Data independently..."
                )
            }

            var temporaryLease = false
            if (!_uiState.value.leaseHeldByScreen) {
                temporaryLease = acquisition.acquireLease()
                var waited = 0L
                while (waited < 2_500L && !acquisition.handles.value.bothReady) {
                    delay(200L)
                    waited += 200L
                }
            }

            try {
                val (wifiBench, cellBench, plan) = bondingEngine.benchmarkDualPaths(
                    handles = acquisition.handles.value,
                    maxWorkers = 6
                )
                _uiState.update {
                    it.copy(
                        isBenchmarking = false,
                        wifiBenchmark = wifiBench,
                        cellularBenchmark = cellBench,
                        allocationPlan = plan,
                        statusNotice = plan.summary
                    )
                }
            } finally {
                if (temporaryLease) {
                    acquisition.releaseLease()
                }
            }
        }
    }

    fun saveRelayConfig(host: String, udpPort: Int, preSharedToken: String) {
        viewModelScope.launch {
            tokenStore.saveConfig(
                RelayServerConfig(
                    host = host,
                    udpPort = udpPort,
                    preSharedToken = preSharedToken
                )
            )
            _uiState.update {
                it.copy(statusNotice = "Relay settings encrypted with Android Keystore and saved.")
            }
        }
    }

    fun probeRelayServer() {
        if (_uiState.value.relayProbe.isProbing) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    relayProbe = RelayProbeResult(isProbing = true, message = "Sending HMAC UDP probes...")
                )
            }

            var temporaryLease = false
            if (!_uiState.value.leaseHeldByScreen) {
                temporaryLease = acquisition.acquireLease()
                var waited = 0L
                while (waited < 2_500L && !acquisition.handles.value.bothReady) {
                    delay(200L)
                    waited += 200L
                }
            }

            try {
                val result = bondingEngine.probeRelayServer(
                    config = _uiState.value.relayConfig,
                    handles = acquisition.handles.value
                )
                _uiState.update { it.copy(relayProbe = result) }
            } finally {
                if (temporaryLease) {
                    acquisition.releaseLease()
                }
            }
        }
    }

    fun startRelayVpnTunnel() {
        val weight = _uiState.value.allocationPlan.wifiWeightPercent.coerceIn(15, 85)
        WiFiXBondingVpnService.startService(getApplication(), weight)
    }

    fun stopRelayVpnTunnel() {
        WiFiXBondingVpnService.stopService(getApplication())
    }

    override fun onCleared() {
        super.onCleared()
        if (_uiState.value.leaseHeldByScreen) {
            acquisition.releaseLease()
        }
    }
}
