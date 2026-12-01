package app.tornex.vpn.engine

import app.tornex.vpn.data.AppSettings
import app.tornex.vpn.data.NodeProfile
import app.tornex.vpn.engine.config.SingBoxConfigBuilder
import app.tornex.vpn.importer.ProfileParser
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class SingBoxConfigBuilderTest {
    @Test
    fun buildsVlessRealityWebSocketConfig() {
        val publicKey = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { it.toByte() })
        val profile = ProfileParser.parseLink(
            "vless://11111111-1111-1111-1111-111111111111@edge.example:443" +
                "?security=reality&sni=cdn.example&pbk=$publicKey&sid=0123&fp=chrome" +
                "&type=ws&host=cdn.example&path=%2Fgateway#Amsterdam"
        )
        val config = JSONObject(SingBoxConfigBuilder.build(profile))
        val outbound = config.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("vless", outbound.getString("type"))
        assertEquals("11111111-1111-1111-1111-111111111111", outbound.getString("uuid"))
        assertEquals("cdn.example", outbound.getJSONObject("tls").getString("server_name"))
        assertEquals(publicKey, outbound.getJSONObject("tls").getJSONObject("reality").getString("public_key"))
        assertEquals("/gateway", outbound.getJSONObject("transport").getString("path"))
        assertTrue(config.getJSONObject("route").getBoolean("auto_detect_interface"))
    }

    @Test
    fun generatedProfilesUseEncryptedBootstrapDnsAndTunnelDetouredDoh() {
        val profile = ProfileParser.parseLink(
            "vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=tls&sni=edge.example#Test"
        )
        val config = JSONObject(SingBoxConfigBuilder.build(profile, AppSettings(dnsMode = "quad9")))
        val servers = config.getJSONObject("dns").getJSONArray("servers")
        val bootstrap = servers.getJSONObject(0)
        val remote = servers.getJSONObject(1)
        assertEquals("tls", bootstrap.getString("type"))
        assertEquals("223.5.5.5", bootstrap.getString("server"))
        assertEquals(853, bootstrap.getInt("server_port"))
        assertEquals("dns.alidns.com", bootstrap.getJSONObject("tls").getString("server_name"))
        assertFalse(bootstrap.has("detour"))
        assertEquals("https", remote.getString("type"))
        assertEquals("proxy", remote.getString("detour"))
        assertEquals("9.9.9.9", remote.getString("server"))
        assertEquals("dns.quad9.net", remote.getJSONObject("tls").getString("server_name"))
        assertEquals("remote-dns", config.getJSONObject("dns").getString("final"))
    }

    @Test
    fun supportsDnsOverQuicAndHttp3WithTlsIdentity() {
        val profile = ProfileParser.parseLink(
            "vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=tls&sni=edge.example#Test"
        )
        val doq = JSONObject(SingBoxConfigBuilder.build(profile, AppSettings(remoteDnsProtocol = "quic")))
            .getJSONObject("dns").getJSONArray("servers").getJSONObject(1)
        assertEquals("quic", doq.getString("type"))
        assertEquals(853, doq.getInt("server_port"))
        assertEquals("cloudflare-dns.com", doq.getJSONObject("tls").getString("server_name"))
        assertEquals("proxy", doq.getString("detour"))

        val doh3 = JSONObject(SingBoxConfigBuilder.build(profile, AppSettings(remoteDnsProtocol = "h3")))
            .getJSONObject("dns").getJSONArray("servers").getJSONObject(1)
        assertEquals("h3", doh3.getString("type"))
        assertEquals(443, doh3.getInt("server_port"))
        assertEquals("/dns-query", doh3.getString("path"))
        assertEquals("cloudflare-dns.com", doh3.getJSONObject("tls").getString("server_name"))
    }

    @Test
    fun buildsVmessTlsWebSocketConfig() {
        val vmess = """{"v":"2","ps":"Test","add":"vmess.example","port":"443","id":"11111111-1111-1111-1111-111111111111","aid":"0","scy":"auto","net":"ws","host":"cdn.example","path":"/ws","tls":"tls","sni":"cdn.example","fp":"chrome"}"""
        val link = "vmess://" + Base64.getEncoder().encodeToString(vmess.toByteArray())
        val profile = ProfileParser.parseLink(link)
        val outbound = JSONObject(SingBoxConfigBuilder.build(profile)).getJSONArray("outbounds").getJSONObject(0)
        assertEquals("vmess", outbound.getString("type"))
        assertEquals("cdn.example", outbound.getJSONObject("tls").getString("server_name"))
        assertEquals("ws", outbound.getJSONObject("transport").getString("type"))
    }

    @Test
    fun buildsTrojanAndShadowsocks() {
        val trojan = ProfileParser.parseLink("trojan://pass@example.org:443?sni=front.example#Frankfurt")
        val trojanOut = JSONObject(SingBoxConfigBuilder.build(trojan)).getJSONArray("outbounds").getJSONObject(0)
        assertEquals("trojan", trojanOut.getString("type"))
        assertTrue(trojanOut.getJSONObject("tls").getBoolean("enabled"))

        val shadowsocks = ProfileParser.parseLink("ss://YWVzLTI1Ni1nY206cGFzcw==@example.net:8388#Tokyo")
        val ssOut = JSONObject(SingBoxConfigBuilder.build(shadowsocks)).getJSONArray("outbounds").getJSONObject(0)
        assertEquals("aes-256-gcm", ssOut.getString("method"))
        assertEquals("pass", ssOut.getString("password"))
    }

    @Test
    fun buildsSocksAndHysteria2() {
        val socks = ProfileParser.parseLink("socks5://user:pass@example.org:1080#SOCKS")
        val socksOut = JSONObject(SingBoxConfigBuilder.build(socks)).getJSONArray("outbounds").getJSONObject(0)
        assertEquals("user", socksOut.getString("username"))
        assertEquals("pass", socksOut.getString("password"))

        val hy2 = ProfileParser.parseLink("hy2://secret@example.net:443?obfs=salamander&obfs-password=hidden&sni=cdn.example#Fast")
        val hy2Out = JSONObject(SingBoxConfigBuilder.build(hy2)).getJSONArray("outbounds").getJSONObject(0)
        assertEquals("hysteria2", hy2Out.getString("type"))
        assertEquals("secret", hy2Out.getString("password"))
        assertEquals("salamander", hy2Out.getJSONObject("obfs").getString("type"))
        assertFalse(hy2Out.getJSONObject("tls").optBoolean("insecure", false))
    }
    @Test
    fun buildsLegacyBase64ShadowsocksLink() {
        val credentials = Base64.getEncoder().encodeToString("aes-256-gcm:pass@example.net:8388".toByteArray())
        val profile = ProfileParser.parseLink("ss://$credentials#Legacy")
        val outbound = JSONObject(SingBoxConfigBuilder.build(profile)).getJSONArray("outbounds").getJSONObject(0)
        assertEquals("aes-256-gcm", outbound.getString("method"))
        assertEquals("example.net", outbound.getString("server"))
    }

    @Test
    fun rejectsRealityLinkWithoutRequiredKeyMaterial() {
        val profile = ProfileParser.parseLink(
            "vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=reality&sni=cdn.example#Broken"
        )
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SingBoxConfigBuilder.build(profile)
        }
        assertTrue(error.message.orEmpty().contains("публичный ключ pbk"))
    }

    @Test
    fun buildsTuicAndAnyTlsOutboundsWithSecureTlsDefaults() {
        val tuic = ProfileParser.parseLink(
            "tuic://11111111-1111-1111-1111-111111111111:secret@example.net:443?congestion_control=bbr&udp_relay_mode=quic&heartbeat=15s&sni=front.example#TUIC"
        )
        val tuicOut = JSONObject(SingBoxConfigBuilder.build(tuic)).getJSONArray("outbounds").getJSONObject(0)
        assertEquals("tuic", tuicOut.getString("type"))
        assertEquals("bbr", tuicOut.getString("congestion_control"))
        assertEquals("quic", tuicOut.getString("udp_relay_mode"))
        assertFalse(tuicOut.getJSONObject("tls").optBoolean("insecure", false))
        assertFalse(tuicOut.getBoolean("zero_rtt_handshake"))

        val anytls = ProfileParser.parseLink(
            "anytls://secret@example.org:443?sni=front.example&idle_session_check_interval=20s&min_idle_session=2#AnyTLS"
        )
        val anytlsOut = JSONObject(SingBoxConfigBuilder.build(anytls)).getJSONArray("outbounds").getJSONObject(0)
        assertEquals("anytls", anytlsOut.getString("type"))
        assertEquals("secret", anytlsOut.getString("password"))
        assertEquals("20s", anytlsOut.getString("idle_session_check_interval"))
        assertEquals(2, anytlsOut.getInt("min_idle_session"))
        assertFalse(anytlsOut.getJSONObject("tls").optBoolean("insecure", false))
    }

    @Test
    fun buildsWireGuardEndpointConfig() {
        val privateKey = Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })
        val peerKey = Base64.getEncoder().encodeToString(ByteArray(32) { (it + 1).toByte() })
        val profile = ProfileParser.parseText("""[Interface]
PrivateKey = $privateKey
Address = 10.64.0.2/32
DNS = 10.64.0.1

[Peer]
PublicKey = $peerKey
AllowedIPs = 0.0.0.0/0, ::/0
Endpoint = wg.example.net:51820
PersistentKeepalive = 25
""").single()
        val config = JSONObject(SingBoxConfigBuilder.build(profile))
        val endpoint = config.getJSONArray("endpoints").getJSONObject(0)
        assertEquals("wireguard", endpoint.getString("type"))
        assertEquals(privateKey, endpoint.getString("private_key"))
        val peer = endpoint.getJSONArray("peers").getJSONObject(0)
        assertEquals("wg.example.net", peer.getString("address"))
        assertEquals(51820, peer.getInt("port"))
        assertEquals(25, peer.getInt("persistent_keepalive_interval"))
        assertEquals("wireguard-ep", config.getJSONObject("route").getString("final"))
        val dnsServers = config.getJSONObject("dns").getJSONArray("servers")
        assertEquals("tls", dnsServers.getJSONObject(0).getString("type"))
        assertEquals(853, dnsServers.getJSONObject(0).getInt("server_port"))
        assertEquals("10.64.0.1", dnsServers.getJSONObject(1).getString("server"))
        assertEquals("wireguard-ep", dnsServers.getJSONObject(1).getString("detour"))
    }

    @Test
    fun mapsHttpAndGrpcTransportFieldsToSingBoxSchema() {
        val http = ProfileParser.parseLink(
            "vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=tls&type=http&host=one.example%2Ctwo.example&path=%2Fapi#HTTP"
        )
        val httpTransport = JSONObject(SingBoxConfigBuilder.build(http))
            .getJSONArray("outbounds").getJSONObject(0).getJSONObject("transport")
        assertEquals("http", httpTransport.getString("type"))
        assertEquals(2, httpTransport.getJSONArray("host").length())

        val grpc = ProfileParser.parseLink(
            "vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=tls&type=grpc&serviceName=tunnel#GRPC"
        )
        val grpcTransport = JSONObject(SingBoxConfigBuilder.build(grpc))
            .getJSONArray("outbounds").getJSONObject(0).getJSONObject("transport")
        assertEquals("tunnel", grpcTransport.getString("service_name"))
    }


    @Test
    fun buildsAppSplitRoutingAndSelectedEncryptedDns() {
        val profile = ProfileParser.parseLink(
            "vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=tls&sni=edge.example#Test"
        )
        val settings = AppSettings(
            dnsMode = "google",
            routingMode = "include",
            selectedPackages = listOf("com.example.browser", "com.example.chat"),
            bypassLan = true
        )
        val config = JSONObject(SingBoxConfigBuilder.build(profile, settings))
        val tun = config.getJSONArray("inbounds").getJSONObject(0)
        assertEquals("com.example.browser", tun.getJSONArray("include_package").getString(0))
        assertEquals("com.example.chat", tun.getJSONArray("include_package").getString(1))
        assertTrue(tun.getBoolean("auto_route"))
        assertEquals("hijack", tun.getString("dns_mode"))
        val route = config.getJSONObject("route")
        assertEquals("tornex-urltest", route.getString("final"))
        val rules = route.getJSONArray("rules")
        assertEquals(2, rules.length())
        assertTrue(rules.getJSONObject(0).getBoolean("ip_is_private"))
        assertEquals("tornex-urltest", rules.getJSONObject(1).getString("outbound"))
        assertEquals(2, rules.getJSONObject(1).getJSONArray("package_name").length())
        val dns = config.getJSONObject("dns").getJSONArray("servers")
            .getJSONObject(1)
        assertEquals("8.8.8.8", dns.getString("server"))
        assertEquals("dns.google", dns.getJSONObject("tls").getString("server_name"))
    }


    @Test
    fun buildsExcludePackageFilterOnTunInbound() {
        val profile = ProfileParser.parseLink(
            "vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=tls&sni=edge.example#Test"
        )
        val config = JSONObject(
            SingBoxConfigBuilder.build(
                profile,
                AppSettings(routingMode = "exclude", selectedPackages = listOf("com.example.bank"))
            )
        )
        val tun = config.getJSONArray("inbounds").getJSONObject(0)
        assertEquals("com.example.bank", tun.getJSONArray("exclude_package").getString(0))
        assertFalse(tun.has("include_package"))
        assertTrue(tun.getBoolean("auto_route"))
        assertEquals("hijack", tun.getString("dns_mode"))
    }

    @Test
    fun domainOverridesInBypassModeAllowSpecificSitesToEnterVpn() {
        val profile = ProfileParser.parseLink(
            "vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=tls&sni=edge.example#Test"
        )
        val config = JSONObject(
            SingBoxConfigBuilder.build(
                profile,
                AppSettings(
                    routingMode = "exclude",
                    selectedPackages = listOf("com.example.social"),
                    proxyDomains = listOf("vk.ru"),
                    directDomains = listOf("bank.example"),
                    bypassLan = false
                )
            )
        )
        val tun = config.getJSONArray("inbounds").getJSONObject(0)
        assertFalse("TUN must see bypassed apps when domain overrides are configured", tun.has("exclude_package"))
        val rules = config.getJSONObject("route").getJSONArray("rules")
        val vpnRule = (0 until rules.length()).map { rules.getJSONObject(it) }
            .first { it.optJSONArray("domain_suffix")?.let { domains ->
                (0 until domains.length()).any { index -> domains.optString(index) == "vk.ru" }
            } == true }
        assertEquals("tornex-urltest", vpnRule.getString("outbound"))
        val appBypassRule = (0 until rules.length()).map { rules.getJSONObject(it) }
            .first { it.optJSONArray("package_name")?.let { packages ->
                (0 until packages.length()).any { index -> packages.optString(index) == "com.example.social" }
            } == true }
        assertEquals("direct", appBypassRule.getString("outbound"))
    }

    @Test
    fun customJsonDomainOverridesTakePrecedenceOverAppBypassSelection() {
        val custom = NodeProfile(
            name = "Custom",
            protocol = "JSON",
            host = "",
            port = 0,
            rawConfig = """{"inbounds":[{"type":"tun","exclude_package":["com.example.social"]}],"outbounds":[{"type":"vless","tag":"proxy","server":"edge.example","server_port":443,"uuid":"11111111-1111-1111-1111-111111111111"},{"type":"direct","tag":"direct"}],"route":{"final":"proxy"}}"""
        )
        val config = JSONObject(
            SingBoxConfigBuilder.build(
                custom,
                AppSettings(
                    routingMode = "exclude",
                    selectedPackages = listOf("com.example.social"),
                    proxyDomains = listOf("vk.ru"),
                    bypassLan = false
                )
            )
        )
        val tun = config.getJSONArray("inbounds").getJSONObject(0)
        assertFalse(tun.has("exclude_package"))
        val rules = config.getJSONObject("route").getJSONArray("rules")
        val proxyDomainRule = (0 until rules.length()).map { rules.getJSONObject(it) }
            .first { it.optJSONArray("domain_suffix")?.let { domains ->
                (0 until domains.length()).any { index -> domains.optString(index) == "vk.ru" }
            } == true }
        assertEquals("tornex-urltest", proxyDomainRule.getString("outbound"))
    }

    @Test
    fun includeModeWithoutSelectedApplicationsCannotGenerateTunConfig() {
        val profile = ProfileParser.parseLink(
            "vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=tls&sni=edge.example#Test"
        )
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SingBoxConfigBuilder.build(profile, AppSettings(routingMode = "include"))
        }
        assertTrue(error.message.orEmpty().contains("хотя бы одного"))
    }

    @Test
    fun customSingBoxJsonReceivesPackageAndDomainRulesWithoutDroppingExistingRules() {
        val custom = NodeProfile(
            name = "Custom",
            protocol = "JSON",
            host = "",
            port = 0,
            rawConfig = """
                {
                  "inbounds": [{"type":"tun","tag":"custom-tun","address":["172.19.0.1/30"],"auto_route":true}],
                  "outbounds": [{"type":"vless","tag":"proxy","server":"edge.example","server_port":443,"uuid":"11111111-1111-1111-1111-111111111111"},{"type":"direct","tag":"direct"}],
                  "route": {"final":"proxy","rules":[{"ip_is_private":true,"action":"route","outbound":"direct"}]}
                }
            """.trimIndent()
        )
        val config = JSONObject(
            SingBoxConfigBuilder.build(
                custom,
                AppSettings(
                    routingMode = "include",
                    selectedPackages = listOf("com.example.browser"),
                    directDomains = listOf("example.org"),
                    bypassLan = false
                )
            )
        )
        val tun = config.getJSONArray("inbounds").getJSONObject(0)
        assertEquals("com.example.browser", tun.getJSONArray("include_package").getString(0))
        assertTrue(tun.getBoolean("auto_route"))
        assertEquals("hijack", tun.getString("dns_mode"))
        val rules = config.getJSONObject("route").getJSONArray("rules")
        assertEquals("sniff", rules.getJSONObject(0).getString("action"))
        assertEquals("direct", rules.getJSONObject(1).getString("outbound"))
        assertEquals("tornex-urltest", rules.getJSONObject(2).getString("outbound"))
        assertEquals("direct", rules.getJSONObject(3).getString("outbound"))
        assertEquals(4, rules.length())
    }

    @Test
    fun includeOnlyCustomConfigForcesProxyAsFallbackRoute() {
        val custom = NodeProfile(
            name = "Custom direct-final",
            protocol = "JSON",
            host = "",
            port = 0,
            rawConfig = """{"inbounds":[{"type":"tun","tag":"tun-in"}],"outbounds":[{"type":"vless","tag":"proxy","server":"edge.example","server_port":443,"uuid":"11111111-1111-1111-1111-111111111111"},{"type":"direct","tag":"direct"}],"route":{"final":"direct"}}"""
        )
        val config = JSONObject(
            SingBoxConfigBuilder.build(
                custom,
                AppSettings(routingMode = "include", selectedPackages = listOf("com.example.browser"), bypassLan = false)
            )
        )
        assertEquals("tornex-urltest", config.getJSONObject("route").getString("final"))
        val tun = config.getJSONArray("inbounds").getJSONObject(0)
        assertEquals("com.example.browser", tun.getJSONArray("include_package").getString(0))
    }

    @Test
    fun customJsonIsHardenedWithDualStackTunAndEncryptedDns() {
        val custom = NodeProfile(
            name = "Custom DNS",
            protocol = "JSON",
            host = "",
            port = 0,
            rawConfig = """{"inbounds":[{"type":"tun","tag":"tun-in","address":["10.8.0.1/30"]}],"outbounds":[{"type":"vless","tag":"proxy","server":"edge.example","server_port":443,"uuid":"11111111-1111-1111-1111-111111111111"},{"type":"direct","tag":"direct"}],"dns":{"servers":[{"type":"https","tag":"custom-doh","server":"resolver.example","server_port":443}]},"route":{"final":"proxy"}}"""
        )
        val config = JSONObject(SingBoxConfigBuilder.build(custom))
        val tun = config.getJSONArray("inbounds").getJSONObject(0)
        val addresses = tun.getJSONArray("address")
        assertEquals(2, addresses.length())
        assertTrue((0 until addresses.length()).any { addresses.getString(it).contains(":") })
        val dns = config.getJSONObject("dns")
        val servers = dns.getJSONArray("servers")
        val imported = servers.getJSONObject(0)
        assertEquals("tornex-urltest", imported.getString("detour"))
        assertEquals("resolver.example", imported.getJSONObject("tls").getString("server_name"))
        assertEquals("https", servers.getJSONObject(2).getString("type"))
        assertEquals("tornex-urltest", servers.getJSONObject(2).getString("detour"))
        assertEquals("tornex-urltest", config.getJSONObject("route").getString("final"))
        assertEquals("tornex-bootstrap-dot", config.getJSONObject("route").getString("default_domain_resolver"))
    }

    @Test
    fun customJsonAllAppsForcesProxyFallbackAndClearsStalePackageFilters() {
        val custom = NodeProfile(
            name = "Custom direct default",
            protocol = "JSON",
            host = "",
            port = 0,
            rawConfig = """{"inbounds":[{"type":"tun","include_package":["com.example.only"],"exclude_package":["com.example.excluded"]}],"outbounds":[{"type":"vless","tag":"proxy","server":"edge.example","server_port":443,"uuid":"11111111-1111-1111-1111-111111111111"},{"type":"direct","tag":"direct"}],"route":{"final":"direct"}}"""
        )
        val config = JSONObject(SingBoxConfigBuilder.build(custom, AppSettings(routingMode = "all")))
        val tun = config.getJSONArray("inbounds").getJSONObject(0)
        assertFalse(tun.has("include_package"))
        assertFalse(tun.has("exclude_package"))
        assertEquals("tornex-urltest", config.getJSONObject("route").getString("final"))
    }


    @Test
    fun rejectsLinkThatDisablesTlsCertificateVerification() {
        val profile = ProfileParser.parseLink(
            "trojan://pass@example.org:443?sni=front.example&allowInsecure=1#Unsafe"
        )
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SingBoxConfigBuilder.build(profile)
        }
        assertTrue(error.message.orEmpty().contains("отключает проверку TLS-сертификата"))
    }


    @Test
    fun preservesImportedJsonDnsWhenExplicitlyRequested() {
        val custom = NodeProfile(
            name = "Custom DNS source",
            protocol = "JSON",
            host = "",
            port = 0,
            rawConfig = """{"inbounds":[{"type":"tun","tag":"tun-in"}],"outbounds":[{"type":"vless","tag":"proxy","server":"edge.example","server_port":443,"uuid":"11111111-1111-1111-1111-111111111111"},{"type":"direct","tag":"direct"}],"dns":{"servers":[{"type":"https","tag":"provider-doh","server":"resolver.example","server_port":443}],"rules":[{"domain_suffix":["internal.example"],"action":"route","server":"provider-doh"}],"final":"provider-doh","strategy":"ipv6_only"},"route":{"final":"proxy"}}"""
        )
        val config = JSONObject(SingBoxConfigBuilder.build(custom, AppSettings(
            useImportedJsonDns = true,
            dnsStrategy = "prefer_ipv4",
            remoteDnsAddress = "1.1.1.1",
            fakeDnsEnabled = true,
            localDnsEnabled = true
        )))
        val dns = config.getJSONObject("dns")
        val servers = dns.getJSONArray("servers")
        assertEquals(2, servers.length()) // imported resolver + bootstrap only
        assertEquals("provider-doh", dns.getString("final"))
        assertEquals("ipv6_only", dns.getString("strategy"))
        assertEquals("provider-doh", dns.getJSONArray("rules").getJSONObject(0).getString("server"))
        // Imported external resolvers remain selected, but secure transports are forced
        // through the proxy outbound and may never disable certificate verification.
        val importedResolver = servers.getJSONObject(0)
        assertEquals("proxy", importedResolver.getString("detour"))
        assertEquals("resolver.example", importedResolver.getJSONObject("tls").getString("server_name"))
        assertTrue(importedResolver.getJSONObject("tls").getBoolean("enabled"))
        assertFalse(importedResolver.getJSONObject("tls").getBoolean("insecure"))
        assertEquals("tornex-bootstrap-dot", config.getJSONObject("route").getString("default_domain_resolver"))
    }

    @Test
    fun customJsonReceivesSelectedKernelLogLevelAndMtu() {
        val custom = NodeProfile(
            name = "Custom settings",
            protocol = "JSON",
            host = "",
            port = 0,
            rawConfig = """{"inbounds":[{"type":"tun","address":["172.19.0.1/30"]}],"outbounds":[{"type":"vless","tag":"proxy","server":"edge.example","server_port":443,"uuid":"11111111-1111-1111-1111-111111111111"}]}"""
        )
        val config = JSONObject(SingBoxConfigBuilder.build(custom, AppSettings(mtu = 1460, logLevel = "debug")))
        assertEquals("debug", config.getJSONObject("log").getString("level"))
        assertEquals(1460, config.getJSONArray("inbounds").getJSONObject(0).getInt("mtu"))
    }

    @Test
    fun rejectsCustomJsonWithTlsVerificationDisabled() {
        val custom = NodeProfile(
            name = "Unsafe TLS",
            protocol = "JSON",
            host = "",
            port = 0,
            rawConfig = """{"inbounds":[{"type":"tun"}],"outbounds":[{"type":"vless","tag":"proxy","server":"edge.example","server_port":443,"uuid":"11111111-1111-1111-1111-111111111111","tls":{"enabled":true,"insecure":true}},{"type":"direct","tag":"direct"}]}"""
        )
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SingBoxConfigBuilder.build(custom)
        }
        assertTrue(error.message.orEmpty().contains("TLS-проверка сертификата отключена"))
    }

    @Test
    fun rejectsImportedCatchAllDirectRoute() {
        val custom = NodeProfile(
            name = "Unsafe direct catch-all",
            protocol = "JSON",
            host = "",
            port = 0,
            rawConfig = """{"inbounds":[{"type":"tun"}],"outbounds":[{"type":"vless","tag":"proxy","server":"edge.example","server_port":443,"uuid":"11111111-1111-1111-1111-111111111111"},{"type":"direct","tag":"direct"}],"route":{"rules":[{"outbound":"direct"}]}}"""
        )
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SingBoxConfigBuilder.build(custom)
        }
        assertTrue(error.message.orEmpty().contains("direct без условий"))
    }

    @Test
    fun rejectsLogicalCatchAllDirectRoute() {
        val custom = NodeProfile(
            name = "Unsafe logical direct catch-all",
            protocol = "JSON",
            host = "",
            port = 0,
            rawConfig = """{"inbounds":[{"type":"tun"}],"outbounds":[{"type":"vless","tag":"proxy","server":"edge.example","server_port":443,"uuid":"11111111-1111-1111-1111-111111111111"},{"type":"direct","tag":"direct"}],"route":{"rules":[{"type":"logical","mode":"or","rules":[],"action":"route","outbound":"direct"}]}}"""
        )
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SingBoxConfigBuilder.build(custom)
        }
        assertTrue(error.message.orEmpty().contains("direct без условий"))
    }

    @Test
    fun customJsonRejectsPlaintextDnsTransport() {
        val custom = NodeProfile(
            name = "Custom plain DNS",
            protocol = "JSON",
            host = "",
            port = 0,
            rawConfig = """{"inbounds":[{"type":"tun"}],"outbounds":[{"type":"vless","tag":"proxy","server":"edge.example","server_port":443,"uuid":"11111111-1111-1111-1111-111111111111"}],"dns":{"servers":[{"type":"udp","tag":"plain","server":"8.8.8.8"}]}}"""
        )
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SingBoxConfigBuilder.build(custom)
        }
        assertTrue(error.message.orEmpty().contains("Небезопасный"))
    }

    @Test
    fun appliesMtuDnsMuxAndTlsFragmentSettingsToGeneratedConfig() {
        val profile = ProfileParser.parseLink(
            "vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=tls&sni=edge.example#Advanced"
        )
        val config = JSONObject(SingBoxConfigBuilder.build(profile, AppSettings(
            mtu = 1450,
            dnsStrategy = "prefer_ipv6",
            multiplexEnabled = true,
            multiplexProtocol = "smux",
            multiplexMaxConnections = 6,
            tlsRecordFragment = true,
            tlsFragmentFallbackDelayMillis = 750,
            logLevel = "debug",
            latencyTestUrl = "https://example.org/ping"
        )))
        assertEquals(1450, config.getJSONArray("inbounds").getJSONObject(0).getInt("mtu"))
        assertEquals("prefer_ipv6", config.getJSONObject("dns").getString("strategy"))
        assertEquals("debug", config.getJSONObject("log").getString("level"))
        assertEquals("https://example.org/ping", config.getJSONArray("outbounds").getJSONObject(3).getString("url"))
        val outbound = config.getJSONArray("outbounds").getJSONObject(0)
        val mux = outbound.getJSONObject("multiplex")
        assertTrue(mux.getBoolean("enabled"))
        assertEquals("smux", mux.getString("protocol"))
        assertEquals(6, mux.getInt("max_connections"))
        val tls = outbound.getJSONObject("tls")
        assertFalse(tls.getBoolean("fragment"))
        assertTrue(tls.getBoolean("record_fragment"))
        assertEquals("750ms", tls.getString("fragment_fallback_delay"))
    }

    @Test
    fun buildsFakeDnsAndAuthenticatedSeparateLocalProxyInbounds() {
        val profile = ProfileParser.parseLink("vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=tls&sni=edge.example#Test")
        val settings = AppSettings(
            fakeDnsEnabled = true,
            localProxyEnabled = true,
            localProxyAllowLan = true,
            localProxyAuthEnabled = true,
            localProxyUsername = "tornex-test",
            localProxyPassword = "0123456789abcdef0123456789abcdef"
        )
        val config = JSONObject(SingBoxConfigBuilder.build(profile, settings))
        val dns = config.getJSONObject("dns")
        assertTrue(dns.getBoolean("reverse_mapping"))
        assertTrue(config.getJSONObject("experimental").getJSONObject("cache_file").getBoolean("enabled"))
        assertTrue(config.getJSONObject("experimental").getJSONObject("cache_file").getBoolean("store_fakeip"))
        assertEquals("fakeip", dns.getJSONArray("servers").getJSONObject(2).getString("type"))
        val inbounds = config.getJSONArray("inbounds")
        assertEquals("0.0.0.0", inbounds.getJSONObject(1).getString("listen"))
        assertEquals("socks", inbounds.getJSONObject(1).getString("type"))
        assertEquals("tornex-test", inbounds.getJSONObject(1).getJSONArray("users").getJSONObject(0).getString("username"))
        assertEquals("http", inbounds.getJSONObject(2).getString("type"))
        assertEquals(10809, inbounds.getJSONObject(2).getInt("listen_port"))
    }

    @Test
    fun rejectsLanProxyWithoutAuthentication() {
        val profile = ProfileParser.parseLink("vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=tls&sni=edge.example#Test")
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SingBoxConfigBuilder.build(profile, AppSettings(localProxyEnabled = true, localProxyAllowLan = true, localProxyAuthEnabled = false))
        }
        assertTrue(error.message.orEmpty().contains("авторизации"))
    }

    @Test
    fun tunAddressUdpFragmentAndVlessPacketEncodingAreApplied() {
        val profile = ProfileParser.parseLink(
            "vless://11111111-1111-1111-1111-111111111111@edge.example:443?security=tls&sni=edge.example#Advanced"
        )
        val settings = AppSettings(
            tunIpv4Cidr = "10.10.10.1/30",
            tunIpv6Cidr = "fd00::1/126",
            udpFragmentEnabled = true,
            vlessPacketEncoding = "packetaddr"
        )
        val config = JSONObject(SingBoxConfigBuilder.build(profile, settings))
        val tun = config.getJSONArray("inbounds").getJSONObject(0)
        assertEquals("10.10.10.1/30", tun.getJSONArray("address").getString(0))
        assertEquals("fd00::1/126", tun.getJSONArray("address").getString(1))
        val outbound = config.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("packetaddr", outbound.getString("packet_encoding"))
        assertTrue(outbound.getBoolean("udp_fragment"))
    }

    @Test
    fun fakeDnsRulesArePrependedWithoutOverwritingExistingCustomRules() {
        val profile = NodeProfile(
            name = "Custom DNS", protocol = "JSON", host = "edge.example", port = 443,
            rawConfig = """{
                "inbounds":[{"type":"tun","tag":"tun-in","address":["172.19.0.1/30"]}],
                "outbounds":[{"type":"vless","tag":"proxy","server":"edge.example","server_port":443,"uuid":"11111111-1111-1111-1111-111111111111"},{"type":"direct","tag":"direct"}],
                "dns":{"servers":[{"type":"local","tag":"existing-local"}],"rules":[{"domain_suffix":["internal.example"],"action":"route","server":"existing-local"}]},
                "route":{"rules":[{"domain_suffix":["internal.example"],"outbound":"direct"}]}
            }"""
        )
        val config = JSONObject(SingBoxConfigBuilder.build(profile, AppSettings(fakeDnsEnabled = true)))
        val dnsRules = config.getJSONObject("dns").getJSONArray("rules")
        assertEquals("fakeip", dnsRules.getJSONObject(0).getString("server"))
        assertEquals("existing-local", dnsRules.getJSONObject(1).getString("server"))
        val routeRules = config.getJSONObject("route").getJSONArray("rules")
        assertEquals("198.18.0.0/15", routeRules.getJSONObject(0).getJSONArray("ip_cidr").getString(0))
        assertTrue((0 until routeRules.length()).any { index ->
            routeRules.getJSONObject(index).optJSONArray("domain_suffix")?.optString(0) == "internal.example"
        })
    }

}
