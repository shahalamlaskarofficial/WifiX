package com.wifix.app

import com.wifix.app.core.bonding.BondingFrame
import com.wifix.app.core.bonding.BondingMath
import com.wifix.app.core.bonding.BondingPacketCodec
import com.wifix.app.core.bonding.BondingPathId
import com.wifix.app.core.bonding.PathBenchmark
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BondingMathTest {

    @Test
    fun allocationPlan_weightsFasterStableLinkHigher() {
        val wifi = PathBenchmark(
            path = BondingPathId.WIFI,
            isAvailable = true,
            rttMs = 15.0,
            jitterMs = 2.0,
            estimatedMbps = 60.0,
            score = BondingMath.computePathScore(60.0, 15.0, 2.0)
        )
        val cell = PathBenchmark(
            path = BondingPathId.CELLULAR,
            isAvailable = true,
            rttMs = 45.0,
            jitterMs = 8.0,
            estimatedMbps = 20.0,
            score = BondingMath.computePathScore(20.0, 45.0, 8.0)
        )

        val plan = BondingMath.computeAllocationPlan(wifi, cell, maxTotalWorkers = 6)
        assertTrue(plan.dualPathEnabled)
        assertEquals(BondingPathId.WIFI, plan.primaryPath)
        assertEquals(100, plan.wifiWeightPercent + plan.cellularWeightPercent)
        assertTrue(plan.wifiWeightPercent > plan.cellularWeightPercent)
        assertEquals(6, plan.wifiWorkerCount + plan.cellularWorkerCount)
        assertTrue(plan.wifiWorkerCount >= 4)
        assertTrue(plan.cellularWorkerCount >= 1)
    }

    @Test
    fun allocationPlan_fallsBackCleanlyWhenOnePathUnavailable() {
        val wifiDown = PathBenchmark(path = BondingPathId.WIFI, isAvailable = false, error = "Disconnected")
        val cellUp = PathBenchmark(path = BondingPathId.CELLULAR, isAvailable = true, rttMs = 35.0, estimatedMbps = 25.0)

        val plan = BondingMath.computeAllocationPlan(wifiDown, cellUp, maxTotalWorkers = 6)
        assertFalse(plan.dualPathEnabled)
        assertEquals(0, plan.wifiWeightPercent)
        assertEquals(100, plan.cellularWeightPercent)
        assertEquals(6, plan.cellularWorkerCount)
        assertEquals(BondingPathId.CELLULAR, plan.primaryPath)
    }

    @Test
    fun sequenceDispatcher_respectsWeightsAndSinglePathFailover() {
        var wifiCount = 0
        var cellCount = 0
        for (seq in 0 until 100) {
            val path = BondingMath.selectPathForSequence(seq, wifiWeightPercent = 70, wifiReady = true, cellularReady = true)
            if (path == BondingPathId.WIFI) wifiCount++ else cellCount++
        }
        assertEquals(70, wifiCount)
        assertEquals(30, cellCount)

        assertEquals(
            BondingPathId.CELLULAR,
            BondingMath.selectPathForSequence(1, wifiWeightPercent = 70, wifiReady = false, cellularReady = true)
        )
        assertNull(
            BondingMath.selectPathForSequence(1, wifiWeightPercent = 70, wifiReady = false, cellularReady = false)
        )
    }

    @Test
    fun packetCodec_roundTripsAndRejectsTamperedOrWrongTokenPackets() {
        val secret = "super-secret-relay-token-2026"
        val payload = "IPv4-Simulated-Payload-Bytes".toByteArray(Charsets.UTF_8)
        val original = BondingFrame(
            flags = BondingPacketCodec.FLAG_DATA,
            pathId = BondingPathId.WIFI.code,
            sessionId = 0x12345678,
            sequenceNumber = 42,
            payload = payload
        )

        val encoded = BondingPacketCodec.encode(original, secret)
        assertEquals(BondingPacketCodec.HEADER_SIZE + payload.size + BondingPacketCodec.MAC_SIZE, encoded.size)

        val decoded = BondingPacketCodec.decodeAndVerify(encoded, encoded.size, secret)
        assertNotNull(decoded)
        assertEquals(original.flags, decoded!!.flags)
        assertEquals(original.pathId, decoded.pathId)
        assertEquals(original.sessionId, decoded.sessionId)
        assertEquals(original.sequenceNumber, decoded.sequenceNumber)
        assertArrayEquals(payload, decoded.payload)

        // Wrong secret must be rejected
        assertNull(BondingPacketCodec.decodeAndVerify(encoded, encoded.size, "wrong-secret-token"))

        // Tampered payload byte must be rejected
        val tampered = encoded.copyOf()
        tampered[BondingPacketCodec.HEADER_SIZE] = (tampered[BondingPacketCodec.HEADER_SIZE].toInt() xor 0xFF).toByte()
        assertNull(BondingPacketCodec.decodeAndVerify(tampered, tampered.size, secret))
    }
}
