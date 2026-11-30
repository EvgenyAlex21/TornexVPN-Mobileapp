package app.tornex.vpn.data

/**
 * Rebases a UI edit made against [base] onto the latest persisted snapshot.
 *
 * Background subscription refreshes can update the vault while the UI is open. Persisting a
 * stale whole-snapshot value would otherwise discard that refresh. Only fields actually changed
 * by the UI edit are applied; unrelated fields retain the latest persisted values.
 */
object SnapshotDelta {
    fun rebase(base: AppSnapshot, edited: AppSnapshot, latest: AppSnapshot): AppSnapshot {
        val subscriptions = mergeSubscriptions(base.subscriptions, edited.subscriptions, latest.subscriptions)
        val validSubscriptionIds = subscriptions.mapTo(HashSet()) { it.id }
        val nodes = mergeNodes(base.nodes, edited.nodes, latest.nodes)
            .filter { it.subscriptionId == null || it.subscriptionId in validSubscriptionIds }
        val validNodeIds = nodes.mapTo(HashSet()) { it.id }
        val normalizedSubscriptions = subscriptions.map { subscription ->
            subscription.copy(nodeIds = subscription.nodeIds.filter { it in validNodeIds }.distinct())
        }
        val selectedCandidate = if (edited.selectedNodeId != base.selectedNodeId) {
            edited.selectedNodeId
        } else {
            latest.selectedNodeId
        }
        val selected = selectedCandidate.takeIf { it != null && it in validNodeIds } ?: nodes.firstOrNull()?.id

        return AppSnapshot(
            nodes = nodes,
            subscriptions = normalizedSubscriptions,
            settings = mergeSettings(base.settings, edited.settings, latest.settings),
            selectedNodeId = selected
        )
    }

    private fun mergeNodes(
        base: List<NodeProfile>,
        edited: List<NodeProfile>,
        latest: List<NodeProfile>
    ): List<NodeProfile> {
        val baseById = base.associateBy { it.id }
        val editedById = edited.associateBy { it.id }
        val result = latest.toMutableList()

        // Deletions requested by the user apply to the current snapshot too.
        (baseById.keys - editedById.keys).forEach { removedId ->
            result.removeAll { it.id == removedId }
        }
        edited.forEach { value ->
            val original = baseById[value.id]
            if (original == null) {
                if (result.none { it.id == value.id }) result += value
            } else if (value != original) {
                val index = result.indexOfFirst { it.id == value.id }
                val current = result.getOrNull(index) ?: original
                val merged = mergeNode(original, value, current)
                if (index >= 0) result[index] = merged else result += merged
            }
        }
        return result
    }

    private fun mergeNode(base: NodeProfile, edited: NodeProfile, latest: NodeProfile) = latest.copy(
        name = if (edited.name != base.name) edited.name else latest.name,
        protocol = if (edited.protocol != base.protocol) edited.protocol else latest.protocol,
        host = if (edited.host != base.host) edited.host else latest.host,
        port = if (edited.port != base.port) edited.port else latest.port,
        rawConfig = if (edited.rawConfig != base.rawConfig) edited.rawConfig else latest.rawConfig,
        favorite = if (edited.favorite != base.favorite) edited.favorite else latest.favorite,
        subscriptionId = if (edited.subscriptionId != base.subscriptionId) edited.subscriptionId else latest.subscriptionId,
        addedAt = if (edited.addedAt != base.addedAt) edited.addedAt else latest.addedAt
    )

    private fun mergeSubscriptions(
        base: List<SubscriptionProfile>,
        edited: List<SubscriptionProfile>,
        latest: List<SubscriptionProfile>
    ): List<SubscriptionProfile> {
        val baseById = base.associateBy { it.id }
        val editedById = edited.associateBy { it.id }
        val result = latest.toMutableList()
        (baseById.keys - editedById.keys).forEach { removedId ->
            result.removeAll { it.id == removedId }
        }
        edited.forEach { value ->
            val original = baseById[value.id]
            if (original == null) {
                if (result.none { it.id == value.id }) result += value
            } else if (value != original) {
                val index = result.indexOfFirst { it.id == value.id }
                val current = result.getOrNull(index) ?: original
                val userAddedIds = value.nodeIds.toSet() - original.nodeIds.toSet()
                val userRemovedIds = original.nodeIds.toSet() - value.nodeIds.toSet()
                val rebasedNodeIds = (current.nodeIds.filterNot { it in userRemovedIds } + userAddedIds).distinct()
                val merged = current.copy(
                    name = if (value.name != original.name) value.name else current.name,
                    url = if (value.url != original.url) value.url else current.url,
                    updatedAt = if (value.updatedAt != original.updatedAt) value.updatedAt else current.updatedAt,
                    nodeIds = rebasedNodeIds,
                    usage = if (value.usage != original.usage) value.usage else current.usage,
                    webPageUrl = if (value.webPageUrl != original.webPageUrl) value.webPageUrl else current.webPageUrl,
                    pinned = if (value.pinned != original.pinned) value.pinned else current.pinned,
                    hideServers = if (value.hideServers != original.hideServers) value.hideServers else current.hideServers,
                    allowInsecureTls = if (value.allowInsecureTls != original.allowInsecureTls) value.allowInsecureTls else current.allowInsecureTls,
                    sendHwidCookie = if (value.sendHwidCookie != original.sendHwidCookie) value.sendHwidCookie else current.sendHwidCookie,
                    showOnHome = if (value.showOnHome != original.showOnHome) value.showOnHome else current.showOnHome,
                    keepExpanded = if (value.keepExpanded != original.keepExpanded) value.keepExpanded else current.keepExpanded,
                    customRefreshIntervalMinutes = if (value.customRefreshIntervalMinutes != original.customRefreshIntervalMinutes) value.customRefreshIntervalMinutes else current.customRefreshIntervalMinutes,
                    supportUrl = if (value.supportUrl != original.supportUrl) value.supportUrl else current.supportUrl
                )
                if (index >= 0) result[index] = merged else result += merged
            }
        }
        return result
    }

    private fun mergeSettings(base: AppSettings, edited: AppSettings, latest: AppSettings) = latest.copy(
        dnsMode = if (edited.dnsMode != base.dnsMode) edited.dnsMode else latest.dnsMode,
        routingMode = if (edited.routingMode != base.routingMode) edited.routingMode else latest.routingMode,
        selectedPackages = if (edited.selectedPackages != base.selectedPackages) edited.selectedPackages else latest.selectedPackages,
        directDomains = if (edited.directDomains != base.directDomains) edited.directDomains else latest.directDomains,
        blockedDomains = if (edited.blockedDomains != base.blockedDomains) edited.blockedDomains else latest.blockedDomains,
        autoReconnect = if (edited.autoReconnect != base.autoReconnect) edited.autoReconnect else latest.autoReconnect,
        bypassLan = if (edited.bypassLan != base.bypassLan) edited.bypassLan else latest.bypassLan,
        killSwitchRequested = if (edited.killSwitchRequested != base.killSwitchRequested) edited.killSwitchRequested else latest.killSwitchRequested,
        autoRefreshSubscriptions = if (edited.autoRefreshSubscriptions != base.autoRefreshSubscriptions) edited.autoRefreshSubscriptions else latest.autoRefreshSubscriptions,
        autoPingServers = if (edited.autoPingServers != base.autoPingServers) edited.autoPingServers else latest.autoPingServers,
        serverSortOrder = if (edited.serverSortOrder != base.serverSortOrder) edited.serverSortOrder else latest.serverSortOrder,
        serverPingFilter = if (edited.serverPingFilter != base.serverPingFilter) edited.serverPingFilter else latest.serverPingFilter,
        latencyTestUrl = if (edited.latencyTestUrl != base.latencyTestUrl) edited.latencyTestUrl else latest.latencyTestUrl,
        autoRefreshOnLaunch = if (edited.autoRefreshOnLaunch != base.autoRefreshOnLaunch) edited.autoRefreshOnLaunch else latest.autoRefreshOnLaunch,
        subscriptionRefreshIntervalMinutes = if (edited.subscriptionRefreshIntervalMinutes != base.subscriptionRefreshIntervalMinutes) edited.subscriptionRefreshIntervalMinutes else latest.subscriptionRefreshIntervalMinutes,
        notifyOnSubscriptionUpdate = if (edited.notifyOnSubscriptionUpdate != base.notifyOnSubscriptionUpdate) edited.notifyOnSubscriptionUpdate else latest.notifyOnSubscriptionUpdate,
        subscriptionUserAgent = if (edited.subscriptionUserAgent != base.subscriptionUserAgent) edited.subscriptionUserAgent else latest.subscriptionUserAgent,
        subscriptionRequestTimeoutSeconds = if (edited.subscriptionRequestTimeoutSeconds != base.subscriptionRequestTimeoutSeconds) edited.subscriptionRequestTimeoutSeconds else latest.subscriptionRequestTimeoutSeconds,
        sendHwidInCookie = if (edited.sendHwidInCookie != base.sendHwidInCookie) edited.sendHwidInCookie else latest.sendHwidInCookie,
        pingOnLaunch = if (edited.pingOnLaunch != base.pingOnLaunch) edited.pingOnLaunch else latest.pingOnLaunch,
        connectToLastUsed = if (edited.connectToLastUsed != base.connectToLastUsed) edited.connectToLastUsed else latest.connectToLastUsed,
        allowCollapseSubscriptions = if (edited.allowCollapseSubscriptions != base.allowCollapseSubscriptions) edited.allowCollapseSubscriptions else latest.allowCollapseSubscriptions,
        pingMethod = if (edited.pingMethod != base.pingMethod) edited.pingMethod else latest.pingMethod,
        pingMode = if (edited.pingMode != base.pingMode) edited.pingMode else latest.pingMode,
        pingTimeoutSeconds = if (edited.pingTimeoutSeconds != base.pingTimeoutSeconds) edited.pingTimeoutSeconds else latest.pingTimeoutSeconds,
        pingTestUrl = if (edited.pingTestUrl != base.pingTestUrl) edited.pingTestUrl else latest.pingTestUrl,
        pingResultSortOrder = if (edited.pingResultSortOrder != base.pingResultSortOrder) edited.pingResultSortOrder else latest.pingResultSortOrder,
        pingDisplayMode = if (edited.pingDisplayMode != base.pingDisplayMode) edited.pingDisplayMode else latest.pingDisplayMode,
        uiFontScale = if (edited.uiFontScale != base.uiFontScale) edited.uiFontScale else latest.uiFontScale,
        sniffingEnabled = if (edited.sniffingEnabled != base.sniffingEnabled) edited.sniffingEnabled else latest.sniffingEnabled,
        mtu = if (edited.mtu != base.mtu) edited.mtu else latest.mtu,
        tunIpv4Cidr = if (edited.tunIpv4Cidr != base.tunIpv4Cidr) edited.tunIpv4Cidr else latest.tunIpv4Cidr,
        tunIpv6Cidr = if (edited.tunIpv6Cidr != base.tunIpv6Cidr) edited.tunIpv6Cidr else latest.tunIpv6Cidr,
        dnsStrategy = if (edited.dnsStrategy != base.dnsStrategy) edited.dnsStrategy else latest.dnsStrategy,
        preferIpv6 = if (edited.preferIpv6 != base.preferIpv6) edited.preferIpv6 else latest.preferIpv6,
        multiplexEnabled = if (edited.multiplexEnabled != base.multiplexEnabled) edited.multiplexEnabled else latest.multiplexEnabled,
        multiplexProtocol = if (edited.multiplexProtocol != base.multiplexProtocol) edited.multiplexProtocol else latest.multiplexProtocol,
        multiplexMaxConnections = if (edited.multiplexMaxConnections != base.multiplexMaxConnections) edited.multiplexMaxConnections else latest.multiplexMaxConnections,
        tlsRecordFragment = if (edited.tlsRecordFragment != base.tlsRecordFragment) edited.tlsRecordFragment else latest.tlsRecordFragment,
        tlsFragmentFallbackDelayMillis = if (edited.tlsFragmentFallbackDelayMillis != base.tlsFragmentFallbackDelayMillis) edited.tlsFragmentFallbackDelayMillis else latest.tlsFragmentFallbackDelayMillis,
        domainStrategy = if (edited.domainStrategy != base.domainStrategy) edited.domainStrategy else latest.domainStrategy,
        logLevel = if (edited.logLevel != base.logLevel) edited.logLevel else latest.logLevel,
        autoConnectOnLaunch = if (edited.autoConnectOnLaunch != base.autoConnectOnLaunch) edited.autoConnectOnLaunch else latest.autoConnectOnLaunch,
        restartOnSettingsChange = if (edited.restartOnSettingsChange != base.restartOnSettingsChange) edited.restartOnSettingsChange else latest.restartOnSettingsChange,
        showSpeedInNotification = if (edited.showSpeedInNotification != base.showSpeedInNotification) edited.showSpeedInNotification else latest.showSpeedInNotification,
        scrollLongNames = if (edited.scrollLongNames != base.scrollLongNames) edited.scrollLongNames else latest.scrollLongNames,
        filterProfilesByNetwork = if (edited.filterProfilesByNetwork != base.filterProfilesByNetwork) edited.filterProfilesByNetwork else latest.filterProfilesByNetwork,
        routeRules = if (edited.routeRules != base.routeRules) edited.routeRules else latest.routeRules,
        remoteRuleSets = if (edited.remoteRuleSets != base.remoteRuleSets) edited.remoteRuleSets else latest.remoteRuleSets,
        useTrafficPreset = if (edited.useTrafficPreset != base.useTrafficPreset) edited.useTrafficPreset else latest.useTrafficPreset,
        trafficPresetId = if (edited.trafficPresetId != base.trafficPresetId) edited.trafficPresetId else latest.trafficPresetId,
        localDnsEnabled = if (edited.localDnsEnabled != base.localDnsEnabled) edited.localDnsEnabled else latest.localDnsEnabled,
        fakeDnsEnabled = if (edited.fakeDnsEnabled != base.fakeDnsEnabled) edited.fakeDnsEnabled else latest.fakeDnsEnabled,
        useImportedJsonDns = if (edited.useImportedJsonDns != base.useImportedJsonDns) edited.useImportedJsonDns else latest.useImportedJsonDns,
        remoteDnsProtocol = if (edited.remoteDnsProtocol != base.remoteDnsProtocol) edited.remoteDnsProtocol else latest.remoteDnsProtocol,
        remoteDnsAddress = if (edited.remoteDnsAddress != base.remoteDnsAddress) edited.remoteDnsAddress else latest.remoteDnsAddress,
        remoteDnsServerName = if (edited.remoteDnsServerName != base.remoteDnsServerName) edited.remoteDnsServerName else latest.remoteDnsServerName,
        bootstrapDnsAddress = if (edited.bootstrapDnsAddress != base.bootstrapDnsAddress) edited.bootstrapDnsAddress else latest.bootstrapDnsAddress,
        bootstrapDnsServerName = if (edited.bootstrapDnsServerName != base.bootstrapDnsServerName) edited.bootstrapDnsServerName else latest.bootstrapDnsServerName,
        localProxyEnabled = if (edited.localProxyEnabled != base.localProxyEnabled) edited.localProxyEnabled else latest.localProxyEnabled,
        localProxyAllowLan = if (edited.localProxyAllowLan != base.localProxyAllowLan) edited.localProxyAllowLan else latest.localProxyAllowLan,
        localProxyAuthEnabled = if (edited.localProxyAuthEnabled != base.localProxyAuthEnabled) edited.localProxyAuthEnabled else latest.localProxyAuthEnabled,
        localSocksPort = if (edited.localSocksPort != base.localSocksPort) edited.localSocksPort else latest.localSocksPort,
        localHttpPort = if (edited.localHttpPort != base.localHttpPort) edited.localHttpPort else latest.localHttpPort,
        localProxyUsername = if (edited.localProxyUsername != base.localProxyUsername) edited.localProxyUsername else latest.localProxyUsername,
        localProxyPassword = if (edited.localProxyPassword != base.localProxyPassword) edited.localProxyPassword else latest.localProxyPassword,
        quicMode = if (edited.quicMode != base.quicMode) edited.quicMode else latest.quicMode,
        blockUdpTraffic = if (edited.blockUdpTraffic != base.blockUdpTraffic) edited.blockUdpTraffic else latest.blockUdpTraffic,
        excludedRouteCidrs = if (edited.excludedRouteCidrs != base.excludedRouteCidrs) edited.excludedRouteCidrs else latest.excludedRouteCidrs,
        tlsFragmentMode = if (edited.tlsFragmentMode != base.tlsFragmentMode) edited.tlsFragmentMode else latest.tlsFragmentMode,
        vlessPacketEncoding = if (edited.vlessPacketEncoding != base.vlessPacketEncoding) edited.vlessPacketEncoding else latest.vlessPacketEncoding,
        udpFragmentEnabled = if (edited.udpFragmentEnabled != base.udpFragmentEnabled) edited.udpFragmentEnabled else latest.udpFragmentEnabled,
        confirmDelete = if (edited.confirmDelete != base.confirmDelete) edited.confirmDelete else latest.confirmDelete,
        allowInsecureSubscriptionCertificates = if (edited.allowInsecureSubscriptionCertificates != base.allowInsecureSubscriptionCertificates) edited.allowInsecureSubscriptionCertificates else latest.allowInsecureSubscriptionCertificates,
        themeMode = if (edited.themeMode != base.themeMode) edited.themeMode else latest.themeMode,
        materialYouEnabled = if (edited.materialYouEnabled != base.materialYouEnabled) edited.materialYouEnabled else latest.materialYouEnabled,
        connectionStyle = if (edited.connectionStyle != base.connectionStyle) edited.connectionStyle else latest.connectionStyle,
        pinConnectionButton = if (edited.pinConnectionButton != base.pinConnectionButton) edited.pinConnectionButton else latest.pinConnectionButton,
        hapticsEnabled = if (edited.hapticsEnabled != base.hapticsEnabled) edited.hapticsEnabled else latest.hapticsEnabled,
        showMemoryMonitor = if (edited.showMemoryMonitor != base.showMemoryMonitor) edited.showMemoryMonitor else latest.showMemoryMonitor,
        keepScreenOnWhileConnected = if (edited.keepScreenOnWhileConnected != base.keepScreenOnWhileConnected) edited.keepScreenOnWhileConnected else latest.keepScreenOnWhileConnected,
        logRetentionHours = if (edited.logRetentionHours != base.logRetentionHours) edited.logRetentionHours else latest.logRetentionHours
    )
}
