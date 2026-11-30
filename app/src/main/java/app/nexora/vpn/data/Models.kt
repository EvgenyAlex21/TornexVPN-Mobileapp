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
    val webPageUrl: String? = null,
    val pinned: Boolean = false,
    /** Hide this subscription's node rows while retaining quota and expiry details. */
    val hideServers: Boolean = false,
    /** Per-subscription opt-in; still affects only the HTTPS subscription request. */
    val allowInsecureTls: Boolean = false,
    /** Send a stable random installation token in Cookie only when explicitly enabled. */
    val sendHwidCookie: Boolean = false,
    /** Show this provider card on the home screen. */
    val showOnHome: Boolean = true,
    /** Keep this provider expanded in server lists when the global collapse preference is enabled. */
    val keepExpanded: Boolean = false,
    /** Optional provider-specific refresh interval in minutes; null uses the global value. */
    val customRefreshIntervalMinutes: Int? = null,
    /** Optional HTTPS support page supplied by the user/provider. */
    val supportUrl: String? = null
)

data class TrafficRouteRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val domains: List<String> = emptyList(),
    val ipCidrs: List<String> = emptyList(),
    val ports: String = "",
    /** all, tcp, udp, icmp */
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
    val notifyOnSubscriptionUpdate: Boolean = false,
    /** Custom HTTP User-Agent for subscription fetches. */
    val subscriptionUserAgent: String = "TornexVPN/0.29.0 Android",
    val subscriptionRequestTimeoutSeconds: Int = 15,
    val sendHwidInCookie: Boolean = false,
    val pingOnLaunch: Boolean = false,
    val connectToLastUsed: Boolean = true,
    val allowCollapseSubscriptions: Boolean = true,
    /** tcp, icmp, proxy_get, proxy_head. HTTP modes test only the currently active VPN tunnel. */
    val pingMethod: String = "tcp",
    /** default, double, keepalive */
    val pingMode: String = "default",
    val pingTimeoutSeconds: Int = 5,
    val pingTestUrl: String = "https://www.gstatic.com/generate_204",
    val pingResultSortOrder: String = "time",
    /** numeric, scale, both, or dots. */
    val pingDisplayMode: String = "numeric",
    val uiFontScale: Float = 1.0f,
    // sing-box traffic/core options consumed by SingBoxConfigBuilder.
    val sniffingEnabled: Boolean = true,
    val mtu: Int = 1400,
    /** Android TUN interface addresses, stored as strict CIDR literals. */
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
    val trafficPresetId: String = "basic",
    // DNS options supported by sing-box 1.14.x.
    val localDnsEnabled: Boolean = false,
    val fakeDnsEnabled: Boolean = false,
    /** For JSON profiles, preserve their DNS servers/rules/final instead of applying Tornex DNS overrides. */
    val useImportedJsonDns: Boolean = false,
    val remoteDnsProtocol: String = "https",
    val remoteDnsAddress: String = "1.1.1.1",
    val remoteDnsServerName: String = "cloudflare-dns.com",
    val bootstrapDnsAddress: String = "223.5.5.5",
    val bootstrapDnsServerName: String = "dns.alidns.com",
    // Optional loopback SOCKS5/HTTP mixed inbounds. LAN exposure is opt-in and authenticated.
    val localProxyEnabled: Boolean = false,
    val localProxyAllowLan: Boolean = false,
    val localProxyAuthEnabled: Boolean = true,
    val localSocksPort: Int = 10808,
    val localHttpPort: Int = 10809,
    val localProxyUsername: String = "tornex",
    val localProxyPassword: String = java.util.UUID.randomUUID().toString().replace("-", ""),
    // QUIC traffic is handled explicitly; default retains proxy routing.
    val quicMode: String = "proxy",
    /** Reject all UDP traffic at the sing-box route layer. DNS interception remains handled by the DNS module. */
    val blockUdpTraffic: Boolean = false,
    /** CIDR routes excluded from the TUN capture (sent to the physical network by sing-box). */
    val excludedRouteCidrs: List<String> = emptyList(),
    val tlsFragmentMode: String = "record",
    /** xudp, packetaddr or disabled; used by VLESS outbounds. */
    val vlessPacketEncoding: String = "xudp",
    /** sing-box dial-field UDP fragmentation for compatible proxy outbounds. */
    val udpFragmentEnabled: Boolean = false,
    // Android/app behavior.
    val confirmDelete: Boolean = true,
    val allowInsecureSubscriptionCertificates: Boolean = false,
    /** system, dark, light, green, dendi, or amoled */
    val themeMode: String = "dark",
    val materialYouEnabled: Boolean = false,
    /** classic or compact home-screen connection layout */
    val connectionStyle: String = "classic",
    val pinConnectionButton: Boolean = true,
    val hapticsEnabled: Boolean = true,
    /** Show Android process PSS memory usage on the home screen (not a hard libbox memory cap). */
    val showMemoryMonitor: Boolean = false,
    /** Keep the screen on while VPN is connected and Tornex is in the foreground. */
    val keepScreenOnWhileConnected: Boolean = false,
    /** 0 = keep all entries; otherwise prune app journal entries older than this many hours. */
    val logRetentionHours: Int = 168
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
