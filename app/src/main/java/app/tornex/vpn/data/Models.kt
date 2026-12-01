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
    val webPageUrl: String? = null,
    val pinned: Boolean = false,
    val hideServers: Boolean = false,
    val allowInsecureTls: Boolean = false,
    val sendHwidCookie: Boolean = false,
    val showOnHome: Boolean = true,
    val keepExpanded: Boolean = false,
    val customRefreshIntervalMinutes: Int? = null,
    val supportUrl: String? = null,
    /** User-editable note shown below the subscription card. */
    val description: String = "",
    /** Whether nodes from this subscription participate in selection and connection. */
    val enabled: Boolean = true
)

data class TrafficRouteRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val domains: List<String> = emptyList(),
    val ipCidrs: List<String> = emptyList(),
    val ports: String = "",
    val network: String = "all",
    val outbound: String = "proxy"
)

data class RemoteRuleSet(
    val id: String = UUID.randomUUID().toString(),
    val tag: String,
    val url: String,
    val format: String = "binary",
    val outbound: String = "direct",
    val enabled: Boolean = true
)

data class AppSettings(
    val dnsMode: String = "cloudflare",
    val routingMode: String = "all",
    val selectedPackages: List<String> = emptyList(),
    val directDomains: List<String> = emptyList(),
    val blockedDomains: List<String> = emptyList(),
    val autoReconnect: Boolean = true,
    val bypassLan: Boolean = true,
    val autoRefreshSubscriptions: Boolean = false,
    val autoPingServers: Boolean = false,
    val serverSortOrder: String = "default",
    val serverPingFilter: String = "all",
    val latencyTestUrl: String = "https://www.gstatic.com/generate_204",
    val autoRefreshOnLaunch: Boolean = false,
    val subscriptionRefreshIntervalMinutes: Int = 1440,
    val notifyOnSubscriptionUpdate: Boolean = false,
    val subscriptionUserAgent: String = "TornexVPN/1.0.0 Android",
    val subscriptionRequestTimeoutSeconds: Int = 15,
    val sendHwidInCookie: Boolean = false,
    val pingOnLaunch: Boolean = false,
    val connectToLastUsed: Boolean = true,
    val allowCollapseSubscriptions: Boolean = true,
    val pingMethod: String = "tcp",
    val pingMode: String = "default",
    val pingTimeoutSeconds: Int = 5,
    val pingTestUrl: String = "https://www.gstatic.com/generate_204",
    val pingResultSortOrder: String = "time",
    val pingDisplayMode: String = "numeric",
    val uiFontScale: Float = 1.0f,
    val sniffingEnabled: Boolean = true,
    val mtu: Int = 1400,
    val tunIpv4Cidr: String = "172.19.0.1/30",
    val tunIpv6Cidr: String = "fdfe:dcba:9876::1/126",
    val dnsStrategy: String = "prefer_ipv4",
    val preferIpv6: Boolean = false,
    val multiplexEnabled: Boolean = false,
    val multiplexProtocol: String = "h2mux",
    val multiplexMaxConnections: Int = 4,
    val tlsRecordFragment: Boolean = false,
    val tlsFragmentFallbackDelayMillis: Int = 500,
    val domainStrategy: String = "as_is",
    val logLevel: String = "warn",
    val autoConnectOnLaunch: Boolean = false,
    val restartOnSettingsChange: Boolean = true,
    val showSpeedInNotification: Boolean = true,
    val scrollLongNames: Boolean = false,
    val filterProfilesByNetwork: Boolean = false,
    val routeRules: List<TrafficRouteRule> = emptyList(),
    val remoteRuleSets: List<RemoteRuleSet> = emptyList(),
    val useTrafficPreset: Boolean = false,
    val trafficPresetId: String = "basic",
    val localDnsEnabled: Boolean = false,
    val fakeDnsEnabled: Boolean = false,
    val useImportedJsonDns: Boolean = false,
    val remoteDnsProtocol: String = "https",
    val remoteDnsAddress: String = "1.1.1.1",
    val remoteDnsServerName: String = "cloudflare-dns.com",
    val bootstrapDnsAddress: String = "223.5.5.5",
    val bootstrapDnsServerName: String = "dns.alidns.com",
    val localProxyEnabled: Boolean = false,
    val localProxyAllowLan: Boolean = false,
    val localProxyAuthEnabled: Boolean = true,
    val localSocksPort: Int = 10808,
    val localHttpPort: Int = 10809,
    val localProxyUsername: String = "tornex",
    val localProxyPassword: String = java.util.UUID.randomUUID().toString().replace("-", ""),
    val quicMode: String = "proxy",
    val blockUdpTraffic: Boolean = false,
    val excludedRouteCidrs: List<String> = emptyList(),
    val tlsFragmentMode: String = "record",
    val vlessPacketEncoding: String = "xudp",
    val udpFragmentEnabled: Boolean = false,
    val confirmDelete: Boolean = true,
    val allowInsecureSubscriptionCertificates: Boolean = false,
    val themeMode: String = "dark",
    val materialYouEnabled: Boolean = false,
    val connectionStyle: String = "classic",
    val pinConnectionButton: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val showMemoryMonitor: Boolean = false,
    val keepScreenOnWhileConnected: Boolean = false,
    val logRetentionHours: Int = 168
)

data class AppSnapshot(
    val nodes: List<NodeProfile> = emptyList(),
    val subscriptions: List<SubscriptionProfile> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val selectedNodeId: String? = null
)


internal fun vpnRuntimeConfigChanged(previous: AppSettings, current: AppSettings): Boolean =
    previous.dnsMode != current.dnsMode ||
        previous.routingMode != current.routingMode ||
        previous.selectedPackages != current.selectedPackages ||
        previous.directDomains != current.directDomains ||
        previous.blockedDomains != current.blockedDomains ||
        previous.bypassLan != current.bypassLan ||
        previous.sniffingEnabled != current.sniffingEnabled ||
        previous.mtu != current.mtu ||
        previous.tunIpv4Cidr != current.tunIpv4Cidr ||
        previous.tunIpv6Cidr != current.tunIpv6Cidr ||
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
        previous.latencyTestUrl != current.latencyTestUrl ||
        previous.localDnsEnabled != current.localDnsEnabled ||
        previous.fakeDnsEnabled != current.fakeDnsEnabled ||
        previous.useImportedJsonDns != current.useImportedJsonDns ||
        previous.remoteDnsProtocol != current.remoteDnsProtocol ||
        previous.remoteDnsAddress != current.remoteDnsAddress ||
        previous.remoteDnsServerName != current.remoteDnsServerName ||
        previous.bootstrapDnsAddress != current.bootstrapDnsAddress ||
        previous.bootstrapDnsServerName != current.bootstrapDnsServerName ||
        previous.localProxyEnabled != current.localProxyEnabled ||
        previous.localProxyAllowLan != current.localProxyAllowLan ||
        previous.localProxyAuthEnabled != current.localProxyAuthEnabled ||
        previous.localSocksPort != current.localSocksPort ||
        previous.localHttpPort != current.localHttpPort ||
        previous.localProxyUsername != current.localProxyUsername ||
        previous.localProxyPassword != current.localProxyPassword ||
        previous.quicMode != current.quicMode ||
        previous.blockUdpTraffic != current.blockUdpTraffic ||
        previous.excludedRouteCidrs != current.excludedRouteCidrs ||
        previous.tlsFragmentMode != current.tlsFragmentMode ||
        previous.vlessPacketEncoding != current.vlessPacketEncoding ||
        previous.udpFragmentEnabled != current.udpFragmentEnabled
