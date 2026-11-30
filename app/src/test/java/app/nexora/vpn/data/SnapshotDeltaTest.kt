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
}
