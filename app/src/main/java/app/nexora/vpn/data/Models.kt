package app.tornex.vpn.data

import java.util.UUID

data class NodeProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: String,
    val host: String,
    val port: Int,
    val rawConfig: String,
    val favorite: Boolean = false,
    val subscriptionId: String? = null,
    val addedAt: Long = System.currentTimeMillis()
)

data class SubscriptionUsage(
    val uploadBytes: Long? = null,
    val downloadBytes: Long? = null,
    val totalBytes: Long? = null,
    /** Unix epoch seconds, as sent by common subscription providers. */
    val expiresAtEpochSeconds: Long? = null,
    val fetchedAtMillis: Long = System.currentTimeMillis()
)

data class SubscriptionProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val nodeIds: List<String> = emptyList(),
    val usage: SubscriptionUsage? = null,
    val webPageUrl: String? = null
)

data class AppSettings(
    val dnsMode: String = "cloudflare",
    /** all = all apps via VPN; include = only selected apps; exclude = selected apps bypass VPN. */
    val routingMode: String = "all",
    val selectedPackages: List<String> = emptyList(),
    val directDomains: List<String> = emptyList(),
    val blockedDomains: List<String> = emptyList(),
    val autoReconnect: Boolean = true,
    val bypassLan: Boolean = true,
    /** This is a preference only; never claim system-level protection until native support is tested. */
    val killSwitchRequested: Boolean = false,
    /** Background HTTPS subscription refresh, scheduled no more frequently than once per 24 hours. */
    val autoRefreshSubscriptions: Boolean = false,
    /** Check all known endpoints on launch and after a subscription refresh. */
    val autoPingServers: Boolean = false,
    /** default = favourites/name, ping = fastest measured TCP endpoint first, name = alphabetical. */
    val serverSortOrder: String = "default",
    /** all / fast (≤100 ms) / medium (101–200 ms) / slow (>200 ms) / untested. */
    val serverPingFilter: String = "all"
)

data class AppSnapshot(
    val nodes: List<NodeProfile> = emptyList(),
    val subscriptions: List<SubscriptionProfile> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val selectedNodeId: String? = null
)
