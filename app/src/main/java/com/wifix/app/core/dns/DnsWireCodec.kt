package com.wifix.app.core.dns

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class DnsWireResponse(
    val transactionId: Int,
    val responseCode: Int,
    val answerCount: Int,
    val resolvedIpv4: List<String>
) {
    val isNoError: Boolean get() = responseCode == 0
}

/**
 * Minimal, standards-compliant RFC 1035 DNS wire-format builder (Type A, Class IN) and parser.
 * Used to benchmark real DNS providers directly over UDP port 53 without OS resolver caching.
 */
object DnsWireCodec {

    fun buildAQuery(domain: String, transactionId: Int): ByteArray {
        val cleanDomain = domain.trim().trimEnd('.')
        require(cleanDomain.isNotEmpty()) { "Domain must not be empty" }

        val out = ByteArrayOutputStream(64)
        // Header (12 bytes): ID, Flags (0x0100 = standard query, RD=1), QDCOUNT=1, AN=0, NS=0, AR=0
        val header = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
        header.putShort((transactionId and 0xFFFF).toShort())
        header.putShort(0x0100.toShort())
        header.putShort(1.toShort())
        header.putShort(0.toShort())
        header.putShort(0.toShort())
        header.putShort(0.toShort())
        out.write(header.array())

        // QNAME labels
        for (label in cleanDomain.split('.')) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            require(bytes.isNotEmpty() && bytes.size <= 63) { "Invalid DNS label: $label" }
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0) // root terminator

        // QTYPE = A (1), QCLASS = IN (1)
        out.write(0)
        out.write(1)
        out.write(0)
        out.write(1)

        return out.toByteArray()
    }

    fun parseResponse(packet: ByteArray, length: Int, expectedTxId: Int): DnsWireResponse? {
        if (length < 12 || length > packet.size) return null
        val buf = ByteBuffer.wrap(packet, 0, length).order(ByteOrder.BIG_ENDIAN)
        val txId = buf.short.toInt() and 0xFFFF
        if (txId != (expectedTxId and 0xFFFF)) return null

        val flags = buf.short.toInt() and 0xFFFF
        val isResponse = (flags and 0x8000) != 0
        if (!isResponse) return null

        val rcode = flags and 0x000F
        val qdCount = buf.short.toInt() and 0xFFFF
        val anCount = buf.short.toInt() and 0xFFFF
        buf.short // NSCOUNT
        buf.short // ARCOUNT

        var offset = 12
        // Skip questions
        for (q in 0 until qdCount) {
            offset = skipDnsName(packet, length, offset) ?: return null
            if (offset + 4 > length) return null
            offset += 4 // QTYPE + QCLASS
        }

        // Parse A-record answers
        val ips = mutableListOf<String>()
        for (a in 0 until anCount) {
            offset = skipDnsName(packet, length, offset) ?: break
            if (offset + 10 > length) break
            val rrType = ((packet[offset].toInt() and 0xFF) shl 8) or (packet[offset + 1].toInt() and 0xFF)
            val rrClass = ((packet[offset + 2].toInt() and 0xFF) shl 8) or (packet[offset + 3].toInt() and 0xFF)
            val rdLength = ((packet[offset + 8].toInt() and 0xFF) shl 8) or (packet[offset + 9].toInt() and 0xFF)
            offset += 10
            if (offset + rdLength > length) break

            if (rrType == 1 && rrClass == 1 && rdLength == 4) {
                val b0 = packet[offset].toInt() and 0xFF
                val b1 = packet[offset + 1].toInt() and 0xFF
                val b2 = packet[offset + 2].toInt() and 0xFF
                val b3 = packet[offset + 3].toInt() and 0xFF
                ips.add("$b0.$b1.$b2.$b3")
            }
            offset += rdLength
        }

        return DnsWireResponse(
            transactionId = txId,
            responseCode = rcode,
            answerCount = anCount,
            resolvedIpv4 = ips
        )
    }

    private fun skipDnsName(packet: ByteArray, length: Int, startOffset: Int): Int? {
        var pos = startOffset
        var safety = 0
        while (pos < length && safety < 128) {
            safety++
            val len = packet[pos].toInt() and 0xFF
            if (len == 0) {
                return pos + 1
            }
            // Compression pointer (top two bits = 11)
            if ((len and 0xC0) == 0xC0) {
                return if (pos + 2 <= length) pos + 2 else null
            }
            pos += 1 + len
        }
        return null
    }
}
