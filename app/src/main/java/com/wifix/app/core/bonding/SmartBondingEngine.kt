package com.wifix.app.core.bonding

import android.net.Network
import com.wifix.app.core.network.ActiveTransportType
import com.wifix.app.core.network.TcpLatencyProbe
import com.wifix.app.core.security.RelayServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * Benchmarks Wi-Fi and Mobile Data independently via explicit Android Network handles,
 * calculates dynamic worker weights, and verifies UDP relay server reachability over each path.
 */
class SmartBondingEngine {

    private val latencyProbe = TcpLatencyProbe()
    private val secureRandom = SecureRandom()

    suspend fun benchmarkDualPaths(
        handles: DualNetworkHandles,
        maxWorkers: Int = 6
    ): Triple<PathBenchmark, PathBenchmark, BondingAllocationPlan> = coroutineScope {
        val wifiJob = async(Dispatchers.IO) {
            benchmarkSinglePath(
                path = BondingPathId.WIFI,
                network = handles.wifiNetwork
            )
        }
        val cellJob = async(Dispatchers.IO) {
            benchmarkSinglePath(
                path = BondingPathId.CELLULAR,
                network = handles.cellularNetwork
            )
        }

        val wifiResult = wifiJob.await()
        val cellResult = cellJob.await()
        val plan = BondingMath.computeAllocationPlan(wifiResult, cellResult, maxWorkers)
        Triple(wifiResult, cellResult, plan)
    }

    private suspend fun benchmarkSinglePath(
        path: BondingPathId,
        network: Network?
    ): PathBenchmark = withContext(Dispatchers.IO) {
        if (network == null) {
            return@withContext PathBenchmark(
                path = path,
                isAvailable = false,
                error = "Interface not active"
            )
        }

        val transport = if (path == BondingPathId.WIFI) {
            ActiveTransportType.WIFI
        } else {
            ActiveTransportType.CELLULAR
        }

        val latency = latencyProbe.measure(
            host = "speed.cloudflare.com",
            port = 443,
            samples = 4,
            timeoutMs = 2_000,
            network = network,
            transport = transport
        )

        if (latency.averageRttMs == null) {
            return@withContext PathBenchmark(
                path = path,
                isAvailable = false,
                error = latency.errorMessage ?: "Probe timed out"
            )
        }

        // Lightweight 1.5 MB probe (<= 2.5s) to measure real per-interface throughput without wasting data
        val client = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .socketFactory(network.socketFactory)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    return network.getAllByName(hostname).toList()
                }
            })
            .build()

        var bytesRead = 0L
        val startNs = System.nanoTime()
        var probeError: String? = null

        try {
            val req = Request.Builder()
                .url("https://speed.cloudflare.com/__down?bytes=1500000&cb=${System.nanoTime()}")
                .header("Cache-Control", "no-store")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    probeError = "HTTP ${resp.code}"
                } else {
                    val stream = resp.body?.byteStream()
                    val buf = ByteArray(16 * 1024)
                    val maxDurationNs = 2_500_000_000L
                    while (stream != null) {
                        val read = stream.read(buf)
                        if (read == -1) break
                        bytesRead += read
                        if (System.nanoTime() - startNs >= maxDurationNs) break
                    }
                }
            }
        } catch (e: Exception) {
            if (bytesRead == 0L) {
                probeError = e.message ?: "Throughput probe failed"
            }
        }

        val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
        val mbps = (bytesRead * 8.0) / (elapsedSec * 1_000_000.0)
        val score = BondingMath.computePathScore(mbps, latency.averageRttMs, latency.jitterMs)

        PathBenchmark(
            path = path,
            isAvailable = probeError == null && bytesRead > 0L,
            rttMs = latency.averageRttMs,
            jitterMs = latency.jitterMs,
            estimatedMbps = mbps,
            score = score,
            error = probeError
        )
    }

    /**
     * Sends authenticated UDP PING packets separately over Wi-Fi and Cellular to verify
     * that a user's self-hosted Go Relay Server is reachable and the HMAC token matches.
     */
    suspend fun probeRelayServer(
        config: RelayServerConfig,
        handles: DualNetworkHandles
    ): RelayProbeResult = coroutineScope {
        if (!config.isConfigured) {
            return@coroutineScope RelayProbeResult(
                message = "Enter a relay host, UDP port, and pre-shared token (12+ chars)."
            )
        }

        val wifiDeferred = async(Dispatchers.IO) {
            probeRelayOverPath(config, handles.wifiNetwork, BondingPathId.WIFI)
        }
        val cellDeferred = async(Dispatchers.IO) {
            probeRelayOverPath(config, handles.cellularNetwork, BondingPathId.CELLULAR)
        }

        val wifiRtt = wifiDeferred.await()
        val cellRtt = cellDeferred.await()

        val msg = when {
            wifiRtt != null && cellRtt != null ->
                "Relay authenticated on both Wi-Fi and Mobile Data."
            wifiRtt != null ->
                "Relay reachable on Wi-Fi only (Mobile Data unreachable or standby)."
            cellRtt != null ->
                "Relay reachable on Mobile Data only (Wi-Fi unreachable)."
            else ->
                "No authenticated PONG received. Verify host/UDP port, firewall, and token."
        }

        RelayProbeResult(
            isProbing = false,
            wifiReachable = wifiRtt != null,
            wifiRttMs = wifiRtt,
            cellularReachable = cellRtt != null,
            cellularRttMs = cellRtt,
            message = msg
        )
    }

    private fun probeRelayOverPath(
        config: RelayServerConfig,
        network: Network?,
        pathId: BondingPathId
    ): Double? {
        if (network == null) return null
        return runCatching {
            val targetAddress = network.getByName(config.host)
            DatagramSocket().use { socket ->
                network.bindSocket(socket)
                socket.soTimeout = 2_500

                val sessionId = secureRandom.nextInt()
                val pingFrame = BondingFrame(
                    flags = BondingPacketCodec.FLAG_PING,
                    pathId = pathId.code,
                    sessionId = sessionId,
                    sequenceNumber = 1,
                    payload = "WIFIX_PROBE".toByteArray(Charsets.UTF_8)
                )
                val encoded = BondingPacketCodec.encode(pingFrame, config.preSharedToken)
                val sendPacket = DatagramPacket(encoded, encoded.size, targetAddress, config.udpPort)

                val startNs = System.nanoTime()
                socket.send(sendPacket)

                val recvBuf = ByteArray(2048)
                val recvPacket = DatagramPacket(recvBuf, recvBuf.size)
                socket.receive(recvPacket)
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0

                val decoded = BondingPacketCodec.decodeAndVerify(
                    packet = recvPacket.data,
                    length = recvPacket.length,
                    preSharedToken = config.preSharedToken
                )
                if (decoded != null &&
                    decoded.flags == BondingPacketCodec.FLAG_PONG &&
                    decoded.sessionId == sessionId
                ) {
                    elapsedMs
                } else {
                    null
                }
            }
        }.getOrNull()
    }
}
