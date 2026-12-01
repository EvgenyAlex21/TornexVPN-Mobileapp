package app.tornex.vpn.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotDeltaTest {
    @Test
    fun unrelatedUiSettingsEditPreservesBackgroundSubscriptionRefresh() {
        val oldNode = NodeProfile(
            id = "node-1", name = "Old", protocol = "VLESS", host = "old.example",
            port = 443, rawConfig = "old-config", subscriptionId = "sub-1"
        )
        val base = AppSnapshot(
            nodes = listOf(oldNode),
            subscriptions = listOf(SubscriptionProfile(id = "sub-1", name = "Feed", url = "https://example.com/sub", nodeIds = listOf("node-1"))),
            settings = AppSettings(dnsMode = "cloudflare")
        )
        val refreshedNode = oldNode.copy(name = "New", host = "new.example", rawConfig = "new-config")
        val latest = base.copy(
            nodes = listOf(refreshedNode),
            subscriptions = base.subscriptions.map { it.copy(updatedAt = 1234L) }
        )
        val edited = base.copy(settings = base.settings.copy(dnsMode = "quad9"))

        val result = SnapshotDelta.rebase(base, edited, latest)

        assertEquals("quad9", result.settings.dnsMode)
        assertEquals("new-config", result.nodes.single().rawConfig)
        assertEquals("New", result.nodes.single().name)
        assertEquals(1234L, result.subscriptions.single().updatedAt)
    }

    @Test
    fun concurrentSubscriptionRefreshDoesNotDiscardUserDescriptionEdit() {
        val base = AppSnapshot(
            subscriptions = listOf(SubscriptionProfile(
                id = "sub-1", name = "Feed", url = "https://example.com/sub", description = "Old note"
            ))
        )
        val edited = base.copy(subscriptions = base.subscriptions.map { it.copy(description = "Моя заметка") })
        val latest = base.copy(subscriptions = base.subscriptions.map { it.copy(updatedAt = 1234L, webPageUrl = "https://example.com/account") })

        val result = SnapshotDelta.rebase(base, edited, latest)

        assertEquals("Моя заметка", result.subscriptions.single().description)
        assertEquals(1234L, result.subscriptions.single().updatedAt)
        assertEquals("https://example.com/account", result.subscriptions.single().webPageUrl)
    }

    @Test
    fun userFavoriteEditIsAppliedWithoutDiscardingRefreshedNodeFields() {
        val node = NodeProfile(
            id = "node-1", name = "Old", protocol = "VLESS", host = "old.example",
            port = 443, rawConfig = "old", favorite = false
        )
        val base = AppSnapshot(nodes = listOf(node))
        val edited = base.copy(nodes = listOf(node.copy(favorite = true)))
        val latest = base.copy(nodes = listOf(node.copy(name = "Updated", host = "new.example", rawConfig = "new")))

        val result = SnapshotDelta.rebase(base, edited, latest)

        assertTrue(result.nodes.single().favorite)
        assertEquals("Updated", result.nodes.single().name)
        assertEquals("new", result.nodes.single().rawConfig)
    }

    @Test
    fun unrelatedSettingsEditPreservesAutoPingPreferenceFromLatestSnapshot() {
        val base = AppSnapshot(settings = AppSettings(autoPingServers = false))
        val edited = base.copy(settings = base.settings.copy(dnsMode = "quad9", serverSortOrder = "ping"))
        val latest = base.copy(settings = base.settings.copy(autoPingServers = true, serverPingFilter = "fast"))

        val result = SnapshotDelta.rebase(base, edited, latest)

        assertEquals("quad9", result.settings.dnsMode)
        assertTrue(result.settings.autoPingServers)
        assertEquals("ping", result.settings.serverSortOrder)
        assertEquals("fast", result.settings.serverPingFilter)
    }

    @Test
    fun removingSubscriptionAlsoRemovesNodesAddedByConcurrentRefresh() {
        val originalNode = NodeProfile(
            id = "node-1", name = "One", protocol = "VLESS", host = "one.example",
            port = 443, rawConfig = "one", subscriptionId = "sub-1"
        )
        val base = AppSnapshot(
            nodes = listOf(originalNode),
            subscriptions = listOf(SubscriptionProfile(id = "sub-1", name = "Feed", url = "https://example.com/sub", nodeIds = listOf("node-1")))
        )
        val edited = base.copy(nodes = emptyList(), subscriptions = emptyList(), selectedNodeId = null)
        val concurrentlyAdded = originalNode.copy(id = "node-2", name = "Two", rawConfig = "two")
        val latest = base.copy(
            nodes = listOf(originalNode, concurrentlyAdded),
            subscriptions = base.subscriptions.map { it.copy(nodeIds = listOf("node-1", "node-2"), updatedAt = 456L) }
        )

        val result = SnapshotDelta.rebase(base, edited, latest)

        assertTrue(result.nodes.isEmpty())
        assertTrue(result.subscriptions.isEmpty())
        assertFalse(result.nodes.any { it.subscriptionId == "sub-1" })
    }

    @Test
    fun importedJsonDnsPreferenceSurvivesConcurrentSubscriptionRefresh() {
        val base = AppSnapshot(settings = AppSettings(useImportedJsonDns = false))
        val edited = base.copy(settings = base.settings.copy(useImportedJsonDns = true))
        val latest = base.copy(settings = base.settings.copy(autoPingServers = true, logLevel = "debug"))

        val result = SnapshotDelta.rebase(base, edited, latest)

        assertTrue(result.settings.useImportedJsonDns)
        assertTrue(result.settings.autoPingServers)
        assertEquals("debug", result.settings.logLevel)
    }

    @Test
    fun newTrafficAndRoutingSettingsSurviveConcurrentBackgroundChanges() {
        val base = AppSnapshot(settings = AppSettings())
        val addedRule = TrafficRouteRule(
            id = "rule-1", name = "Local bank", domains = listOf("bank.example"),
            ports = "443", network = "tcp", outbound = "direct"
        )
        val ruleSet = RemoteRuleSet(
            id = "rules-1", tag = "geo-local", url = "https://rules.example/geo-local.srs",
            format = "binary", outbound = "block"
        )
        val edited = base.copy(settings = base.settings.copy(
            mtu = 1450,
            dnsStrategy = "prefer_ipv6",
            multiplexEnabled = true,
            multiplexProtocol = "smux",
            tlsRecordFragment = true,
            routeRules = listOf(addedRule),
            remoteRuleSets = listOf(ruleSet),
            trafficPresetId = "tracker_block",
            useTrafficPreset = true,
            subscriptionRefreshIntervalMinutes = 720
        ))
        val latest = base.copy(settings = base.settings.copy(
            autoPingServers = true,
            logLevel = "debug",
            showSpeedInNotification = false
        ))

        val result = SnapshotDelta.rebase(base, edited, latest)

        assertEquals(1450, result.settings.mtu)
        assertEquals("prefer_ipv6", result.settings.dnsStrategy)
        assertTrue(result.settings.multiplexEnabled)
        assertEquals("smux", result.settings.multiplexProtocol)
        assertTrue(result.settings.tlsRecordFragment)
        assertEquals(listOf(addedRule), result.settings.routeRules)
        assertEquals(listOf(ruleSet), result.settings.remoteRuleSets)
        assertEquals("tracker_block", result.settings.trafficPresetId)
        assertTrue(result.settings.useTrafficPreset)
        assertEquals(720, result.settings.subscriptionRefreshIntervalMinutes)
        assertTrue(result.settings.autoPingServers)
        assertEquals("debug", result.settings.logLevel)
        assertFalse(result.settings.showSpeedInNotification)
    }



    @Test
    fun proxyDomainEditSurvivesConcurrentBackgroundSettingsUpdate() {
        val base = AppSnapshot(settings = AppSettings(directDomains = listOf("bank.example")))
        val edited = base.copy(settings = base.settings.copy(proxyDomains = listOf("vk.ru", "example.net")))
        val latest = base.copy(settings = base.settings.copy(autoPingServers = true, logLevel = "debug"))

        val result = SnapshotDelta.rebase(base, edited, latest)

        assertEquals(listOf("vk.ru", "example.net"), result.settings.proxyDomains)
        assertEquals(listOf("bank.example"), result.settings.directDomains)
        assertTrue(result.settings.autoPingServers)
        assertEquals("debug", result.settings.logLevel)
    }

    @Test
    fun presentationOnlySettingsDoNotRequireVpnRestartButCoreSettingsDo() {
        val base = AppSettings()
        assertFalse(vpnRuntimeConfigChanged(base, base.copy(serverSortOrder = "ping")))
        assertFalse(vpnRuntimeConfigChanged(base, base.copy(filterProfilesByNetwork = true)))
        assertFalse(vpnRuntimeConfigChanged(base, base.copy(showSpeedInNotification = false)))
        assertTrue(vpnRuntimeConfigChanged(base, base.copy(mtu = 1460)))
        assertTrue(vpnRuntimeConfigChanged(base, base.copy(latencyTestUrl = "https://example.org/ping")))
        assertTrue(vpnRuntimeConfigChanged(base, base.copy(proxyDomains = listOf("vk.ru"))))
        assertTrue(vpnRuntimeConfigChanged(base, base.copy(routeRules = listOf(TrafficRouteRule(name = "route", domains = listOf("example.org"))))))
    }
    @Test
    fun interfaceAndUdpSettingsSurviveConcurrentSubscriptionRefresh() {
        val base = AppSnapshot(settings = AppSettings())
        val edited = base.copy(settings = base.settings.copy(
            tunIpv4Cidr = "10.10.10.1/30",
            tunIpv6Cidr = "fd00::1/126",
            udpFragmentEnabled = true,
            vlessPacketEncoding = "packetaddr"
        ))
        val latest = base.copy(settings = base.settings.copy(autoPingServers = true))
        val result = SnapshotDelta.rebase(base, edited, latest)
        assertEquals("10.10.10.1/30", result.settings.tunIpv4Cidr)
        assertEquals("fd00::1/126", result.settings.tunIpv6Cidr)
        assertTrue(result.settings.udpFragmentEnabled)
        assertEquals("packetaddr", result.settings.vlessPacketEncoding)
        assertTrue(result.settings.autoPingServers)
    }


    @Test
    fun subscriptionEnabledToggleSurvivesConcurrentRefresh() {
        val node = NodeProfile(
            id = "node-1", name = "One", protocol = "VLESS", host = "one.example",
            port = 443, rawConfig = "config", subscriptionId = "sub-1"
        )
        val subscription = SubscriptionProfile(
            id = "sub-1", name = "Feed", url = "https://example.com/sub", nodeIds = listOf("node-1")
        )
        val base = AppSnapshot(nodes = listOf(node), subscriptions = listOf(subscription))
        val edited = base.copy(subscriptions = listOf(subscription.copy(enabled = false)))
        val latest = base.copy(subscriptions = listOf(subscription.copy(updatedAt = 1234L, usage = SubscriptionUsage(totalBytes = 1000L))))

        val result = SnapshotDelta.rebase(base, edited, latest)

        assertFalse(result.subscriptions.single().enabled)
        assertEquals(1234L, result.subscriptions.single().updatedAt)
        assertEquals(1000L, result.subscriptions.single().usage?.totalBytes)
    }

}
