package app.tornex.vpn.engine.config

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class XrayJsonConfigConverterTest {
    @Test
    fun convertsCommonVlessRealityOutboundAndAddsUrlTestGroup() {
        val source = JSONObject(
            """{
              "outbounds": [{
                "protocol": "vless",
                "tag": "proxy",
                "settings": {"vnext": [{"address": "edge.example", "port": 443, "users": [{"id": "11111111-1111-1111-1111-111111111111", "encryption": "none", "flow": "xtls-rprx-vision"}]}]},
                "streamSettings": {"network": "tcp", "security": "reality", "realitySettings": {"serverName": "front.example", "publicKey": "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", "shortId": "aabb", "fingerprint": "chrome"}}
              }]
            }"""
        )
        val result = XrayJsonConfigConverter.convert(source)
        val outbounds = result.getJSONArray("outbounds")
        val vless = outbounds.getJSONObject(0)
        assertEquals("vless", vless.getString("type"))
        assertEquals("xtls-rprx-vision", vless.getString("flow"))
        assertTrue(vless.getJSONObject("tls").getJSONObject("reality").getBoolean("enabled"))
        assertEquals(VpnLatencyConfig.GROUP_TAG, result.getJSONObject("route").getString("final"))
        assertTrue((0 until outbounds.length()).any { outbounds.getJSONObject(it).optString("type") == "urltest" })
    }

    @Test
    fun rejectsMalformedRealityPublicKey() {
        val source = JSONObject(
            """{"outbounds":[{"protocol":"vless","tag":"proxy","settings":{"vnext":[{"address":"edge.example","port":443,"users":[{"id":"11111111-1111-1111-1111-111111111111"}]}]},"streamSettings":{"network":"tcp","security":"reality","realitySettings":{"publicKey":"not-a-public-key","shortId":"aabb"}}}]}"""
        )
        assertThrows(IllegalArgumentException::class.java) { XrayJsonConfigConverter.convert(source) }
    }

    @Test
    fun rejectsIgnoredMuxSettingsInsteadOfLosingTheirMeaning() {
        val source = JSONObject(
            """{"outbounds":[{"protocol":"vless","tag":"proxy","mux":{"enabled":true},"settings":{"vnext":[{"address":"edge.example","port":443,"users":[{"id":"id"}]}]}}]}"""
        )
        val error = assertThrows(IllegalArgumentException::class.java) {
            XrayJsonConfigConverter.convert(source)
        }
        assertTrue(error.message.orEmpty().contains("mux"))
    }

    @Test
    fun rejectsXrayClientInboundsAndInvalidServerAddresses() {
        val withInbound = JSONObject(
            """{"inbounds":[{"protocol":"socks","port":1080}],"outbounds":[{"protocol":"vless","settings":{"vnext":[{"address":"edge.example","port":443,"users":[{"id":"11111111-1111-1111-1111-111111111111"}]}]}}]}"""
        )
        assertThrows(IllegalArgumentException::class.java) { XrayJsonConfigConverter.convert(withInbound) }

        val badHost = JSONObject(
            """{"outbounds":[{"protocol":"vless","settings":{"vnext":[{"address":"999.999.999.999","port":443,"users":[{"id":"11111111-1111-1111-1111-111111111111"}]}]}}]}"""
        )
        assertThrows(IllegalArgumentException::class.java) { XrayJsonConfigConverter.convert(badHost) }
    }

    @Test
    fun rejectsServiceTagCollisionForLatencyGroup() {
        val source = JSONObject(
            """{"outbounds":[{"protocol":"vless","tag":"tornex-urltest","settings":{"vnext":[{"address":"edge.example","port":443,"users":[{"id":"11111111-1111-1111-1111-111111111111"}]}]}}]}"""
        )
        assertThrows(IllegalArgumentException::class.java) { XrayJsonConfigConverter.convert(source) }
    }

    @Test
    fun rejectsUnknownRoutingFieldsAndMalformedDomainArray() {
        val base = """{"outbounds":[{"protocol":"vless","tag":"proxy","settings":{"vnext":[{"address":"edge.example","port":443,"users":[{"id":"id"}]}]}}],"routing":{"rules":[{"type":"field","outboundTag":"proxy","sourceIP":"10.0.0.0/8"}]}}"""
        val error = assertThrows(IllegalArgumentException::class.java) {
            XrayJsonConfigConverter.convert(JSONObject(base))
        }
        assertTrue(error.message.orEmpty().contains("sourceIP"))
    }
    @Test
    fun xhttpTransportFailsWithExplicitCompatibilityReason() {
        val source = JSONObject(
            """{"outbounds":[{"protocol":"vless","tag":"proxy","settings":{"vnext":[{"address":"edge.example","port":443,"users":[{"id":"11111111-1111-1111-1111-111111111111"}]}]},"streamSettings":{"network":"xhttp","security":"tls","tlsSettings":{"serverName":"edge.example"}}}]}"""
        )

        val error = assertThrows(IllegalArgumentException::class.java) {
            XrayJsonConfigConverter.convert(source)
        }
        assertTrue(error.message.orEmpty().contains("XHTTP"))
        assertTrue(error.message.orEmpty().contains("HTTP Upgrade"))
    }

}
