package app.tornex.vpn.subscription

import app.tornex.vpn.data.AppSnapshot
import app.tornex.vpn.data.NodeProfile
import app.tornex.vpn.data.SubscriptionProfile
import app.tornex.vpn.data.SubscriptionUsage

object SubscriptionManager {
    fun mergeRefresh(
        snapshot: AppSnapshot,
        subscriptionId: String,
        parsedNodes: List<NodeProfile>,
        refreshedAt: Long = System.currentTimeMillis(),
        usage: SubscriptionUsage? = null,
        webPageUrl: String? = null
    ): AppSnapshot {
        val currentSubscription = snapshot.subscriptions.firstOrNull { it.id == subscriptionId }
            ?: throw IllegalArgumentException("Подписка больше не существует")
        val uniqueParsed = parsedNodes.distinctBy { it.rawConfig }
        require(uniqueParsed.isNotEmpty()) { "Подписка не содержит серверов" }

        val reusable = snapshot.nodes
            .filter { it.subscriptionId == subscriptionId }
            .groupBy { it.rawConfig }
            .mapValues { (_, nodes) -> nodes.toMutableList() }

        val refreshedNodes = uniqueParsed.map { imported ->
            val candidates = reusable[imported.rawConfig]
            val old = if (candidates.isNullOrEmpty()) null else candidates.removeAt(0)
            imported.copy(
                id = old?.id ?: imported.id,
                // Keep user-edited display names when the same raw subscription profile refreshes.
                name = old?.name ?: imported.name,
                favorite = old?.favorite ?: false,
                addedAt = old?.addedAt ?: imported.addedAt,
                subscriptionId = subscriptionId
            )
        }

        val selectedOldNode = snapshot.nodes.firstOrNull {
            it.id == snapshot.selectedNodeId && it.subscriptionId == subscriptionId
        }
        val otherNodes = snapshot.nodes.filter { it.subscriptionId != subscriptionId }
        val nextSelected = if (selectedOldNode != null) {
            refreshedNodes.firstOrNull { it.rawConfig == selectedOldNode.rawConfig }?.id
                ?: refreshedNodes.firstOrNull()?.id
        } else snapshot.selectedNodeId

        val updatedSubscription = currentSubscription.copy(
            updatedAt = refreshedAt,
            nodeIds = refreshedNodes.map { it.id },
            usage = usage ?: currentSubscription.usage,
            webPageUrl = webPageUrl ?: currentSubscription.webPageUrl
        )
        return snapshot.copy(
            nodes = otherNodes + refreshedNodes,
            subscriptions = snapshot.subscriptions.map {
                if (it.id == subscriptionId) updatedSubscription else it
            },
            selectedNodeId = nextSelected
        )
    }

    fun removeNode(snapshot: AppSnapshot, nodeId: String): AppSnapshot {
        val node = snapshot.nodes.firstOrNull { it.id == nodeId } ?: return snapshot
        val remaining = snapshot.nodes.filterNot { it.id == nodeId }
        val subscriptions = snapshot.subscriptions.map { subscription ->
            if (subscription.id == node.subscriptionId) {
                subscription.copy(nodeIds = subscription.nodeIds.filterNot { it == nodeId })
            } else subscription
        }
        val selected = if (snapshot.selectedNodeId == nodeId) remaining.firstOrNull()?.id else snapshot.selectedNodeId
        return snapshot.copy(nodes = remaining, subscriptions = subscriptions, selectedNodeId = selected)
    }

    fun removeSubscription(snapshot: AppSnapshot, subscriptionId: String): AppSnapshot {
        if (snapshot.subscriptions.none { it.id == subscriptionId }) return snapshot
        val remaining = snapshot.nodes.filterNot { it.subscriptionId == subscriptionId }
        val selected = if (snapshot.nodes.any { it.id == snapshot.selectedNodeId && it.subscriptionId == subscriptionId }) {
            remaining.firstOrNull()?.id
        } else snapshot.selectedNodeId
        return snapshot.copy(
            nodes = remaining,
            subscriptions = snapshot.subscriptions.filterNot { it.id == subscriptionId },
            selectedNodeId = selected
        )
    }
}
