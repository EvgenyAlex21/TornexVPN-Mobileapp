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

data class TrafficRouteRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val domains: List<String> = emptyList(),
    val ipCidrs: List<String> = emptyList(),
    val ports: String = "",
    /** all, tcp, udp */
    val network: String = "all",
    /** proxy, direct, block */
    val outbound: String = "proxy"
)

data class RemoteRuleSet(
    val id: String = UUID.randomUUID().toString(),
    val tag: String,
    val url: String,
    /** Sing-box 1.14 accepts source JSON or binary SRS rule sets. */
    val format: String = "binary",
    val outbound: String = "direct",
    val enabled: Boolean = true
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
    /** Background HTTPS subscription refresh. WorkManager still enforces a 15-minute minimum. */
    val autoRefreshSubscriptions: Boolean = false,
    /** Check all known endpoints on launch and after a subscription refresh. */
    val autoPingServers: Boolean = false,
    /** default = favourites/name, ping = fastest measured TCP endpoint first, name = alphabetical. */
    val serverSortOrder: String = "default",
    /** all / fast (≤100 ms) / medium (101–200 ms) / slow (>200 ms) / untested. */
    val serverPingFilter: String = "all",
    /** HTTPS endpoint used by sing-box urltest groups for tunnel RTT. */
    val latencyTestUrl: String = "https://www.gstatic.com/generate_204",
    // Subscription refresh behavior. WorkManager's minimum periodic interval is 15 minutes.
    val autoRefreshOnLaunch: Boolean = false,
    val subscriptionRefreshIntervalMinutes: Int = 1440,
    // sing-box traffic/core options consumed by SingBoxConfigBuilder.
    val sniffingEnabled: Boolean = true,
    val mtu: Int = 1400,
    val dnsStrategy: String = "prefer_ipv4",
    val preferIpv6: Boolean = false,
    val multiplexEnabled: Boolean = false,
    val multiplexProtocol: String = "h2mux",
    val multiplexMaxConnections: Int = 4,
    val tlsRecordFragment: Boolean = false,
    val tlsFragmentFallbackDelayMillis: Int = 500,
    val domainStrategy: String = "as_is",
    val logLevel: String = "warn",
    // App behavior and presentation.
    val autoConnectOnLaunch: Boolean = false,
    val restartOnSettingsChange: Boolean = true,
    val showSpeedInNotification: Boolean = true,
    val scrollLongNames: Boolean = false,
    val filterProfilesByNetwork: Boolean = false,
    // User-authored route rules and sing-box .srs remote rule sets.
    val routeRules: List<TrafficRouteRule> = emptyList(),
    val remoteRuleSets: List<RemoteRuleSet> = emptyList(),
    val useTrafficPreset: Boolean = false,
    val trafficPresetId: String = "basic"
)

data class AppSnapshot(
    val nodes: List<NodeProfile> = emptyList(),
    val subscriptions: List<SubscriptionProfile> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val selectedNodeId: String? = null
)


/** Returns true only for settings that are consumed by the generated VPN/core configuration. */
internal fun vpnRuntimeConfigChanged(previous: AppSettings, current: AppSettings): Boolean =
    previous.dnsMode != current.dnsMode ||
        previous.routingMode != current.routingMode ||
        previous.selectedPackages != current.selectedPackages ||
        previous.directDomains != current.directDomains ||
        previous.blockedDomains != current.blockedDomains ||
        previous.bypassLan != current.bypassLan ||
        previous.sniffingEnabled != current.sniffingEnabled ||
        previous.mtu != current.mtu ||
        previous.dnsStrategy != current.dnsStrategy ||
        previous.preferIpv6 != current.preferIpv6 ||
        previous.multiplexEnabled != current.multiplexEnabled ||
        previous.multiplexProtocol != current.multiplexProtocol ||
        previous.multiplexMaxConnections != current.multiplexMaxConnections ||
        previous.tlsRecordFragment != current.tlsRecordFragment ||
        previous.tlsFragmentFallbackDelayMillis != current.tlsFragmentFallbackDelayMillis ||
        previous.domainStrategy != current.domainStrategy ||
        previous.logLevel != current.logLevel ||
        previous.routeRules != current.routeRules ||
        previous.remoteRuleSets != current.remoteRuleSets ||
        previous.useTrafficPreset != current.useTrafficPreset ||
        previous.trafficPresetId != current.trafficPresetId ||
        previous.latencyTestUrl != current.latencyTestUrl
