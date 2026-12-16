package com.wifix.app

import com.wifix.app.core.router.RouterProtocolUtils
import com.wifix.app.core.router.RouterQosProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterProtocolUtilsTest {

    @Test
    fun localLanValidator_allowsRfc1918AndRejectsPublicIps() {
        assertTrue(RouterProtocolUtils.isLocalLanHost("192.168.1.1"))
        assertTrue(RouterProtocolUtils.isLocalLanHost("10.0.0.1"))
        assertTrue(RouterProtocolUtils.isLocalLanHost("172.16.0.1"))
        assertTrue(RouterProtocolUtils.isLocalLanHost("openwrt.lan"))

        assertFalse(RouterProtocolUtils.isLocalLanHost("8.8.8.8"))
        assertFalse(RouterProtocolUtils.isLocalLanHost("172.32.0.1"))
        assertFalse(RouterProtocolUtils.isLocalLanHost("example.com"))
        assertFalse(RouterProtocolUtils.isLocalLanHost(""))
    }

    @Test
    fun ubusParsers_extractSessionConfigsAndDhcpLeases() {
        val loginJson = """{"jsonrpc":"2.0","id":1,"result":[0,{"ubus_rpc_session":"0123456789abcdef0123456789abcdef"}]}"""
        assertEquals("0123456789abcdef0123456789abcdef", RouterProtocolUtils.parseUbusSessionToken(loginJson))
        assertEquals(0, RouterProtocolUtils.parseUbusResultCode(loginJson))

        val configsJson = """{"jsonrpc":"2.0","id":3,"result":[0,{"configs":["network","wireless","sqm","nft-qos"]}]}"""
        val configs = RouterProtocolUtils.parseUciConfigsList(configsJson)
        assertTrue(configs.contains("sqm"))
        assertTrue(configs.contains("nft-qos"))

        val leaseJson = """{"result":[0,{"dhcp_leases":[{"ipaddr":"192.168.1.105","macaddr":"aa:bb:cc:dd:ee:01","hostname":"Xiaomi-11T-Pro"},{"ipaddr":"192.168.1.112","macaddr":"aa:bb:cc:dd:ee:02","hostname":"*"}]}]}"""
        val clients = RouterProtocolUtils.parseDhcpLeases(leaseJson)
        assertEquals(2, clients.size)
        assertEquals("Xiaomi-11T-Pro", clients[0].hostname)
        assertEquals("Device (192.168.1.112)", clients[1].hostname)
    }

    @Test
    fun sqmProfileBuilder_andBackupSerialization_roundTripCleanly() {
        val gaming = RouterProtocolUtils.buildSqmSnapshotForProfile(
            profile = RouterQosProfile.GAMING,
            sectionName = "eth1",
            interfaceName = "wan",
            ispDownloadMbps = 100.0,
            ispUploadMbps = 50.0
        )
        assertEquals("cake", gaming.qdisc)
        assertEquals(88_000, gaming.downloadKbps)
        assertEquals(44_000, gaming.uploadKbps)

        val serialized = RouterProtocolUtils.serializeSqmSnapshot(gaming)
        val restored = RouterProtocolUtils.parseSqmSnapshot(serialized)
        assertNotNull(restored)
        assertEquals(gaming, restored)
    }
}
