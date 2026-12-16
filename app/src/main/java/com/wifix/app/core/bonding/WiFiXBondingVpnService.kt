package com.wifix.app.core.bonding

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.wifix.app.MainActivity
import com.wifix.app.R
import com.wifix.app.core.security.RelayServerConfig
import com.wifix.app.core.security.SecureTokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Optional Server-Assisted Bonding VPN Service.
 *
 * Captures device IPv4 traffic via an Android TUN interface, authenticates each packet with
 * HMAC-SHA256, and multiplexes packets across separate Wi-Fi and Cellular UDP sockets bound to
 * their respective Android Network handles toward a self-hosted Go wifix-bonding-relay server.
 */
class WiFiXBondingVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunnelJob: Job? = null
    private var tunInterface: ParcelFileDescriptor? = null

    private var wifiSocket: DatagramSocket? = null
    private var cellularSocket: DatagramSocket? = null
    private var leaseAcquired = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTunnel("Tunnel stopped by user.")
            stopSelf()
            return START_NOT_STICKY
        }

        val wifiWeight = intent?.getIntExtra(EXTRA_WIFI_WEIGHT, 65)?.coerceIn(15, 85) ?: 65
        startForegroundSafe("Establishing dual-path relay tunnel...")

        tunnelJob?.cancel()
        tunnelJob = serviceScope.launch {
            runTunnelLoop(wifiWeight)
        }

        return START_NOT_STICKY
    }

    private suspend fun runTunnelLoop(wifiWeightPercent: Int) {
        val tokenStore = SecureTokenStore(applicationContext)
        val config: RelayServerConfig = tokenStore.configFlow.first()
        if (!config.isConfigured) {
            failTunnel("Relay server host and pre-shared token (12+ chars) must be saved first.")
            return
        }

        val acquisition = DualNetworkAcquisitionManager.getInstance(applicationContext)
        if (!leaseAcquired) {
            leaseAcquired = acquisition.acquireLease()
        }

        // Wait briefly for interfaces to settle
        var waitMs = 0L
        while (waitMs < 3_500L && !acquisition.handles.value.bothReady) {
            delay(250L)
            waitMs += 250L
        }

        val handles = acquisition.handles.value
        val wifiNet = handles.wifiNetwork
        val cellNet = handles.cellularNetwork
        if (wifiNet == null && cellNet == null) {
            failTunnel("No active Wi-Fi or Mobile Data network available for relay tunnel.")
            return
        }

        val sessionId = SecureRandom().nextInt().let { if (it == 0) 1 else it }

        try {
            val wSock = openBoundProtectedSocket(wifiNet)
            val cSock = openBoundProtectedSocket(cellNet)
            wifiSocket = wSock
            cellularSocket = cSock

            val wifiTargetAddr = resolveTargetAddress(wifiNet, config.host)
            val cellTargetAddr = resolveTargetAddress(cellNet, config.host)

            val wifiReady = wSock != null && wifiTargetAddr != null
            val cellReady = cSock != null && cellTargetAddr != null
            if (!wifiReady && !cellReady) {
                failTunnel("Unable to resolve relay host '${config.host}' on any active network.")
                return
            }

            // Build local TUN interface; exclude WiFiX itself so relay sockets never loop back
            val builder = Builder()
                .setSession("WiFiX Dual-Path Bonding")
                .setMtu(1380)
                .addAddress("10.88.0.2", 24)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1")
                .addDnsServer("8.8.8.8")
            runCatching { builder.addDisallowedApplication(packageName) }

            val pfd = builder.establish()
            if (pfd == null) {
                failTunnel("Android denied VPN TUN creation. Grant VPN permission and retry.")
                return
            }
            tunInterface = pfd

            val statusText = when {
                wifiReady && cellReady -> "Bonded Active (Wi-Fi + Mobile -> ${config.host}:${config.udpPort})"
                wifiReady -> "Single-Path Relay Active (Wi-Fi -> ${config.host}:${config.udpPort})"
                else -> "Single-Path Relay Active (Mobile -> ${config.host}:${config.udpPort})"
            }
            updateNotification(statusText)

            val seqCounter = AtomicInteger(1)
            val wifiTx = AtomicLong(0L)
            val wifiRx = AtomicLong(0L)
            val cellTx = AtomicLong(0L)
            val cellRx = AtomicLong(0L)
            val wifiBytes = AtomicLong(0L)
            val cellBytes = AtomicLong(0L)

            _stats.value = BondingTunnelStats(
                isRunning = true,
                sessionId = sessionId,
                wifiActive = wifiReady,
                cellularActive = cellReady,
                statusMessage = statusText
            )

            val tunIn = FileInputStream(pfd.fileDescriptor)
            val tunOut = FileOutputStream(pfd.fileDescriptor)
            val tunWriteLock = Any()

            // Downlink readers for Wi-Fi and Cellular sockets
            val rxJobs = mutableListOf<Job>()
            if (wifiReady && wSock != null) {
                rxJobs.add(
                    serviceScope.launch(Dispatchers.IO) {
                        val buf = ByteArray(2048)
                        val packet = DatagramPacket(buf, buf.size)
                        while (isActive && !wSock.isClosed) {
                            try {
                                wSock.receive(packet)
                                val frame = BondingPacketCodec.decodeAndVerify(
                                    packet.data,
                                    packet.length,
                                    config.preSharedToken
                                ) ?: continue
                                if (frame.sessionId != sessionId) continue
                                if (frame.flags == BondingPacketCodec.FLAG_DATA && frame.payload.isNotEmpty()) {
                                    synchronized(tunWriteLock) {
                                        tunOut.write(frame.payload)
                                    }
                                    wifiRx.incrementAndGet()
                                    wifiBytes.addAndGet(frame.payload.size.toLong())
                                }
                            } catch (_: Exception) {
                                if (!isActive || wSock.isClosed) break
                            }
                        }
                    }
                )
            }

            if (cellReady && cSock != null) {
                rxJobs.add(
                    serviceScope.launch(Dispatchers.IO) {
                        val buf = ByteArray(2048)
                        val packet = DatagramPacket(buf, buf.size)
                        while (isActive && !cSock.isClosed) {
                            try {
                                cSock.receive(packet)
                                val frame = BondingPacketCodec.decodeAndVerify(
                                    packet.data,
                                    packet.length,
                                    config.preSharedToken
                                ) ?: continue
                                if (frame.sessionId != sessionId) continue
                                if (frame.flags == BondingPacketCodec.FLAG_DATA && frame.payload.isNotEmpty()) {
                                    synchronized(tunWriteLock) {
                                        tunOut.write(frame.payload)
                                    }
                                    cellRx.incrementAndGet()
                                    cellBytes.addAndGet(frame.payload.size.toLong())
                                }
                            } catch (_: Exception) {
                                if (!isActive || cSock.isClosed) break
                            }
                        }
                    }
                )
            }

            // Keepalive + telemetry publisher (registers both NAT endpoints on the relay immediately)
            val keepaliveJob = serviceScope.launch(Dispatchers.IO) {
                while (isActive) {
                    if (wifiReady && wSock != null && wifiTargetAddr != null) {
                        runCatching {
                            val ka = BondingPacketCodec.encode(
                                BondingFrame(
                                    flags = BondingPacketCodec.FLAG_KEEPALIVE,
                                    pathId = BondingPathId.WIFI.code,
                                    sessionId = sessionId,
                                    sequenceNumber = seqCounter.getAndIncrement(),
                                    payload = ByteArray(0)
                                ),
                                config.preSharedToken
                            )
                            wSock.send(DatagramPacket(ka, ka.size, wifiTargetAddr, config.udpPort))
                        }
                    }
                    if (cellReady && cSock != null && cellTargetAddr != null) {
                        runCatching {
                            val ka = BondingPacketCodec.encode(
                                BondingFrame(
                                    flags = BondingPacketCodec.FLAG_KEEPALIVE,
                                    pathId = BondingPathId.CELLULAR.code,
                                    sessionId = sessionId,
                                    sequenceNumber = seqCounter.getAndIncrement(),
                                    payload = ByteArray(0)
                                ),
                                config.preSharedToken
                            )
                            cSock.send(DatagramPacket(ka, ka.size, cellTargetAddr, config.udpPort))
                        }
                    }

                    _stats.update {
                        it.copy(
                            wifiPacketsTx = wifiTx.get(),
                            wifiPacketsRx = wifiRx.get(),
                            cellularPacketsTx = cellTx.get(),
                            cellularPacketsRx = cellRx.get(),
                            wifiBytesTotal = wifiBytes.get(),
                            cellularBytesTotal = cellBytes.get()
                        )
                    }
                    delay(1_500L)
                }
            }

            // Uplink TUN reader -> weighted Wi-Fi / Cellular dispatcher
            val readBuf = ByteArray(2048)
            while (serviceScope.isActive) {
                val len = try {
                    tunIn.read(readBuf)
                } catch (_: Exception) {
                    break
                }
                if (len <= 0) continue

                val seq = seqCounter.getAndIncrement()
                val chosenPath = BondingMath.selectPathForSequence(
                    sequenceNumber = seq,
                    wifiWeightPercent = wifiWeightPercent,
                    wifiReady = wifiReady && wSock?.isClosed == false,
                    cellularReady = cellReady && cSock?.isClosed == false
                ) ?: break

                val payload = readBuf.copyOfRange(0, len)
                val frame = BondingFrame(
                    flags = BondingPacketCodec.FLAG_DATA,
                    pathId = chosenPath.code,
                    sessionId = sessionId,
                    sequenceNumber = seq,
                    payload = payload
                )
                val encoded = BondingPacketCodec.encode(frame, config.preSharedToken)

                val sentOnWifi = chosenPath == BondingPathId.WIFI && wSock != null && wifiTargetAddr != null
                if (sentOnWifi) {
                    val ok = runCatching {
                        wSock!!.send(DatagramPacket(encoded, encoded.size, wifiTargetAddr, config.udpPort))
                    }.isSuccess
                    if (ok) {
                        wifiTx.incrementAndGet()
                        wifiBytes.addAndGet(len.toLong())
                    } else if (cellReady && cSock != null && cellTargetAddr != null) {
                        runCatching {
                            cSock.send(DatagramPacket(encoded, encoded.size, cellTargetAddr, config.udpPort))
                            cellTx.incrementAndGet()
                            cellBytes.addAndGet(len.toLong())
                        }
                    }
                } else if (cSock != null && cellTargetAddr != null) {
                    val ok = runCatching {
                        cSock.send(DatagramPacket(encoded, encoded.size, cellTargetAddr, config.udpPort))
                    }.isSuccess
                    if (ok) {
                        cellTx.incrementAndGet()
                        cellBytes.addAndGet(len.toLong())
                    } else if (wifiReady && wSock != null && wifiTargetAddr != null) {
                        runCatching {
                            wSock.send(DatagramPacket(encoded, encoded.size, wifiTargetAddr, config.udpPort))
                            wifiTx.incrementAndGet()
                            wifiBytes.addAndGet(len.toLong())
                        }
                    }
                }
            }

            keepaliveJob.cancel()
            rxJobs.forEach { it.cancel() }
        } catch (e: Exception) {
            failTunnel("Relay tunnel error: ${e.message}")
        } finally {
            cleanupResources()
        }
    }

    private fun openBoundProtectedSocket(network: Network?): DatagramSocket? {
        if (network == null) return null
        return runCatching {
            val sock = DatagramSocket()
            protect(sock)
            network.bindSocket(sock)
            sock
        }.getOrNull()
    }

    private fun resolveTargetAddress(network: Network?, host: String): InetAddress? {
        if (network == null) return null
        return runCatching { network.getByName(host) }.getOrNull()
    }

    private fun failTunnel(error: String) {
        cleanupResources()
        _stats.value = BondingTunnelStats(
            isRunning = false,
            statusMessage = "Tunnel disconnected",
            errorMessage = error
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopTunnel(reason: String) {
        tunnelJob?.cancel()
        tunnelJob = null
        cleanupResources()
        _stats.value = BondingTunnelStats(
            isRunning = false,
            statusMessage = reason,
            errorMessage = null
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun cleanupResources() {
        runCatching { wifiSocket?.close() }
        runCatching { cellularSocket?.close() }
        runCatching { tunInterface?.close() }
        wifiSocket = null
        cellularSocket = null
        tunInterface = null
        if (leaseAcquired) {
            DualNetworkAcquisitionManager.getInstance(applicationContext).releaseLease()
            leaseAcquired = false
        }
    }

    override fun onRevoke() {
        stopTunnel("VPN permission revoked by system.")
        super.onRevoke()
    }

    override fun onDestroy() {
        stopTunnel("Tunnel stopped.")
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundSafe(status: String) {
        val notification = buildNotification(status)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(status: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(status))
    }

    private fun buildNotification(status: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_wifix_launcher)
            .setContentTitle("WiFiX Relay Bonding Tunnel")
            .setContentText(status)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "WiFiX Relay Bonding VPN",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "wifix_bonding_vpn_channel"
        private const val NOTIFICATION_ID = 4001

        const val ACTION_START = "com.wifix.app.action.START_BONDING_VPN"
        const val ACTION_STOP = "com.wifix.app.action.STOP_BONDING_VPN"
        const val EXTRA_WIFI_WEIGHT = "extra_wifi_weight"

        private val _stats = MutableStateFlow(BondingTunnelStats())
        val stats: StateFlow<BondingTunnelStats> = _stats.asStateFlow()

        fun startService(context: Context, wifiWeightPercent: Int) {
            val intent = Intent(context.applicationContext, WiFiXBondingVpnService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_WIFI_WEIGHT, wifiWeightPercent)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.applicationContext.startForegroundService(intent)
            } else {
                context.applicationContext.startService(intent)
            }
        }

        fun stopService(context: Context) {
            val intent = Intent(context.applicationContext, WiFiXBondingVpnService::class.java).apply {
                action = ACTION_STOP
            }
            context.applicationContext.startService(intent)
        }
    }
}
