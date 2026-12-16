package com.wifix.app.core.bonding

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.roundToInt

data class BondingFrame(
    val flags: Byte,
    val pathId: Byte,
    val sessionId: Int,
    val sequenceNumber: Int,
    val payload: ByteArray
)

object BondingMath {

    /**
     * Scores a single network path using measured throughput, RTT, and jitter.
     * Higher score = faster and more stable path.
     */
    fun computePathScore(
        estimatedMbps: Double,
        rttMs: Double?,
        jitterMs: Double?
    ): Double {
        val throughputBase = estimatedMbps.coerceAtLeast(0.1)
        val latencyFactor = if (rttMs != null && rttMs > 0.0) {
            100.0 / (rttMs + 50.0)
        } else {
            0.7
        }
        val jitterPenalty = if (jitterMs != null && jitterMs > 10.0) {
            (1.0 - ((jitterMs - 10.0) / 150.0)).coerceIn(0.4, 1.0)
        } else {
            1.0
        }
        return (throughputBase * (0.65 + (0.35 * latencyFactor)) * jitterPenalty)
            .coerceAtLeast(0.05)
    }

    /**
     * Computes weighted Wi-Fi / Mobile Data worker distribution for multi-network downloads
     * and tunnel packet scheduling.
     */
    fun computeAllocationPlan(
        wifi: PathBenchmark,
        cellular: PathBenchmark,
        maxTotalWorkers: Int = 6
    ): BondingAllocationPlan {
        val totalWorkers = maxTotalWorkers.coerceIn(2, 8)
        val wifiUsable = wifi.isAvailable && wifi.error == null
        val cellUsable = cellular.isAvailable && cellular.error == null

        if (!wifiUsable && !cellUsable) {
            return BondingAllocationPlan(
                wifiWeightPercent = 0,
                cellularWeightPercent = 0,
                wifiWorkerCount = 0,
                cellularWorkerCount = 0,
                primaryPath = BondingPathId.WIFI,
                dualPathEnabled = false,
                summary = "No usable internet paths detected."
            )
        }

        if (wifiUsable && !cellUsable) {
            return BondingAllocationPlan(
                wifiWeightPercent = 100,
                cellularWeightPercent = 0,
                wifiWorkerCount = totalWorkers,
                cellularWorkerCount = 0,
                primaryPath = BondingPathId.WIFI,
                dualPathEnabled = false,
                summary = "Wi-Fi only (${wifi.error ?: "mobile data standby or unavailable"})."
            )
        }

        if (!wifiUsable && cellUsable) {
            return BondingAllocationPlan(
                wifiWeightPercent = 0,
                cellularWeightPercent = 100,
                wifiWorkerCount = 0,
                cellularWorkerCount = totalWorkers,
                primaryPath = BondingPathId.CELLULAR,
                dualPathEnabled = false,
                summary = "Mobile Data only (Wi-Fi unavailable)."
            )
        }

        val wifiScore = if (wifi.score > 0.0) wifi.score else computePathScore(wifi.estimatedMbps, wifi.rttMs, wifi.jitterMs)
        val cellScore = if (cellular.score > 0.0) cellular.score else computePathScore(cellular.estimatedMbps, cellular.rttMs, cellular.jitterMs)
        val sum = (wifiScore + cellScore).coerceAtLeast(0.001)

        // Clamp each active path between 15% and 85% so both interfaces contribute meaningfully
        val wifiPct = ((wifiScore / sum) * 100.0).roundToInt().coerceIn(15, 85)
        val cellPct = 100 - wifiPct

        val wifiWorkers = ((totalWorkers * wifiPct) / 100.0).roundToInt().coerceIn(1, totalWorkers - 1)
        val cellWorkers = (totalWorkers - wifiWorkers).coerceAtLeast(1)
        val primary = if (wifiScore >= cellScore) BondingPathId.WIFI else BondingPathId.CELLULAR

        return BondingAllocationPlan(
            wifiWeightPercent = wifiPct,
            cellularWeightPercent = cellPct,
            wifiWorkerCount = wifiWorkers,
            cellularWorkerCount = cellWorkers,
            primaryPath = primary,
            dualPathEnabled = true,
            summary = "Dual-path bonded: $wifiPct% Wi-Fi ($wifiWorkers workers) + $cellPct% Mobile ($cellWorkers workers)."
        )
    }

    /**
     * Picks the next path for tunnel packet dispatch using deterministic weighted interleaving.
     */
    fun selectPathForSequence(
        sequenceNumber: Int,
        wifiWeightPercent: Int,
        wifiReady: Boolean,
        cellularReady: Boolean
    ): BondingPathId? {
        if (!wifiReady && !cellularReady) return null
        if (wifiReady && !cellularReady) return BondingPathId.WIFI
        if (!wifiReady && cellularReady) return BondingPathId.CELLULAR

        val bucket = (sequenceNumber and 0x7FFFFFFF) % 100
        return if (bucket < wifiWeightPercent.coerceIn(1, 99)) {
            BondingPathId.WIFI
        } else {
            BondingPathId.CELLULAR
        }
    }
}

/**
 * Binary wire format shared identically between Android WiFiXBondingVpnService and Go wifix-bonding-relay:
 *
 * Offset  Size  Field
 * 0       2     Magic: 0x57 0x58 ("WX")
 * 2       1     Version: 0x01
 * 3       1     Flags (DATA=1, PING=2, PONG=3, KEEPALIVE=4)
 * 4       1     PathId (WIFI=1, CELLULAR=2)
 * 5       1     Reserved (0x00)
 * 6       4     SessionID (uint32 big-endian)
 * 10      4     SeqNum (uint32 big-endian)
 * 14      2     PayloadLen (uint16 big-endian)
 * 16      N     Payload (raw IPv4 packet or probe payload)
 * 16+N    16    HMAC-SHA256(preSharedToken, bytes[0 .. 16+N]) truncated to 16 bytes
 */
object BondingPacketCodec {

    const val MAGIC_0: Byte = 0x57 // 'W'
    const val MAGIC_1: Byte = 0x58 // 'X'
    const val PROTOCOL_VERSION: Byte = 0x01
    const val HEADER_SIZE = 16
    const val MAC_SIZE = 16

    const val FLAG_DATA: Byte = 0x01
    const val FLAG_PING: Byte = 0x02
    const val FLAG_PONG: Byte = 0x03
    const val FLAG_KEEPALIVE: Byte = 0x04

    fun encode(
        frame: BondingFrame,
        preSharedToken: String
    ): ByteArray {
        val payloadLen = frame.payload.size
        require(payloadLen <= 65535) { "Payload exceeds 65535 bytes" }

        val out = ByteArray(HEADER_SIZE + payloadLen + MAC_SIZE)
        val buf = ByteBuffer.wrap(out).order(ByteOrder.BIG_ENDIAN)
        buf.put(MAGIC_0)
        buf.put(MAGIC_1)
        buf.put(PROTOCOL_VERSION)
        buf.put(frame.flags)
        buf.put(frame.pathId)
        buf.put(0.toByte())
        buf.putInt(frame.sessionId)
        buf.putInt(frame.sequenceNumber)
        buf.putShort(payloadLen.toShort())
        if (payloadLen > 0) {
            buf.put(frame.payload)
        }

        val mac = computeTruncatedHmac(out, 0, HEADER_SIZE + payloadLen, preSharedToken)
        System.arraycopy(mac, 0, out, HEADER_SIZE + payloadLen, MAC_SIZE)
        return out
    }

    fun decodeAndVerify(
        packet: ByteArray,
        length: Int,
        preSharedToken: String
    ): BondingFrame? {
        if (length < HEADER_SIZE + MAC_SIZE || length > packet.size) return null
        if (packet[0] != MAGIC_0 || packet[1] != MAGIC_1 || packet[2] != PROTOCOL_VERSION) {
            return null
        }

        val buf = ByteBuffer.wrap(packet, 0, length).order(ByteOrder.BIG_ENDIAN)
        buf.position(3)
        val flags = buf.get()
        val pathId = buf.get()
        buf.get() // reserved
        val sessionId = buf.getInt()
        val seqNum = buf.getInt()
        val payloadLen = buf.short.toInt() and 0xFFFF

        val expectedTotal = HEADER_SIZE + payloadLen + MAC_SIZE
        if (length != expectedTotal) return null

        val expectedMac = computeTruncatedHmac(packet, 0, HEADER_SIZE + payloadLen, preSharedToken)
        val receivedMac = packet.copyOfRange(HEADER_SIZE + payloadLen, expectedTotal)
        if (!MessageDigest.isEqual(expectedMac, receivedMac)) {
            return null
        }

        val payload = if (payloadLen > 0) {
            packet.copyOfRange(HEADER_SIZE, HEADER_SIZE + payloadLen)
        } else {
            ByteArray(0)
        }

        return BondingFrame(
            flags = flags,
            pathId = pathId,
            sessionId = sessionId,
            sequenceNumber = seqNum,
            payload = payload
        )
    }

    private fun computeTruncatedHmac(
        data: ByteArray,
        offset: Int,
        length: Int,
        secret: String
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        mac.update(data, offset, length)
        return mac.doFinal().copyOfRange(0, MAC_SIZE)
    }
}
