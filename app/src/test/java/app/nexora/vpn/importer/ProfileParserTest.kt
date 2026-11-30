package app.tornex.vpn.importer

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
    fun parsesWireGuardConfigFile() {
        val key = Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })
        val peerKey = Base64.getEncoder().encodeToString(ByteArray(32) { (it + 1).toByte() })
        val config = """# WireGuard profile exported by a VPN provider
; Lines beginning with # or ; are ignored
[Interface]
PrivateKey = $key
Address = 10.64.0.2/32, fd00::2/128
DNS = 10.64.0.1
MTU = 1380

[Peer]
PublicKey = $peerKey
PresharedKey = $key
AllowedIPs = 0.0.0.0/0, ::/0
Endpoint = [2001:db8::1]:51820
PersistentKeepalive = 25
Reserved = 1, 2, 255
"""
        val node = ProfileParser.parseText(config).single()
        assertEquals("WireGuard", node.protocol)
        assertEquals("2001:db8::1", node.host)
        assertEquals(51820, node.port)
        val parsed = WireGuardConfigParser.parse(config)
        assertEquals(listOf("10.64.0.2/32", "fd00::2/128"), parsed.addresses)
        assertEquals(listOf(1, 2, 255), parsed.peers.single().reserved)
        assertEquals(25, parsed.peers.single().keepaliveSeconds)
    }

    @Test
    fun rejectsWireGuardConfigWithMissingPeerKey() {
        val key = Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })
        val config = """[Interface]
PrivateKey = $key
Address = 10.0.0.2/32
[Peer]
Endpoint = example.org:51820
AllowedIPs = 0.0.0.0/0
"""
        assertThrows(IllegalArgumentException::class.java) { ProfileParser.parseText(config) }
    }

    @Test
    fun parsesTuicAndAnyTlsLinks() {
        val tuic = ProfileParser.parseLink(
            "tuic://11111111-1111-1111-1111-111111111111:secret@example.net:443?congestion_control=bbr#TUIC"
        )
        assertEquals("TUIC", tuic.protocol)
        assertEquals("example.net", tuic.host)
        val anytls = ProfileParser.parseLink("anytls://secret@example.org:443?sni=front.example#AnyTLS")
        assertEquals("AnyTLS", anytls.protocol)
        assertEquals(443, anytls.port)
    }

    @Test
    fun rejectsUnknownScheme() {
        assertThrows(IllegalArgumentException::class.java) {
            ProfileParser.parseLink("ftp://example.org:21")
        }
    }

    @Test
    fun rejectsMalformedIpv6CidrInWireGuardConfig() {
        val privateKey = java.util.Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })
        val peerKey = java.util.Base64.getEncoder().encodeToString(ByteArray(32) { (it + 1).toByte() })
        val config = """[Interface]
PrivateKey = $privateKey
Address = 10.64.0.2/32

[Peer]
PublicKey = $peerKey
AllowedIPs = ::::/0
Endpoint = wireguard.example:51820
"""
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            WireGuardConfigParser.parse(config)
        }
        org.junit.Assert.assertTrue(error.message.orEmpty().contains("AllowedIPs"))
    }


    @Test
    fun rejectsInvalidWireGuardDnsServer() {
        val privateKey = Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })
        val peerKey = Base64.getEncoder().encodeToString(ByteArray(32) { (it + 1).toByte() })
        val config = """[Interface]
PrivateKey = $privateKey
Address = 10.64.0.2/32
DNS = 999.999.999.999

[Peer]
PublicKey = $peerKey
AllowedIPs = 0.0.0.0/0
Endpoint = wireguard.example:51820
"""
        val error = assertThrows(IllegalArgumentException::class.java) {
            WireGuardConfigParser.parse(config)
        }
        org.junit.Assert.assertTrue(error.message.orEmpty().contains("DNS-сервер WireGuard"))
    }


    @Test
    fun parsesAndValidatesXrayJsonConfigDuringImport() {
        val json = """{"outbounds":[{"protocol":"vless","tag":"proxy","settings":{"vnext":[{"address":"edge.example","port":443,"users":[{"id":"11111111-1111-1111-1111-111111111111"}]}]}}]}"""
        val node = ProfileParser.parseText(json).single()
        assertEquals("JSON", node.protocol)
        assertEquals("edge.example", node.host)
        val config = org.json.JSONObject(app.tornex.vpn.engine.config.SingBoxConfigBuilder.build(node))
        assertEquals("tornex-urltest", config.getJSONObject("route").getString("final"))
    }

    @Test
    fun wrapsSingleSingBoxOutboundAndCreatesAndroidTun() {
        val json = """{"type":"vless","tag":"proxy","server":"edge.example","server_port":443,"uuid":"11111111-1111-1111-1111-111111111111"}"""
        val node = ProfileParser.parseText(json).single()
        val config = org.json.JSONObject(app.tornex.vpn.engine.config.SingBoxConfigBuilder.build(node))
        assertEquals("tun", config.getJSONArray("inbounds").getJSONObject(0).getString("type"))
        assertEquals("tornex-urltest", config.getJSONObject("route").getString("final"))
    }

    @Test
    fun rejectsSingBoxJsonWithoutOutboundsInsteadOfImportingUnusableProfile() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            ProfileParser.parseText("""{"inbounds":[{"type":"tun"}]}""")
        }
        org.junit.Assert.assertTrue(error.message.orEmpty().contains("outbounds"))
    }

}
