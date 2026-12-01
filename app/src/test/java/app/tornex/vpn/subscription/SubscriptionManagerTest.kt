package app.tornex.vpn.subscription

import app.tornex.vpn.data.AppSnapshot
import app.tornex.vpn.data.NodeProfile
import app.tornex.vpn.data.SubscriptionProfile
import app.tornex.vpn.data.SubscriptionUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionManagerTest {
    @Test
    fun refreshPreservesMatchingNodeIdentityFavoriteAndSelection() {
        val subscription = SubscriptionProfile(id = "sub", name = "Main", url = "https://example.test/sub", nodeIds = listOf("old-a", "old-b"))
        val first = NodeProfile(id = "old-a", name = "A", protocol = "VLESS", host = "a.test", port = 443, rawConfig = "vless://a", favorite = true, subscriptionId = "sub", addedAt = 10L)
        val second = NodeProfile(id = "old-b", name = "B", protocol = "VLESS", host = "b.test", port = 443, rawConfig = "vless://b", subscriptionId = "sub", addedAt = 20L)
        val unrelated = NodeProfile(id = "manual", name = "Manual", protocol = "SOCKS5", host = "local.test", port = 1080, rawConfig = "socks5://manual")
        val snapshot = AppSnapshot(nodes = listOf(first, second, unrelated), subscriptions = listOf(subscription), selectedNodeId = "old-a")
        val updated = SubscriptionManager.mergeRefresh(
            snapshot,
            "sub",
            listOf(first.copy(name = "A updated"), NodeProfile(name = "C", protocol = "VLESS", host = "c.test", port = 443, rawConfig = "vless://c")),
            refreshedAt = 999L
        )
        assertEquals(setOf("old-a", "manual"), updated.nodes.map { it.id }.filter { it == "old-a" || it == "manual" }.toSet())
        assertEquals("old-a", updated.selectedNodeId)
        assertTrue(updated.nodes.first { it.id == "old-a" }.favorite)
        assertEquals(10L, updated.nodes.first { it.id == "old-a" }.addedAt)
        assertEquals(999L, updated.subscriptions.single().updatedAt)
        assertEquals(listOf("old-a", updated.nodes.first { it.rawConfig == "vless://c" }.id), updated.subscriptions.single().nodeIds)
        assertTrue(updated.nodes.any { it.id == "manual" })
        assertTrue(updated.nodes.none { it.id == "old-b" })
    }

    @Test
    fun refreshPreservesUserRenamedServerName() {
        val renamed = NodeProfile(
            id = "node", name = "Мой сервер", protocol = "VLESS", host = "edge.test",
            port = 443, rawConfig = "same-link", subscriptionId = "sub"
        )
        val subscription = SubscriptionProfile(
            id = "sub", name = "Feed", url = "https://example.test/sub", nodeIds = listOf("node")
        )
        val refreshed = SubscriptionManager.mergeRefresh(
            AppSnapshot(nodes = listOf(renamed), subscriptions = listOf(subscription)),
            "sub",
            listOf(renamed.copy(name = "Provider label"))
        )

        assertEquals("Мой сервер", refreshed.nodes.single().name)
    }

    @Test
    fun refreshFallsBackWhenSelectedNodeDisappears() {
        val old = NodeProfile(id = "old", name = "Old", protocol = "VLESS", host = "old.test", port = 443, rawConfig = "old-link", subscriptionId = "sub")
        val next = NodeProfile(id = "new", name = "New", protocol = "VLESS", host = "new.test", port = 443, rawConfig = "new-link")
        val snapshot = AppSnapshot(nodes = listOf(old), subscriptions = listOf(SubscriptionProfile(id = "sub", name = "S", url = "https://example.test")), selectedNodeId = "old")
        val updated = SubscriptionManager.mergeRefresh(snapshot, "sub", listOf(next), refreshedAt = 55L)
        assertEquals("new", updated.selectedNodeId)
    }

    @Test
    fun refreshRejectsMissingSubscriptionAndEmptyResults() {
        assertThrows(IllegalArgumentException::class.java) {
            SubscriptionManager.mergeRefresh(AppSnapshot(), "missing", emptyList())
        }
        val snapshot = AppSnapshot(subscriptions = listOf(SubscriptionProfile(id = "sub", name = "S", url = "https://example.test")))
        assertThrows(IllegalArgumentException::class.java) {
            SubscriptionManager.mergeRefresh(snapshot, "sub", emptyList())
        }
    }

    @Test
    fun removingNodeUnlinksItAndChangesSelection() {
        val node = NodeProfile(id = "node", name = "Node", protocol = "VLESS", host = "a.test", port = 443, rawConfig = "vless://a", subscriptionId = "sub")
        val fallback = NodeProfile(id = "fallback", name = "Fallback", protocol = "VLESS", host = "b.test", port = 443, rawConfig = "vless://b")
        val sub = SubscriptionProfile(id = "sub", name = "S", url = "https://example.test", nodeIds = listOf("node"))
        val result = SubscriptionManager.removeNode(AppSnapshot(nodes = listOf(node, fallback), subscriptions = listOf(sub), selectedNodeId = "node"), "node")
        assertEquals(listOf("fallback"), result.nodes.map { it.id })
        assertEquals("fallback", result.selectedNodeId)
        assertTrue(result.subscriptions.single().nodeIds.isEmpty())
    }

    @Test
    fun removingSubscriptionDeletesItsNodesButKeepsManualNodes() {
        val linked = NodeProfile(id = "linked", name = "Linked", protocol = "VLESS", host = "a.test", port = 443, rawConfig = "vless://a", subscriptionId = "sub")
        val manual = NodeProfile(id = "manual", name = "Manual", protocol = "SOCKS5", host = "local.test", port = 1080, rawConfig = "socks5://m")
        val result = SubscriptionManager.removeSubscription(
            AppSnapshot(nodes = listOf(linked, manual), subscriptions = listOf(SubscriptionProfile(id = "sub", name = "S", url = "https://example.test")), selectedNodeId = "linked"),
            "sub"
        )
        assertEquals(listOf("manual"), result.nodes.map { it.id })
        assertEquals("manual", result.selectedNodeId)
        assertTrue(result.subscriptions.isEmpty())
        assertEquals(result, SubscriptionManager.removeSubscription(result, "unknown"))
    }

    @Test
    fun refreshUpdatesUsageMetadataAndPreservesItWhenProviderOmitsHeaders() {
        val oldUsage = SubscriptionUsage(uploadBytes = 10L, downloadBytes = 20L, totalBytes = 100L, expiresAtEpochSeconds = 1_900_000_000L)
        val old = SubscriptionProfile(
            id = "sub", name = "Main", url = "https://example.test/sub",
            usage = oldUsage, webPageUrl = "https://example.test/account"
        )
        val node = NodeProfile(id = "n", name = "Node", protocol = "VLESS", host = "edge.test", port = 443, rawConfig = "link", subscriptionId = "sub")
        val snapshot = AppSnapshot(nodes = listOf(node), subscriptions = listOf(old))
        val refreshed = SubscriptionManager.mergeRefresh(snapshot, "sub", listOf(node.copy(name = "Refreshed")), refreshedAt = 777L)
        assertEquals(oldUsage, refreshed.subscriptions.single().usage)
        assertEquals("https://example.test/account", refreshed.subscriptions.single().webPageUrl)

        val nextUsage = SubscriptionUsage(uploadBytes = 15L, downloadBytes = 25L, totalBytes = 100L, expiresAtEpochSeconds = 1_910_000_000L)
        val withHeaders = SubscriptionManager.mergeRefresh(
            snapshot, "sub", listOf(node), refreshedAt = 888L,
            usage = nextUsage, webPageUrl = "https://example.test/new-account"
        )
        assertEquals(nextUsage, withHeaders.subscriptions.single().usage)
        assertEquals("https://example.test/new-account", withHeaders.subscriptions.single().webPageUrl)
    }

}
