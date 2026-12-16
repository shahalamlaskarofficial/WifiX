package com.wifix.app.core.bonding

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicInteger

/**
 * Explicitly requests and holds BOTH TRANSPORT_WIFI and TRANSPORT_CELLULAR Network handles
 * simultaneously via ConnectivityManager.requestNetwork() (requires CHANGE_NETWORK_STATE).
 *
 * Uses reference counting so cellular radio is kept awake ONLY while active bonding
 * (multi-network download, dual-path benchmark, or relay VPN) holds a lease.
 */
class DualNetworkAcquisitionManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val leaseCount = AtomicInteger(0)
    private val lock = Any()

    private val _handles = MutableStateFlow(DualNetworkHandles())
    val handles: StateFlow<DualNetworkHandles> = _handles.asStateFlow()

    private var wifiCallback: ConnectivityManager.NetworkCallback? = null
    private var cellularCallback: ConnectivityManager.NetworkCallback? = null

    fun acquireLease(): Boolean {
        synchronized(lock) {
            val newCount = leaseCount.incrementAndGet()
            if (newCount > 1) return true

            _handles.update {
                it.copy(
                    isAcquiring = true,
                    statusNote = "Requesting simultaneous Wi-Fi and Mobile Data handles..."
                )
            }

            return try {
                val wCb = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        val caps = connectivityManager.getNetworkCapabilities(network)
                        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
                        _handles.update { cur ->
                            cur.copy(
                                wifiNetwork = network,
                                wifiValidated = validated,
                                statusNote = buildStatusNote(network, cur.cellularNetwork)
                            )
                        }
                    }

                    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                        _handles.update { cur ->
                            cur.copy(
                                wifiNetwork = network,
                                wifiValidated = validated,
                                statusNote = buildStatusNote(network, cur.cellularNetwork)
                            )
                        }
                    }

                    override fun onLost(network: Network) {
                        _handles.update { cur ->
                            if (cur.wifiNetwork == network) {
                                cur.copy(
                                    wifiNetwork = null,
                                    wifiValidated = false,
                                    statusNote = buildStatusNote(null, cur.cellularNetwork)
                                )
                            } else cur
                        }
                    }
                }

                val cCb = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        val caps = connectivityManager.getNetworkCapabilities(network)
                        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
                        _handles.update { cur ->
                            cur.copy(
                                cellularNetwork = network,
                                cellularValidated = validated,
                                statusNote = buildStatusNote(cur.wifiNetwork, network)
                            )
                        }
                    }

                    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                        _handles.update { cur ->
                            cur.copy(
                                cellularNetwork = network,
                                cellularValidated = validated,
                                statusNote = buildStatusNote(cur.wifiNetwork, network)
                            )
                        }
                    }

                    override fun onLost(network: Network) {
                        _handles.update { cur ->
                            if (cur.cellularNetwork == network) {
                                cur.copy(
                                    cellularNetwork = null,
                                    cellularValidated = false,
                                    statusNote = buildStatusNote(cur.wifiNetwork, null)
                                )
                            } else cur
                        }
                    }
                }

                val wifiRequest = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()

                val cellRequest = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()

                wifiCallback = wCb
                cellularCallback = cCb
                connectivityManager.requestNetwork(wifiRequest, wCb)
                connectivityManager.requestNetwork(cellRequest, cCb)
                true
            } catch (e: SecurityException) {
                leaseCount.decrementAndGet()
                _handles.value = DualNetworkHandles(
                    isAcquiring = false,
                    statusNote = "CHANGE_NETWORK_STATE permission denied: ${e.message}"
                )
                false
            } catch (e: Exception) {
                leaseCount.decrementAndGet()
                _handles.value = DualNetworkHandles(
                    isAcquiring = false,
                    statusNote = "Dual-path request failed: ${e.message}"
                )
                false
            }
        }
    }

    fun releaseLease() {
        synchronized(lock) {
            val remaining = leaseCount.decrementAndGet().coerceAtLeast(0)
            if (remaining > 0) return

            wifiCallback?.let { runCatching { connectivityManager.unregisterNetworkCallback(it) } }
            cellularCallback?.let { runCatching { connectivityManager.unregisterNetworkCallback(it) } }
            wifiCallback = null
            cellularCallback = null

            _handles.value = DualNetworkHandles(
                isAcquiring = false,
                statusNote = "Standby (cellular lease released to save battery)"
            )
        }
    }

    private fun buildStatusNote(wifi: Network?, cell: Network?): String {
        return when {
            wifi != null && cell != null -> "Both Wi-Fi and Mobile Data handles active concurrently."
            wifi != null -> "Wi-Fi active; waiting for Mobile Data (enable Mobile Data in Android settings)."
            cell != null -> "Mobile Data active; Wi-Fi not connected."
            else -> "Waiting for Wi-Fi and Mobile Data..."
        }
    }

    companion object {
        @Volatile
        private var instance: DualNetworkAcquisitionManager? = null

        fun getInstance(context: Context): DualNetworkAcquisitionManager {
            return instance ?: synchronized(this) {
                instance ?: DualNetworkAcquisitionManager(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }
}
