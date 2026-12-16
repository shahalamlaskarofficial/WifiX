package com.wifix.app.core.router

import java.util.Locale

data class SqmConfigSnapshot(
    val sectionName: String = "eth1",
    val enabled: Boolean = true,
    val interfaceName: String = "wan",
    val downloadKbps: Int = 28_000,
    val uploadKbps: Int = 28_000,
    val qdisc: String = "cake",
    val script: String = "piece_of_cake.qos",
    val linkLayer: String = "ethernet"
)

object RouterProtocolUtils {

    /**
     * Enforces RFC 1918 / local LAN hostnames so WiFiX never sends local router credentials
     * to arbitrary public internet addresses.
     */
    fun isLocalLanHost(rawHost: String): Boolean {
        val host = rawHost.trim().lowercase(Locale.US)
        if (host.isEmpty()) return false
        if (host.endsWith(".lan") || host.endsWith(".local") || host == "router.asus.com") {
            return true
        }
        val parts = host.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false

        val a = octets[0]
        val b = octets[1]
        return when {
            a == 10 -> true
            a == 192 && b == 168 -> true
            a == 172 && b in 16..31 -> true
            else -> false
        }
    }

    fun jsonEscape(value: String): String {
        val sb = StringBuilder(value.length + 8)
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun buildUbusLoginPayload(username: String, password: String): String {
        return """{"jsonrpc":"2.0","id":1,"method":"call","params":["00000000000000000000000000000000","session","login",{"username":"${jsonEscape(username)}","password":"${jsonEscape(password)}"}]}"""
    }

    fun buildUbusCallPayload(
        sessionToken: String,
        objectName: String,
        methodName: String,
        argsJson: String,
        id: Int = 2
    ): String {
        return """{"jsonrpc":"2.0","id":$id,"method":"call","params":["${jsonEscape(sessionToken)}","${jsonEscape(objectName)}","${jsonEscape(methodName)}",$argsJson]}"""
    }

    fun buildUciConfigsPayload(sessionToken: String): String {
        return buildUbusCallPayload(sessionToken, "uci", "configs", "{}", id = 3)
    }

    fun buildUciGetPayload(sessionToken: String, uciPackage: String): String {
        return buildUbusCallPayload(
            sessionToken = sessionToken,
            objectName = "uci",
            methodName = "get",
            argsJson = """{"config":"${jsonEscape(uciPackage)}"}""",
            id = 4
        )
    }

    fun buildUciSetSqmPayload(
        sessionToken: String,
        snapshot: SqmConfigSnapshot
    ): String {
        val enabledVal = if (snapshot.enabled) "1" else "0"
        val args = """{"config":"sqm","section":"${jsonEscape(snapshot.sectionName)}","values":{"enabled":"$enabledVal","interface":"${jsonEscape(snapshot.interfaceName)}","download":"${snapshot.downloadKbps.coerceAtLeast(100)}","upload":"${snapshot.uploadKbps.coerceAtLeast(100)}","qdisc":"${jsonEscape(snapshot.qdisc)}","script":"${jsonEscape(snapshot.script)}","linklayer":"${jsonEscape(snapshot.linkLayer)}"}}"""
        return buildUbusCallPayload(sessionToken, "uci", "set", args, id = 5)
    }

    fun buildUciCommitPayload(sessionToken: String, uciPackage: String): String {
        return buildUbusCallPayload(
            sessionToken = sessionToken,
            objectName = "uci",
            methodName = "commit",
            argsJson = """{"config":"${jsonEscape(uciPackage)}"}""",
            id = 6
        )
    }

    fun buildDeviceBandwidthLimitPayload(
        sessionToken: String,
        sectionName: String,
        ipAddress: String,
        downloadKbps: Int,
        uploadKbps: Int
    ): String {
        val dlKBytes = (downloadKbps.coerceAtLeast(128) / 8).coerceAtLeast(16)
        val ulKBytes = (uploadKbps.coerceAtLeast(128) / 8).coerceAtLeast(16)
        val args = """{"config":"nft-qos","section":"${jsonEscape(sectionName)}","values":{"hostname":"wifix_device","ipaddr":"${jsonEscape(ipAddress)}","rate":"$dlKBytes","unit":"kbytes","upload_rate":"$ulKBytes"}}"""
        return buildUbusCallPayload(sessionToken, "uci", "set", args, id = 7)
    }

    fun parseUbusSessionToken(rawJson: String): String? {
        val match = Regex("\"ubus_rpc_session\"\\s*:\\s*\"([a-fA-F0-9]{16,64})\"").find(rawJson)
        return match?.groupValues?.getOrNull(1)
    }

    fun parseUbusResultCode(rawJson: String): Int? {
        val match = Regex("\"result\"\\s*:\\s*\\[\\s*(\\d+)").find(rawJson)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    fun parseUciConfigsList(rawJson: String): Set<String> {
        val arrayMatch = Regex("\"configs\"\\s*:\\s*\\[([^\\]]*)\\]").find(rawJson) ?: return emptySet()
        return Regex("\"([a-zA-Z0-9_-]+)\"").findAll(arrayMatch.groupValues[1])
            .map { it.groupValues[1] }
            .toSet()
    }

    fun parseDhcpLeases(rawJson: String): List<RouterClientDevice> {
        val devices = mutableListOf<RouterClientDevice>()
        val objectRegex = Regex("\\{[^{}]*\"ipaddr\"[^{}]*\\}")
        objectRegex.findAll(rawJson).forEach { match ->
            val block = match.value
            val ip = extractStringField(block, "ipaddr") ?: return@forEach
            val mac = extractStringField(block, "macaddr").orEmpty()
            val host = extractStringField(block, "hostname")
                ?.takeIf { it.isNotBlank() && it != "*" }
                ?: "Device ($ip)"
            devices.add(
                RouterClientDevice(
                    hostname = host,
                    ipAddress = ip,
                    macAddress = mac
                )
            )
        }
        return devices.distinctBy { it.ipAddress }
    }

    fun buildSqmSnapshotForProfile(
        profile: RouterQosProfile,
        sectionName: String,
        interfaceName: String,
        ispDownloadMbps: Double,
        ispUploadMbps: Double
    ): SqmConfigSnapshot {
        val factor = when (profile) {
            RouterQosProfile.GAMING -> 0.88
            RouterQosProfile.BALANCED -> 0.92
            RouterQosProfile.PERSONAL_PRIORITY -> 0.90
        }
        val dlKbps = (ispDownloadMbps.coerceAtLeast(2.0) * 1000.0 * factor).toInt()
        val ulKbps = (ispUploadMbps.coerceAtLeast(1.0) * 1000.0 * factor).toInt()

        return SqmConfigSnapshot(
            sectionName = sectionName.ifBlank { "eth1" },
            enabled = true,
            interfaceName = interfaceName.ifBlank { "wan" },
            downloadKbps = dlKbps,
            uploadKbps = ulKbps,
            qdisc = profile.qdisc,
            script = profile.script,
            linkLayer = "ethernet"
        )
    }

    fun serializeSqmSnapshot(s: SqmConfigSnapshot): String {
        return """{"section":"${jsonEscape(s.sectionName)}","enabled":${s.enabled},"interface":"${jsonEscape(s.interfaceName)}","download":${s.downloadKbps},"upload":${s.uploadKbps},"qdisc":"${jsonEscape(s.qdisc)}","script":"${jsonEscape(s.script)}","linklayer":"${jsonEscape(s.linkLayer)}"}"""
    }

    fun parseSqmSnapshot(json: String): SqmConfigSnapshot? {
        val section = extractStringField(json, "section") ?: "eth1"
        val iface = extractStringField(json, "interface") ?: "wan"
        val qdisc = extractStringField(json, "qdisc") ?: "cake"
        val script = extractStringField(json, "script") ?: "piece_of_cake.qos"
        val linkLayer = extractStringField(json, "linklayer") ?: "ethernet"
        val dl = extractIntField(json, "download") ?: return null
        val ul = extractIntField(json, "upload") ?: return null
        val enabled = !json.contains("\"enabled\":false") && !json.contains("\"enabled\":\"0\"")

        return SqmConfigSnapshot(
            sectionName = section,
            enabled = enabled,
            interfaceName = iface,
            downloadKbps = dl,
            uploadKbps = ul,
            qdisc = qdisc,
            script = script,
            linkLayer = linkLayer
        )
    }

    fun extractStringField(json: String, key: String): String? {
        val match = Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"").find(json)
        return match?.groupValues?.getOrNull(1)
    }

    fun extractIntField(json: String, key: String): Int? {
        val numMatch = Regex("\"$key\"\\s*:\\s*\"?(\\d+)\"?").find(json)
        return numMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
    }
}
