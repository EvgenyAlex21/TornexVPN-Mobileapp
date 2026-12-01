package app.tornex.vpn.engine.config

import app.tornex.vpn.data.AppSettings
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RoutingPolicyCompilerTest {
    @Test fun allTrafficUsesProxyAndKeepsLanDirect() {
        val route = RoutingPolicyCompiler.buildRoute(AppSettings(), "proxy")
        assertEquals("proxy", route.getString("final"))
        val rules = route.getJSONArray("rules")
        assertEquals(1, rules.length())
        assertTrue(rules.getJSONObject(0).getBoolean("ip_is_private"))
        assertEquals("direct", rules.getJSONObject(0).getString("outbound"))
        assertEquals("route", rules.getJSONObject(0).getString("action"))
    }

    @Test fun includeModeRoutesOnlySelectedPackagesThroughVpn() {
        val route = RoutingPolicyCompiler.buildRoute(
            AppSettings(routingMode = "include", selectedPackages = listOf("com.example.mail", "com.example.maps"), bypassLan = false),
            "proxy"
        )
        assertEquals("proxy", route.getString("final"))
        val appRule = route.getJSONArray("rules").getJSONObject(0)
        assertEquals("route", appRule.getString("action"))
        assertEquals("proxy", appRule.getString("outbound"))
        assertEquals(2, appRule.getJSONArray("package_name").length())
    }

    @Test fun excludeModeRoutesSelectedPackagesDirectAndRestThroughVpn() {
        val route = RoutingPolicyCompiler.buildRoute(
            AppSettings(routingMode = "exclude", selectedPackages = listOf("com.example.bank"), bypassLan = false),
            "proxy"
        )
        assertEquals("proxy", route.getString("final"))
        assertEquals("direct", route.getJSONArray("rules").getJSONObject(0).getString("outbound"))
    }

    @Test fun includeModeWithoutAppsFailsClosed() {
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            RoutingPolicyCompiler.buildRoute(
                AppSettings(routingMode = "include", selectedPackages = emptyList(), bypassLan = false),
                "proxy"
            )
        }
        assertTrue(error.message.orEmpty().contains("хотя бы одного"))
    }

    @Test fun packageNamesAreSanitizedAndDeduplicated() {
        val route = RoutingPolicyCompiler.buildRoute(
            AppSettings(routingMode = "include", selectedPackages = listOf("com.example.app", "bad name", "com.example.app", "a..b"), bypassLan = false),
            "proxy"
        )
        val names = route.getJSONArray("rules").getJSONObject(0).getJSONArray("package_name")
        assertEquals(1, names.length())
        assertEquals("com.example.app", names.getString(0))
    }

    @Test fun rejectsTooManyPackages() {
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            RoutingPolicyCompiler.buildRoute(
                AppSettings(routingMode = "include", selectedPackages = (1..501).map { "com.example.app$it" }),
                "proxy"
            )
        }
        assertTrue(error.message.orEmpty().contains("Слишком много"))
    }

    @Test fun directAndBlockedDomainRulesAreCompiledBeforeAppSelection() {
        val route = RoutingPolicyCompiler.buildRoute(
            AppSettings(
                routingMode = "exclude",
                selectedPackages = listOf("com.example.bank"),
                directDomains = listOf("example.net", "example.org"),
                blockedDomains = listOf("ads.example", "track.example"),
                bypassLan = true
            ),
            "proxy"
        )
        val rules = route.getJSONArray("rules")
        assertEquals(5, rules.length())
        assertEquals("sniff", rules.getJSONObject(0).getString("action"))
        assertTrue(rules.getJSONObject(1).has("ip_is_private"))
        assertEquals("reject", rules.getJSONObject(2).getString("action"))
        assertEquals("route", rules.getJSONObject(3).getString("action"))
        assertEquals("direct", rules.getJSONObject(3).getString("outbound"))
        assertEquals("direct", rules.getJSONObject(4).getString("outbound"))
    }

    @Test
    fun explicitDomainRoutingOverridesGenericQuicDirectMode() {
        val rules = RoutingPolicyCompiler.buildRoute(
            AppSettings(
                proxyDomains = listOf("vk.ru"),
                quicMode = "direct",
                bypassLan = false
            ),
            "proxy"
        ).getJSONArray("rules")
        assertEquals("sniff", rules.getJSONObject(0).getString("action"))
        val domainRule = rules.getJSONObject(1)
        assertEquals("proxy", domainRule.getString("outbound"))
        assertTrue((0 until domainRule.getJSONArray("domain_suffix").length()).any {
            domainRule.getJSONArray("domain_suffix").getString(it) == "vk.ru"
        })
        assertEquals("direct", rules.getJSONObject(2).getString("outbound"))
        assertTrue(rules.getJSONObject(2).getJSONArray("protocol").getString(0) == "quic")
    }

    @Test
    fun explicitProxyDomainsAreRoutedThroughVpnBeforeAppSelection() {
        val route = RoutingPolicyCompiler.buildRoute(
            AppSettings(
                routingMode = "exclude",
                selectedPackages = listOf("com.example.social"),
                directDomains = listOf("bank.example"),
                proxyDomains = listOf("vk.ru", "example.net"),
                bypassLan = false
            ),
            "proxy"
        )
        val rules = route.getJSONArray("rules")
        assertEquals("sniff", rules.getJSONObject(0).getString("action"))
        val directRule = rules.getJSONObject(1)
        assertEquals("direct", directRule.getString("outbound"))
        val proxyRule = rules.getJSONObject(2)
        assertEquals("route", proxyRule.getString("action"))
        assertEquals("proxy", proxyRule.getString("outbound"))
        assertTrue((0 until proxyRule.getJSONArray("domain_suffix").length()).any {
            proxyRule.getJSONArray("domain_suffix").getString(it) == "vk.ru"
        })
        assertEquals("direct", rules.getJSONObject(3).getString("outbound"))
    }

    @Test fun parsesInternationalAndWildcardDomainsToAsciiSuffixes() {
        val domains = RoutingPolicyCompiler.parseDomainLines("*.пример.рф\nexample.com\nexample.com")
        assertEquals(2, domains.size)
        assertTrue(domains.contains("xn--e1afmkfd.xn--p1ai"))
        assertTrue(domains.contains("example.com"))
    }

    @Test fun rejectsUrlOrPortWhereOnlyDomainIsAllowed() {
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            RoutingPolicyCompiler.parseDomainLines("https://example.com:443/path")
        }
        assertTrue(error.message.orEmpty().contains("без протокола"))
    }

    @Test fun rejectsMoreThanTwoHundredDomainsInOneList() {
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            RoutingPolicyCompiler.parseDomainLines((1..201).joinToString("\n") { "host$it.example" })
        }
        assertTrue(error.message.orEmpty().contains("не более 200"))
    }


    @Test fun domainRulesArePrecededByProtocolSniff() {
        val route = RoutingPolicyCompiler.buildRoute(
            AppSettings(directDomains = listOf("example.net"), bypassLan = false),
            "proxy"
        )
        assertEquals("sniff", route.getJSONArray("rules").getJSONObject(0).getString("action"))
    }

    @Test
    fun customRulesCompileDomainIpPortNetworkAndActions() {
        val settings = AppSettings(
            bypassLan = false,
            sniffingEnabled = true,
            routeRules = listOf(
                app.tornex.vpn.data.TrafficRouteRule(
                    name = "UDP media",
                    domains = listOf("full:media.example", "keyword:cdn", "regexp:^edge\\.example$"),
                    ipCidrs = listOf("203.0.113.0/24"),
                    ports = "443,1000-2000",
                    network = "udp",
                    outbound = "block"
                )
            )
        )
        val rules = RoutingPolicyCompiler.buildRoute(settings, "proxy").getJSONArray("rules")
        assertEquals("sniff", rules.getJSONObject(0).getString("action"))
        val rule = rules.getJSONObject(1)
        assertEquals("reject", rule.getString("action"))
        assertEquals("media.example", rule.getJSONArray("domain").getString(0))
        assertEquals("cdn", rule.getJSONArray("domain_keyword").getString(0))
        assertEquals("203.0.113.0/24", rule.getJSONArray("ip_cidr").getString(0))
        assertEquals(443, rule.getJSONArray("port").getInt(0))
        assertEquals("1000:2000", rule.getJSONArray("port_range").getString(0))
        assertEquals("udp", rule.getJSONArray("network").getString(0))
    }

    @Test
    fun customRulesCanMatchIcmpTraffic() {
        val route = RoutingPolicyCompiler.buildRoute(
            AppSettings(
                bypassLan = false,
                routeRules = listOf(
                    app.tornex.vpn.data.TrafficRouteRule(
                        name = "ICMP only", network = "icmp", outbound = "direct"
                    )
                )
            ),
            "proxy"
        )
        val rule = route.getJSONArray("rules").getJSONObject(0)
        assertEquals("icmp", rule.getJSONArray("network").getString(0))
        assertEquals("direct", rule.getString("outbound"))
    }

    @Test
    fun remoteRuleSetsAreDeclaredAndMappedToTheirSelectedOutbound() {
        val settings = AppSettings(
            bypassLan = false,
            remoteRuleSets = listOf(
                app.tornex.vpn.data.RemoteRuleSet(
                    tag = "block-list", url = "https://rules.example/block.srs", format = "binary", outbound = "block"
                )
            )
        )
        val route = RoutingPolicyCompiler.buildRoute(settings, "proxy")
        val declared = route.getJSONArray("rule_set").getJSONObject(0)
        assertEquals("remote", declared.getString("type"))
        assertEquals("block-list", declared.getString("tag"))
        assertEquals("binary", declared.getString("format"))
        assertEquals("https://rules.example/block.srs", declared.getString("url"))
        assertEquals("proxy", declared.getJSONObject("http_client").getString("detour"))
        val rule = route.getJSONArray("rules").getJSONObject(0)
        assertEquals("block-list", rule.getJSONArray("rule_set").getString(0))
        assertEquals("reject", rule.getString("action"))
    }

    @Test
    fun builtInTrafficPresetsGenerateActualRouteRules() {
        val route = RoutingPolicyCompiler.buildRoute(
            AppSettings(bypassLan = false, useTrafficPreset = true, trafficPresetId = "ru_direct"),
            "proxy"
        )
        val rules = route.getJSONArray("rules")
        assertEquals("sniff", rules.getJSONObject(0).getString("action"))
        assertEquals("route", rules.getJSONObject(1).getString("action"))
        assertTrue(rules.getJSONObject(1).has("domain_regex"))
        assertEquals("direct", rules.getJSONObject(1).getString("outbound"))
    }

    @Test
    fun ipStrategyEmitsResolveActionBeforeIpRules() {
        val route = RoutingPolicyCompiler.buildRoute(
            AppSettings(
                bypassLan = false,
                domainStrategy = "ip_on_demand",
                routeRules = listOf(app.tornex.vpn.data.TrafficRouteRule(
                    name = "Network", ipCidrs = listOf("198.51.100.0/24"), outbound = "direct"
                ))
            ),
            "proxy"
        )
        assertEquals("resolve", route.getJSONArray("rules").getJSONObject(0).getString("action"))
        assertEquals("route", route.getJSONArray("rules").getJSONObject(1).getString("action"))
    }

}
