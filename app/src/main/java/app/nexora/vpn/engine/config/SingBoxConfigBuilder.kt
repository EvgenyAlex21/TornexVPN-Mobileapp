package app.tornex.vpn.engine.config

import app.tornex.vpn.data.AppSettings
import app.tornex.vpn.data.NodeProfile
import app.tornex.vpn.importer.WireGuardConfigParser
import app.tornex.vpn.engine.IpLiteralParser
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Converts supported share links and WireGuard INI files into a sing-box 1.14+ client config.
 * This class only prepares JSON; it does not start a VPN or establish a TUN.
 */
object SingBoxConfigBuilder {
    private const val PROXY_TAG = "proxy"
    private const val DNS_TAG = "remote-dns"

    fun build(profile: NodeProfile, settings: AppSettings = AppSettings()): String {
        if (profile.protocol.equals("WireGuard", ignoreCase = true)) {
            return buildWireGuard(profile, settings)
        }
        if (profile.protocol.equals("JSON", ignoreCase = true)) {
            val supplied = JSONObject(profile.rawConfig)
            val normalized = if (XrayJsonConfigConverter.isXray(supplied)) {
                XrayJsonConfigConverter.convert(supplied)
            } else supplied
            return applyRoutingToCustomConfig(normalized, settings).toString(2)
        }

        val outbound = buildOutbound(profile)
        applyAdvancedOutboundOptions(outbound, settings)
        val inbounds = JSONArray().put(buildTunInbound(settings))
        val outbounds = JSONArray()
            .put(outbound)
            .put(JSONObject().put("type", "direct").put("tag", "direct"))
            .put(JSONObject().put("type", "block").put("tag", "block"))
            .put(VpnLatencyConfig.outbound(PROXY_TAG, settings.latencyTestUrl))

        val dns = JSONObject()
            .put(
                "servers",
                JSONArray()
                    .put(bootstrapDnsServer(settings.dnsMode))
                    .put(remoteDnsServer(PROXY_TAG, settings.dnsMode))
            )
            .put("final", DNS_TAG)
            .put("strategy", settings.dnsStrategy)

        val route = RoutingPolicyCompiler.buildRoute(settings, VpnLatencyConfig.GROUP_TAG)
            .put("default_domain_resolver", "bootstrap-dns")
            .put("auto_detect_interface", true)

        return JSONObject()
            .put("log", JSONObject().put("level", settings.logLevel))
            .put("dns", dns)
            .put("inbounds", inbounds)
            .put("outbounds", outbounds)
            .put("route", route)
            .toString(2)
    }


    private fun buildWireGuard(profile: NodeProfile, settings: AppSettings): String {
        val config = WireGuardConfigParser.parse(profile.rawConfig)
        val endpointTag = "wireguard-ep"
        val peers = JSONArray().apply {
            config.peers.forEach { peer ->
                val item = JSONObject()
                    .put("address", peer.endpointHost)
                    .put("port", peer.endpointPort)
                    .put("public_key", peer.publicKey)
                    .put("allowed_ips", JSONArray(peer.allowedIps))
                peer.preSharedKey?.let { item.put("pre_shared_key", it) }
                peer.keepaliveSeconds?.let { item.put("persistent_keepalive_interval", it) }
                if (peer.reserved.isNotEmpty()) item.put("reserved", JSONArray(peer.reserved))
                put(item)
            }
        }
        val endpoint = JSONObject()
            .put("type", "wireguard")
            .put("tag", endpointTag)
            .put("system", false)
            .put("mtu", config.mtu)
            .put("address", JSONArray(config.addresses))
            .put("private_key", config.privateKey)
            .put("peers", peers)
        val endpoints = JSONArray().put(endpoint)
        val dnsServers = JSONArray().put(bootstrapDnsServer(settings.dnsMode))
        if (config.dnsServers.isEmpty()) {
            dnsServers.put(remoteDnsServer(endpointTag, settings.dnsMode))
        } else {
            config.dnsServers.forEachIndexed { index, server ->
                dnsServers.put(
                    JSONObject()
                        .put("type", "udp")
                        .put("tag", "wg-dns-$index")
                        .put("server", server)
                        .put("server_port", 53)
                        .put("detour", endpointTag)
                )
            }
        }
        val dns = JSONObject()
            .put("servers", dnsServers)
            .put("final", if (config.dnsServers.isEmpty()) DNS_TAG else "wg-dns-0")
            .put("strategy", settings.dnsStrategy)
        val inbounds = JSONArray().put(buildTunInbound(settings))
        val outbounds = JSONArray()
            .put(JSONObject().put("type", "direct").put("tag", "direct"))
            .put(JSONObject().put("type", "block").put("tag", "block"))
        val route = RoutingPolicyCompiler.buildRoute(settings, endpointTag)
            .put("default_domain_resolver", "bootstrap-dns")
            .put("auto_detect_interface", true)
        return JSONObject()
            .put("log", JSONObject().put("level", settings.logLevel))
            .put("dns", dns)
            .put("inbounds", inbounds)
            .put("endpoints", endpoints)
            .put("outbounds", outbounds)
            .put("route", route)
            .toString(2)
    }

    private fun buildTunInbound(settings: AppSettings): JSONObject {
        val packages = RoutingPolicyCompiler.normalizePackageNames(settings.selectedPackages)
        val mode = RoutingPolicyCompiler.normalizeMode(settings.routingMode)
        if (mode == RoutingPolicyCompiler.MODE_INCLUDE) {
            require(packages.isNotEmpty()) {
                "Режим «Только выбранные» требует хотя бы одного выбранного приложения"
            }
        }

        return JSONObject()
            .put("type", "tun")
            .put("tag", "tun-in")
            .put("address", JSONArray().put("172.19.0.1/30").put("fdfe:dcba:9876::1/126"))
            .put("mtu", settings.mtu)
            .put("auto_route", true)
            .put("dns_mode", "hijack")
            .apply {
                when (mode) {
                    RoutingPolicyCompiler.MODE_INCLUDE -> put("include_package", JSONArray(packages))
                    RoutingPolicyCompiler.MODE_EXCLUDE -> if (packages.isNotEmpty()) {
                        put("exclude_package", JSONArray(packages))
                    }
                }
            }
    }

    /**
     * Merge Tornex routing preferences into an imported sing-box configuration.
     * Existing custom rules remain after Tornex's app/domain/LAN rules so the UI
     * preferences have deterministic priority. A TUN inbound is mandatory.
     */
    private fun applyRoutingToCustomConfig(config: JSONObject, settings: AppSettings): JSONObject {
        val outbounds = config.optJSONArray("outbounds")
        require(outbounds != null && outbounds.length() > 0 &&
            (0 until outbounds.length()).any { outbounds.optJSONObject(it)?.has("type") == true }) {
            "Для запуска требуется sing-box JSON с массивом outbounds и полями type; Xray JSON должен пройти конвертацию в поддерживаемый формат"
        }

        val inbounds = config.optJSONArray("inbounds")
            ?: throw IllegalArgumentException("В sing-box JSON отсутствует массив inbounds")
        val tunInbounds = (0 until inbounds.length()).mapNotNull { inbounds.optJSONObject(it) }
            .filter { it.optString("type") == "tun" }
        require(tunInbounds.isNotEmpty()) {
            "Для Android VPN в пользовательском JSON нужен inbound с type=tun"
        }

        val packages = RoutingPolicyCompiler.normalizePackageNames(settings.selectedPackages)
        val mode = RoutingPolicyCompiler.normalizeMode(settings.routingMode)
        if (mode == RoutingPolicyCompiler.MODE_INCLUDE) {
            require(packages.isNotEmpty()) {
                "Режим «Только выбранные» требует хотя бы одного выбранного приложения"
            }
        }
        tunInbounds.forEach { inbound ->
            // Android needs both address families configured so route capture does not
            // silently leave one family outside the TUN when an imported config is partial.
            ensureDualStackTunAddresses(inbound)
            inbound.put("mtu", settings.mtu)
            // Android package filters are supported on TUN only with auto_route.
            inbound.put("auto_route", true)
            inbound.put("dns_mode", "hijack")
            when (mode) {
                RoutingPolicyCompiler.MODE_ALL -> {
                    inbound.remove("include_package")
                    inbound.remove("exclude_package")
                }
                RoutingPolicyCompiler.MODE_INCLUDE -> {
                    // The Tornex include-list is authoritative; avoid a second stale exclude-list.
                    inbound.remove("exclude_package")
                    val existing = inbound.optJSONArray("include_package")
                    val allowed = if (existing == null) packages else {
                        val original = (0 until existing.length()).map { existing.optString(it) }.toSet()
                        packages.filter { it in original }
                    }
                    require(allowed.isNotEmpty()) {
                        "Список приложений custom JSON и Tornex не пересекается"
                    }
                    inbound.put("include_package", JSONArray(allowed))
                }
                RoutingPolicyCompiler.MODE_EXCLUDE -> {
                    inbound.remove("include_package")
                    val merged = (0 until (inbound.optJSONArray("exclude_package")?.length() ?: 0))
                        .map { inbound.optJSONArray("exclude_package")!!.optString(it) } + packages
                    val excluded = RoutingPolicyCompiler.normalizePackageNames(merged)
                    if (excluded.isNotEmpty()) inbound.put("exclude_package", JSONArray(excluded))
                }
            }
        }

        val configuredRoute = config.opt("route")
        require(configuredRoute == null || configuredRoute is JSONObject) {
            "В custom JSON параметр route должен быть JSON-объектом"
        }
        val logValue = config.opt("log")
        require(logValue == null || logValue is JSONObject) {
            "В custom JSON параметр log должен быть JSON-объектом"
        }
        val log = config.optJSONObject("log") ?: JSONObject().also { config.put("log", it) }
        log.put("level", settings.logLevel)
        val route = config.optJSONObject("route") ?: JSONObject().also { config.put("route", it) }
        val endpoints = config.optJSONArray("endpoints") ?: JSONArray()
        fun isVpnOutboundTag(tag: String): Boolean {
            val outboundMatch = (0 until outbounds.length()).mapNotNull { outbounds.optJSONObject(it) }
                .any { it.optString("tag") == tag && it.optString("type") !in setOf("direct", "block", "dns") }
            val endpointMatch = (0 until endpoints.length()).mapNotNull { endpoints.optJSONObject(it) }
                .any { it.optString("tag") == tag && it.optString("type").isNotBlank() }
            return outboundMatch || endpointMatch
        }
        // Reject explicitly disabled certificate verification on imported proxy endpoints.
        // Silently upgrading it could break servers, while accepting it would permit MITM.
        for (collection in listOf(outbounds, endpoints)) {
            for (index in 0 until collection.length()) {
                val entry = collection.optJSONObject(index) ?: continue
                val tls = entry.optJSONObject("tls") ?: continue
                require(!tls.optBoolean("insecure", false)) {
                    "TLS-проверка сертификата отключена в элементе '${entry.optString("tag")}'. Импорт отклонён"
                }
            }
        }
        val configuredFinal = route.optString("final").takeIf { it.isNotBlank() }
            ?.takeIf(::isVpnOutboundTag)
        var finalTag = configuredFinal
            ?: (0 until outbounds.length()).mapNotNull { outbounds.optJSONObject(it) }
                .firstOrNull { it.optString("type") !in setOf("direct", "block", "dns") }
                ?.optString("tag")?.takeIf { it.isNotBlank() }
            ?: (0 until endpoints.length()).mapNotNull { endpoints.optJSONObject(it) }
                .firstOrNull { it.optString("type").isNotBlank() }
                ?.optString("tag")?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("В custom JSON не найден исходящий VPN outbound или endpoint")

        // Add an active URL-test group around a plain proxy outbound. Existing selector/urltest
        // groups and WireGuard endpoints are preserved without being rewritten.
        val finalOutbound = (0 until outbounds.length()).mapNotNull { outbounds.optJSONObject(it) }
            .firstOrNull { it.optString("tag") == finalTag }
        val finalType = finalOutbound?.optString("type")?.lowercase().orEmpty()
        if (finalOutbound != null && finalType !in setOf("direct", "block", "dns", "selector", "urltest")) {
            require((0 until outbounds.length()).none { outbounds.optJSONObject(it)?.optString("tag") == VpnLatencyConfig.GROUP_TAG }) {
                "В custom JSON уже занят служебный tag ${VpnLatencyConfig.GROUP_TAG}; переименуйте его для включения RTT"
            }
            outbounds.put(VpnLatencyConfig.outbound(finalTag, settings.latencyTestUrl))
            finalTag = VpnLatencyConfig.GROUP_TAG
        }

        val configuredRules = route.opt("rules")
        require(configuredRules == null || configuredRules is JSONArray) {
            "В custom JSON параметр route.rules должен быть массивом"
        }
        val existingRules = configuredRules as? JSONArray ?: JSONArray()
        val routeMatchKeys = setOf(
            "inbound", "ip_version", "network", "auth_user", "protocol", "client",
            "domain", "domain_suffix", "domain_keyword", "domain_regex", "geosite",
            "source_geoip", "geoip", "source_ip_cidr", "ip_cidr", "source_ip_is_private",
            "ip_is_private", "source_port", "source_port_range", "port", "port_range",
            "process_name", "process_path", "process_path_regex", "package_name", "user",
            "user_id", "user_group", "wifi_ssid", "wifi_bssid", "rule_set", "network_type",
            "network_is_expensive", "network_is_constrained", "interface_type", "special_protocol",
            "clash_mode", "domain_resolver", "query_type"
        )
        fun hasRoutingMatcher(rule: JSONObject): Boolean {
            val hasDirectMatcher = routeMatchKeys.any { key ->
                if (!rule.has(key) || rule.isNull(key)) return@any false
                when (val value = rule.opt(key)) {
                    is JSONArray -> value.length() > 0
                    is JSONObject -> value.length() > 0
                    is String -> value.isNotBlank()
                    else -> true // Boolean and numeric matchers are meaningful even when false/zero.
                }
            }
            if (hasDirectMatcher) return true
            // sing-box logical rules nest matcher objects in `rules`; an empty logical
            // array must not be mistaken for a condition that makes `direct` safe.
            val nested = rule.optJSONArray("rules") ?: return false
            return (0 until nested.length()).any { index ->
                nested.optJSONObject(index)?.let(::hasRoutingMatcher) == true
            }
        }
        for (index in 0 until existingRules.length()) {
            val rule = existingRules.optJSONObject(index)
                ?: throw IllegalArgumentException("route.rules[$index] должен быть JSON-объектом")
            val isDirectCatchAll = rule.optString("outbound") == "direct" && !hasRoutingMatcher(rule)
            require(!isDirectCatchAll) {
                "В custom JSON обнаружено правило direct без условий: оно отправляло бы весь трафик в обход VPN"
            }
        }
        val generatedRules = RoutingPolicyCompiler.buildRoute(settings, finalTag).getJSONArray("rules")
        val mergedRules = JSONArray()
        for (index in 0 until generatedRules.length()) mergedRules.put(generatedRules.getJSONObject(index))
        for (index in 0 until existingRules.length()) mergedRules.put(existingRules.getJSONObject(index))
        route.put("rules", mergedRules)
        val generatedRuleSets = RoutingPolicyCompiler.buildRoute(settings, finalTag).optJSONArray("rule_set")
        if (generatedRuleSets != null && generatedRuleSets.length() > 0) {
            val mergedRuleSets = JSONArray()
            val originalRuleSets = route.optJSONArray("rule_set")
            val originalTags = linkedSetOf<String>()
            if (originalRuleSets != null) {
                for (index in 0 until originalRuleSets.length()) {
                    val original = originalRuleSets.optJSONObject(index)
                        ?: throw IllegalArgumentException("route.rule_set[$index] должен быть JSON-объектом")
                    val tag = original.optString("tag")
                    require(tag.isNotBlank() && originalTags.add(tag)) {
                        "В custom JSON обнаружен пустой или повторяющийся tag rule-set"
                    }
                    mergedRuleSets.put(original)
                }
            }
            for (index in 0 until generatedRuleSets.length()) {
                val generated = generatedRuleSets.getJSONObject(index)
                val tag = generated.optString("tag")
                require(originalTags.add(tag)) {
                    "Tag rule-set '$tag' уже используется в custom JSON; выберите другой tag в настройках Tornex"
                }
                mergedRuleSets.put(generated)
            }
            route.put("rule_set", mergedRuleSets)
        }
        // User-selected multiplexing and TLS record fragmentation are applied only to
        // compatible proxy outbounds; no TLS is silently enabled on plaintext profiles.
        for (index in 0 until outbounds.length()) {
            outbounds.optJSONObject(index)?.let { applyAdvancedOutboundOptions(it, settings) }
        }
        // An imported `final: direct` would quietly bypass the VPN for every unmatched
        // connection. Preserve explicit custom rules, but make the default fail-closed.
        route.put("final", finalTag)
        route.put("auto_detect_interface", true)
        val bootstrapTag = applyEncryptedDnsToCustomConfig(config, finalTag, settings.dnsMode)
        route.put("default_domain_resolver", bootstrapTag)
        return config
    }

    /**
     * Add missing TUN address families to custom sing-box configs and reject malformed CIDRs.
     * Numeric parsing is deliberately local-only: malformed values must never trigger DNS.
     */
    private fun ensureDualStackTunAddresses(inbound: JSONObject) {
        val configured = inbound.opt("address")
        require(configured == null || configured is JSONArray) {
            "Адреса Android TUN должны быть массивом IPv4/IPv6 CIDR"
        }
        val addresses = ArrayList<String>()
        var hasIpv4 = false
        var hasIpv6 = false
        val source = configured as? JSONArray
        if (source != null) {
            for (index in 0 until source.length()) {
                val value = source.optString(index).trim()
                require(value.isNotBlank()) { "В адресах Android TUN найден пустой CIDR" }
                val slash = value.lastIndexOf('/')
                require(slash > 0 && slash < value.lastIndex) {
                    "Некорректный CIDR в Android TUN: $value"
                }
                val ip = IpLiteralParser.parse(value.substring(0, slash))
                val prefix = value.substring(slash + 1).toIntOrNull()
                    ?: throw IllegalArgumentException("Некорректная маска CIDR в Android TUN: $value")
                when (ip.address.size) {
                    4 -> {
                        require(prefix in 0..32) { "Некорректная IPv4-маска в Android TUN: $value" }
                        hasIpv4 = true
                    }
                    16 -> {
                        require(prefix in 0..128) { "Некорректная IPv6-маска в Android TUN: $value" }
                        hasIpv6 = true
                    }
                    else -> throw IllegalArgumentException("Неподдерживаемый IP-адрес Android TUN")
                }
                addresses += value
            }
        }
        if (!hasIpv4) addresses += "172.19.0.1/30"
        if (!hasIpv6) addresses += "fdfe:dcba:9876::1/126"
        inbound.put("address", JSONArray(addresses))
    }

    /**
     * Imported JSON must not retain plaintext external DNS transports. Remote resolvers
     * are sent through the selected VPN outbound; a DoT bootstrap resolver is used only
     * for resolving the proxy endpoint before the tunnel exists.
     */
    private fun applyEncryptedDnsToCustomConfig(
        config: JSONObject,
        finalTag: String,
        provider: String
    ): String {
        val configuredDns = config.opt("dns")
        require(configuredDns == null || configuredDns is JSONObject) {
            "В custom JSON параметр dns должен быть JSON-объектом"
        }
        val dns = config.optJSONObject("dns") ?: JSONObject().also { config.put("dns", it) }
        val configuredServers = dns.opt("servers")
        require(configuredServers == null || configuredServers is JSONArray) {
            "В custom JSON параметр dns.servers должен быть массивом"
        }
        val servers = configuredServers as? JSONArray ?: JSONArray()
        val usedTags = linkedSetOf<String>()
        fun collectTags(key: String) {
            val array = config.optJSONArray(key) ?: return
            for (index in 0 until array.length()) {
                array.optJSONObject(index)?.optString("tag")?.takeIf { it.isNotBlank() }?.let(usedTags::add)
            }
        }
        collectTags("inbounds")
        collectTags("outbounds")
        collectTags("endpoints")
        for (index in 0 until servers.length()) {
            val server = servers.optJSONObject(index)
                ?: throw IllegalArgumentException("dns.servers[$index] должен быть JSON-объектом")
            val type = server.optString("type").trim().lowercase()
            require(type in setOf("tls", "https", "quic", "h3", "hosts", "fakeip")) {
                "Небезопасный или неподдерживаемый DNS-тип '$type' в custom JSON. Разрешены DoT/DoH/DoQ/DoH3, hosts и fakeip"
            }
            var tag = server.optString("tag").trim()
            if (tag.isBlank()) {
                tag = uniqueTag("tornex-imported-dns-$index", usedTags)
                server.put("tag", tag)
            } else {
                require(usedTags.add(tag)) { "Повторяющийся DNS tag '$tag' в custom JSON" }
            }
            if (type in setOf("tls", "https", "quic", "h3")) {
                val serverHost = server.optString("server").trim()
                require(serverHost.isNotBlank()) { "У внешнего DNS-сервера '$tag' отсутствует server" }
                val configuredTls = server.opt("tls")
                require(configuredTls == null || configuredTls is JSONObject) {
                    "Параметр tls у DNS-сервера '$tag' должен быть JSON-объектом"
                }
                val tls = server.optJSONObject("tls") ?: JSONObject()
                require(!tls.optBoolean("insecure", false)) {
                    "DNS '$tag' отключает проверку TLS-сертификата; небезопасная конфигурация отклонена"
                }
                tls.put("enabled", true).put("insecure", false)
                if (tls.optString("server_name").isBlank()) {
                    val isIpLiteral = runCatching { IpLiteralParser.parse(serverHost); true }.getOrDefault(false)
                    require(!isIpLiteral) {
                        "Для DNS '$tag' с IP-адресом требуется tls.server_name"
                    }
                    tls.put("server_name", serverHost)
                }
                server.put("tls", tls)
                server.put("detour", finalTag)
            }
        }

        val bootstrapTag = uniqueTag("tornex-bootstrap-dot", usedTags)
        val remoteTag = uniqueTag("tornex-secure-doh", usedTags)
        servers.put(bootstrapDnsServer(provider, bootstrapTag))
        servers.put(remoteDnsServer(finalTag, provider, remoteTag))
        dns.put("servers", servers)
            .put("final", remoteTag)
        dns.put("strategy", settings.dnsStrategy)
        return bootstrapTag
    }

    private fun applyAdvancedOutboundOptions(outbound: JSONObject, settings: AppSettings) {
        // Multiplexing belongs to proxy outbounds only; applying it to direct,
        // block, DNS or selector outbounds creates invalid/meaningless config.
        if (outbound.optString("type") in setOf("direct", "block", "dns", "selector", "urltest")) return
        if (settings.multiplexEnabled) {
            outbound.put(
                "multiplex",
                JSONObject()
                    .put("enabled", true)
                    .put("protocol", settings.multiplexProtocol)
                    .put("max_connections", settings.multiplexMaxConnections)
                    .put("padding", false)
            )
        } else {
            outbound.remove("multiplex")
        }
        if (settings.tlsRecordFragment) {
            val tls = outbound.optJSONObject("tls")
            if (tls != null && tls.optBoolean("enabled", false)) {
                tls.put("fragment", true)
                tls.put("record_fragment", true)
                // sing-box 1.12+ exposes TLS fragmentation and its fallback delay.
                tls.put("fragment_fallback_delay", "${settings.tlsFragmentFallbackDelayMillis}ms")
            }
        }
    }

    private fun uniqueTag(base: String, usedTags: MutableSet<String>): String {
        if (usedTags.add(base)) return base
        var suffix = 2
        while (!usedTags.add("$base-$suffix")) suffix++
        return "$base-$suffix"
    }

    private fun bootstrapDnsServer(provider: String, tag: String = "bootstrap-dns"): JSONObject {
        val (address, tlsName) = dnsProvider(provider)
        return JSONObject()
            .put("type", "tls")
            .put("tag", tag)
            .put("server", address)
            .put("server_port", 853)
            .put("tls", JSONObject().put("enabled", true).put("server_name", tlsName))
            // Do not set detour="direct": the built-in direct outbound is empty and
            // sing-box 1.14+ rejects DNS transports detouring through it. The resolver
            // address is a literal IP, so bootstrap lookup does not need another DNS query.
    }

    private fun remoteDnsServer(detourTag: String, provider: String, tag: String = DNS_TAG): JSONObject {
        val (address, tlsName) = dnsProvider(provider)
        return JSONObject()
            .put("type", "https")
            .put("tag", tag)
            .put("server", address)
            .put("server_port", 443)
            .put("path", "/dns-query")
            .put("tls", JSONObject().put("enabled", true).put("server_name", tlsName))
            .put("detour", detourTag)
    }

    private fun dnsProvider(provider: String): Pair<String, String> = when (provider.trim().lowercase()) {
        "google" -> "8.8.8.8" to "dns.google"
        "quad9" -> "9.9.9.9" to "dns.quad9.net"
        else -> "1.1.1.1" to "cloudflare-dns.com"
    }

    private fun buildOutbound(profile: NodeProfile): JSONObject {
        val raw = profile.rawConfig.trim()
        val scheme = raw.substringBefore("://", "").lowercase()
        require(scheme.isNotBlank()) { "Неизвестный формат ссылки сервера" }

        return when (scheme) {
            "vmess" -> buildVmess(raw)
            "vless", "trojan", "ss", "socks", "socks5", "hy2", "hysteria2", "tuic", "anytls" -> {
                val uri = if (scheme == "ss") parseShadowsocksUri(raw) else URI(raw)
                require(!uri.host.isNullOrBlank() && uri.port in 1..65535) { "В ссылке отсутствует адрес сервера или порт" }
                when (scheme) {
                    "vless" -> buildVless(uri)
                    "trojan" -> buildTrojan(uri)
                    "ss" -> buildShadowsocks(uri)
                    "socks", "socks5" -> buildSocks(uri)
                    "tuic" -> buildTuic(uri)
                    "anytls" -> buildAnyTls(uri)
                    else -> buildHysteria2(uri)
                }
            }
            else -> throw IllegalArgumentException("Протокол $scheme пока нельзя преобразовать в sing-box")
        }
    }

    private fun buildVless(uri: URI): JSONObject {
        val userId = decode(uri.rawUserInfo.orEmpty())
        require(userId.isNotBlank()) { "В VLESS-ссылке отсутствует UUID" }
        val q = query(uri)
        val result = baseOutbound("vless", uri).put("uuid", userId)
        q["flow"]?.takeIf { it.isNotBlank() }?.let { result.put("flow", it) }
        addTls(result, uri.host, q, q["security"]?.lowercase() in setOf("tls", "reality"))
        addTransport(result, q["type"] ?: q["network"], q["path"], q["host"], q["serviceName"] ?: q["service_name"])
        return result
    }

    private fun buildVmess(raw: String): JSONObject {
        val encoded = raw.substringAfter("vmess://", "").substringBefore('#').substringBefore('?')
        val decoded = decodeBase64(encoded) ?: throw IllegalArgumentException("Некорректная Base64-ссылка VMess")
        val data = JSONObject(String(decoded, StandardCharsets.UTF_8))
        val host = data.optString("add").trim()
        val port = data.optString("port").toIntOrNull() ?: data.optInt("port", -1)
        val uuid = data.optString("id").trim()
        require(host.isNotBlank() && port in 1..65535 && uuid.isNotBlank()) { "В VMess отсутствуют обязательные параметры" }

        val result = JSONObject()
            .put("type", "vmess")
            .put("tag", PROXY_TAG)
            .put("server", host)
            .put("server_port", port)
            .put("uuid", uuid)
            .put("security", data.optString("scy").ifBlank { "auto" })
            .put("alter_id", data.optInt("aid", 0))

        if (data.optString("tls").equals("tls", ignoreCase = true)) {
            val q = mutableMapOf<String, String>()
            q["sni"] = data.optString("sni").ifBlank { data.optString("host") }
            q["fp"] = data.optString("fp")
            q["alpn"] = data.optString("alpn")
            addTls(result, host, q, true)
        }
        addTransport(
            result,
            data.optString("net").ifBlank { "tcp" },
            data.optString("path"),
            data.optString("host"),
            data.optString("path")
        )
        return result
    }

    private fun buildTrojan(uri: URI): JSONObject {
        val password = decode(uri.rawUserInfo.orEmpty())
        require(password.isNotBlank()) { "В Trojan-ссылке отсутствует пароль" }
        val q = query(uri)
        val result = baseOutbound("trojan", uri).put("password", password)
        addTls(result, uri.host, q, true)
        addTransport(result, q["type"] ?: q["network"], q["path"], q["host"], q["serviceName"] ?: q["service_name"])
        return result
    }

    /** Supports both SIP002 links and legacy links with a fully Base64-encoded authority. */
    private fun parseShadowsocksUri(raw: String): URI {
        val body = raw.removePrefix("ss://")
        val fragment = body.substringAfter('#', "").let { if (it.isNotBlank()) "#$it" else "" }
        val withoutFragment = body.substringBefore('#')
        val query = withoutFragment.indexOf('?').let { if (it >= 0) withoutFragment.substring(it) else "" }
        val authority = withoutFragment.substringBefore('?')
        if (!authority.contains('@')) {
            val decoded = decodeBase64(authority)
                ?: throw IllegalArgumentException("Некорректная Base64-ссылка Shadowsocks")
            return URI("ss://${String(decoded, StandardCharsets.UTF_8)}$query$fragment")
        }
        val userInfo = authority.substringBefore('@')
        if (!decode(userInfo).contains(':')) {
            val decoded = decodeBase64(userInfo)
                ?: throw IllegalArgumentException("Некорректные данные авторизации Shadowsocks")
            return URI("ss://${String(decoded, StandardCharsets.UTF_8)}@${authority.substringAfter('@')}$query$fragment")
        }
        return URI(raw)
    }

    private fun buildShadowsocks(uri: URI): JSONObject {
        val userInfo = decode(uri.rawUserInfo.orEmpty())
        val credentials = if (userInfo.contains(':')) userInfo else {
            val decoded = decodeBase64(userInfo)
                ?: throw IllegalArgumentException("Некорректные данные авторизации Shadowsocks")
            String(decoded, StandardCharsets.UTF_8)
        }
        val method = credentials.substringBefore(':')
        val password = credentials.substringAfter(':', "")
        require(method.isNotBlank() && password.isNotBlank()) { "В Shadowsocks-ссылке отсутствуют метод шифрования или пароль" }
        return baseOutbound("shadowsocks", uri)
            .put("method", method)
            .put("password", password)
    }

    private fun buildSocks(uri: URI): JSONObject {
        val result = baseOutbound("socks", uri)
        val userInfo = uri.rawUserInfo?.let(::decode).orEmpty()
        if (userInfo.isNotBlank()) {
            result.put("username", userInfo.substringBefore(':'))
            if (userInfo.contains(':')) result.put("password", userInfo.substringAfter(':'))
        }
        return result
    }

    private fun buildTuic(uri: URI): JSONObject {
        val credentials = decode(uri.rawUserInfo.orEmpty())
        val uuid = credentials.substringBefore(':')
        val password = credentials.substringAfter(':', "")
        require(uuid.isNotBlank() && password.isNotBlank()) { "В TUIC-ссылке ожидаются UUID и пароль" }
        val q = query(uri)
        val congestion = q["congestion_control"].orEmpty().ifBlank { "cubic" }
        require(congestion in setOf("cubic", "new_reno", "bbr")) { "Неизвестный congestion_control для TUIC" }
        val relayMode = q["udp_relay_mode"].orEmpty().ifBlank { "native" }
        require(relayMode in setOf("native", "quic")) { "Неизвестный udp_relay_mode для TUIC" }
        val result = baseOutbound("tuic", uri)
            .put("uuid", uuid)
            .put("password", password)
            .put("congestion_control", congestion)
            .put("udp_relay_mode", relayMode)
            .put("zero_rtt_handshake", q["zero_rtt_handshake"] in setOf("1", "true") || q["zero_rtt"] in setOf("1", "true"))
        q["heartbeat"]?.takeIf { it.isNotBlank() }?.let {
            require(isDuration(it)) { "Некорректный heartbeat для TUIC" }
            result.put("heartbeat", it)
        }
        addTls(result, uri.host, q, true)
        return result
    }

    private fun buildAnyTls(uri: URI): JSONObject {
        val password = decode(uri.rawUserInfo.orEmpty())
        require(password.isNotBlank()) { "В AnyTLS-ссылке отсутствует пароль" }
        val q = query(uri)
        val result = baseOutbound("anytls", uri).put("password", password)
        q["idle_session_check_interval"]?.takeIf { it.isNotBlank() }?.let {
            require(isDuration(it)) { "Некорректный idle_session_check_interval для AnyTLS" }
            result.put("idle_session_check_interval", it)
        }
        q["idle_session_timeout"]?.takeIf { it.isNotBlank() }?.let {
            require(isDuration(it)) { "Некорректный idle_session_timeout для AnyTLS" }
            result.put("idle_session_timeout", it)
        }
        q["min_idle_session"]?.takeIf { it.isNotBlank() }?.let {
            val count = it.toIntOrNull()
            require(count != null && count in 0..1000) { "Некорректный min_idle_session для AnyTLS" }
            result.put("min_idle_session", count)
        }
        addTls(result, uri.host, q, true)
        return result
    }

    private fun buildHysteria2(uri: URI): JSONObject {
        val q = query(uri)
        val password = decode(uri.rawUserInfo.orEmpty())
        require(password.isNotBlank()) { "В Hysteria2-ссылке отсутствует пароль" }
        val result = baseOutbound("hysteria2", uri).put("password", password)
        val obfsType = q["obfs"].orEmpty()
        val obfsPassword = q["obfs-password"].orEmpty()
        if (obfsType.isNotBlank()) {
            require(obfsPassword.isNotBlank()) { "Для obfs указан тип, но отсутствует obfs-password" }
            result.put("obfs", JSONObject().put("type", obfsType).put("password", obfsPassword))
        }
        addTls(result, uri.host, q, true)
        return result
    }

    private fun baseOutbound(type: String, uri: URI): JSONObject = JSONObject()
        .put("type", type)
        .put("tag", PROXY_TAG)
        .put("server", uri.host)
        .put("server_port", uri.port)

    private fun addTls(target: JSONObject, fallbackHost: String, q: Map<String, String>, enabled: Boolean) {
        if (!enabled) return
        require(q["allowInsecure"] !in setOf("1", "true") &&
            q["allow_insecure"] !in setOf("1", "true") &&
            q["insecure"] !in setOf("1", "true")) {
            "Ссылка отключает проверку TLS-сертификата; Tornex отклоняет такое подключение"
        }
        val tls = JSONObject()
            .put("enabled", true)
            .put("server_name", q["sni"].orEmpty().ifBlank { q["serverName"].orEmpty() }.ifBlank { fallbackHost })
            .put("insecure", false)
        val alpn = q["alpn"].orEmpty().split(',').map { it.trim() }.filter { it.isNotBlank() }
        if (alpn.isNotEmpty()) tls.put("alpn", JSONArray(alpn))
        (q["fp"] ?: q["fingerprint"])?.takeIf { it.isNotBlank() }?.let { fingerprint ->
            tls.put("utls", JSONObject().put("enabled", true).put("fingerprint", fingerprint))
        }
        if (q["security"]?.lowercase() == "reality") {
            val publicKey = q["pbk"].orEmpty().ifBlank { q["publicKey"].orEmpty() }
            val shortId = q["sid"].orEmpty().ifBlank { q["shortId"].orEmpty() }
            require(decodeBase64(publicKey)?.size == 32) { "Для Reality нужен корректный публичный ключ pbk (32 байта Base64URL)" }
            require(shortId.length <= 16 && shortId.length % 2 == 0 && shortId.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) {
                "Некорректный Reality shortId: ожидается до 16 шестнадцатеричных символов"
            }
            // sing-box accepts an empty short_id; it is a valid Reality value.
            tls.put("reality", JSONObject().put("enabled", true).put("public_key", publicKey).put("short_id", shortId.lowercase()))
        }
        target.put("tls", tls)
    }

    private fun addTransport(target: JSONObject, rawType: String?, path: String?, host: String?, serviceName: String?) {
        val type = rawType.orEmpty().lowercase()
        if (type.isBlank() || type == "tcp" || type == "raw") return
        val transport = when (type) {
            "ws" -> JSONObject().put("type", "ws")
            "grpc" -> JSONObject().put("type", "grpc")
            "http", "h2" -> JSONObject().put("type", "http")
            "httpupgrade" -> JSONObject().put("type", "httpupgrade")
            "quic" -> JSONObject().put("type", "quic")
            else -> throw IllegalArgumentException("Транспорт $type пока не поддержан конвертером")
        }
        path?.takeIf { it.isNotBlank() }?.let { transport.put("path", it) }
        when (type) {
            "grpc" -> serviceName?.takeIf { it.isNotBlank() }?.let { transport.put("service_name", it) }
            "http", "h2" -> host?.takeIf { it.isNotBlank() }?.let { hosts ->
                transport.put("host", JSONArray(hosts.split(',').map { it.trim() }.filter { it.isNotBlank() }))
            }
            "httpupgrade" -> host?.takeIf { it.isNotBlank() }?.let { transport.put("host", it) }
            "ws" -> host?.takeIf { it.isNotBlank() }?.let { transport.put("headers", JSONObject().put("Host", it)) }
        }
        target.put("transport", transport)
    }

    private fun query(uri: URI): Map<String, String> {
        val raw = uri.rawQuery ?: return emptyMap()
        return raw.split('&')
            .filter { it.isNotBlank() }
            .associate { item ->
                val key = decode(item.substringBefore('='))
                val value = decode(item.substringAfter('=', ""))
                key to value
            }
    }

    private fun decode(value: String): String = try {
        // A literal '+' is valid in URI user-info; URLDecoder would otherwise turn it into a space.
        URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8.name())
    } catch (_: Exception) {
        value
    }

    private fun isDuration(value: String): Boolean =
        value.matches(Regex("(?:[0-9]+(?:\\.[0-9]+)?(?:ns|us|µs|ms|s|m|h))+"))

    private fun decodeBase64(value: String): ByteArray? {
        if (value.isBlank()) return null
        val normalized = value.replace('-', '+').replace('_', '/')
        val padded = normalized + "=".repeat((4 - normalized.length % 4) % 4)
        return try {
            Base64.getDecoder().decode(padded)
        } catch (_: IllegalArgumentException) {
            try {
                Base64.getUrlDecoder().decode(value)
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}
