package app.Tornex.vpn.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Base64

class ProfileParserTest {
    @Test
    fun parsesVless() {
        val node = ProfileParser.parseLink("vless://11111111-1111-1111-1111-111111111111@example.com:443?security=tls#NL%20Amsterdam")
        assertEquals("VLESS", node.protocol)
        assertEquals("example.com", node.host)
        assertEquals(443, node.port)
        assertEquals("NL Amsterdam", node.name)
    }

    @Test
    fun parsesTrojan() {
        val node = ProfileParser.parseLink("trojan://secret@example.org:8443#Frankfurt")
        assertEquals("Trojan", node.protocol)
        assertEquals(8443, node.port)
    }

    @Test
    fun parsesShadowsocksWithBase64Credentials() {
        val node = ProfileParser.parseLink("ss://YWVzLTI1Ni1nY206cGFzcw==@example.net:8388#Tokyo")
        assertEquals("Shadowsocks", node.protocol)
        assertEquals("example.net", node.host)
        assertEquals(8388, node.port)
    }

    @Test
    fun parsesHysteria2() {
        val node = ProfileParser.parseLink("hysteria2://secret@example.net:443#Fast%20node")
        assertEquals("Hysteria2", node.protocol)
        assertEquals("Fast node", node.name)
    }

    @Test
    fun parsesBase64Subscription() {
        val body = "vless://11111111-1111-1111-1111-111111111111@one.example:443#One\ntrojan://secret@two.example:443#Two"
        val encoded = Base64.getEncoder().encodeToString(body.toByteArray())
        assertEquals(2, ProfileParser.parseText(encoded).size)
    }

    @Test
    fun rejectsUnknownScheme() {
        assertThrows(IllegalArgumentException::class.java) {
            ProfileParser.parseLink("ftp://example.org:21")
        }
    }
}
