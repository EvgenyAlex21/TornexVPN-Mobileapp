package app.tornex.vpn.engine.config

import app.tornex.vpn.data.AppSettings
import app.tornex.vpn.data.TrafficRouteRule
import org.json.JSONArray
import org.json.JSONObject
import java.net.IDN

/**
 * Compiles the persisted app/domain routing policy to sing-box 1.14 route rules.
 * These are configuration rules only: they take effect after a compatible native core
 * is bundled, validated and connected to Android's VPN platform interface.
 */
object RoutingPolicyCompiler {
    const val MODE_ALL = "all"
    const val MODE_INCLUDE = "include"
    const val MODE_EXCLUDE = "exclude"

    fun buildRoute(settings: AppSettings, finalOutbound: String, ruleSetDownloadDetour: String = finalOutbound): JSONObject {
        require(finalOutbound.isNotBlank()) { "Не задан конечный маршрут" }
        val packages = normalizePackageNames(settings.selectedPackages)
        val directDomains = normalizeDomains(settings.directDomains)
        val blockedDomains = normalizeDomains(settings.blockedDomains)

        val mode = normalizeMode(settings.routingMode)
        if (mode == MODE_INCLUDE) {
            require(packages.isNotEmpty()) {
                "Режим «Только выбранные» требует хотя бы одного выбранного приложения"
            }
        }
        val enabledRuleSets = settings.remoteRuleSets.filter { it.enabled }
        require(enabledRuleSets.map { it.tag }.distinct().size == enabledRuleSets.size) {
            "Tag удалённого rule-set должен быть уникальным"
        }
        require(enabledRuleSets.size <= 20) { "Можно включить не более 20 удалённых rule-set" }
        val rules = JSONArray()

        // Domain rules rely on SNI / HTTP Host extraction. The sniff action must run
        // before any rule that matches domain fields.
        val hasDomainMatchers = directDomains.isNotEmpty() || blockedDomains.isNotEmpty() ||
            effectiveRouteRules(settings).any { it.domains.isNotEmpty() }
        if (settings.sniffingEnabled && (hasDomainMatchers || settings.quicMode != "proxy")) {
            rules.put(JSONObject().put("action", "sniff"))
        }
        if (settings.quicMode != "proxy") {
            val quicRule = JSONObject().put("protocol", JSONArray().put("quic"))
            when (settings.quicMode) {
                "direct" -> quicRule.put("action", "route").put("outbound", "direct")
                "reject" -> quicRule.put("action", "reject")
            }
            rules.put(quicRule)
        }

        val ipRulesExist = effectiveRouteRules(settings).any { it.ipCidrs.isNotEmpty() }
        if (ipRulesExist && settings.domainStrategy == "ip_on_demand") {
            rules.put(JSONObject().put("action", "resolve").put("strategy", settings.dnsStrategy))
        }

        if (settings.bypassLan) {
            rules.put(
                JSONObject()
                    .put("ip_is_private", true)
                    .put("action", "route")
                    .put("outbound", "direct")
            )
        }
        if (blockedDomains.isNotEmpty()) {
            rules.put(
                JSONObject()
                    .put("domain_suffix", JSONArray(blockedDomains))
                    .put("action", "reject")
            )
        }
        if (directDomains.isNotEmpty()) {
            rules.put(
                JSONObject()
                    .put("domain_suffix", JSONArray(directDomains))
                    .put("action", "route")
                    .put("outbound", "direct")
            )
        }
        if (ipRulesExist && settings.domainStrategy == "ip_if_non_match") {
            rules.put(JSONObject().put("action", "resolve").put("strategy", settings.dnsStrategy))
        }
        effectiveRouteRules(settings).forEach { rule ->
            rules.put(compileCustomRule(rule, finalOutbound))
        }
        enabledRuleSets.forEach { ruleSet ->
            val matcher = JSONObject().put("rule_set", JSONArray().put(ruleSet.tag))
            when (ruleSet.outbound) {
                "block" -> matcher.put("action", "reject")
                "direct" -> matcher.put("action", "route").put("outbound", "direct")
                else -> matcher.put("action", "route").put("outbound", finalOutbound)
            }
            rules.put(matcher)
        }
        if (packages.isNotEmpty() && mode != MODE_ALL) {
            val target = if (mode == MODE_INCLUDE) finalOutbound else "direct"
            rules.put(
                JSONObject()
                    .put("package_name", JSONArray(packages))
                    .put("action", "route")
                    .put("outbound", target)
            )
        }

        // TUN include_package already limits capture to the selected apps.
        // Their default route must therefore be the VPN outbound, never direct.
        val result = JSONObject().put("rules", rules).put("final", finalOutbound)
        val ruleSets = JSONArray()
        enabledRuleSets.forEach { item ->
            ruleSets.put(
                JSONObject()
                    .put("type", "remote")
                    .put("tag", item.tag)
                    .put("format", item.format)
                    .put("url", item.url)
                    .put("update_interval", "1d")
                    // Sing-box 1.14 deprecates the implicit HTTP client used by
                    // remote rule sets. Bind downloads to the selected VPN outbound.
                    .put("http_client", JSONObject().put("detour", ruleSetDownloadDetour))
            )
        }
        if (ruleSets.length() > 0) result.put("rule_set", ruleSets)
        return result
    }

    private fun effectiveRouteRules(settings: AppSettings): List<TrafficRouteRule> {
        if (!settings.useTrafficPreset) return settings.routeRules
        val preset = when (settings.trafficPresetId) {
            "ru_direct" -> listOf(
                TrafficRouteRule(
                    id = "preset-ru-direct", name = "Домены RU/SU напрямую",
                    domains = listOf("regexp:\\.(ru|su|xn--p1ai)$"), outbound = "direct"
                )
            )
            "tracker_block" -> listOf(
                TrafficRouteRule(
                    id = "preset-tracker-block", name = "Блокировка рекламных трекеров",
                    domains = listOf("doubleclick.net", "googletagmanager.com", "google-analytics.com", "app-measurement.com"),
                    outbound = "block"
                )
            )
            "social_proxy" -> listOf(
                TrafficRouteRule(
                    id = "preset-social-proxy", name = "Социальные сети через прокси",
                    domains = listOf("instagram.com", "facebook.com", "tiktok.com", "x.com", "twitter.com", "reddit.com"),
                    outbound = "proxy"
                )
            )
            else -> emptyList()
        }
        // Built-in preset rules are prepended; user rules retain their order afterwards.
        return preset + settings.routeRules
    }

    private fun compileCustomRule(rule: TrafficRouteRule, finalOutbound: String): JSONObject {
        require(rule.domains.isNotEmpty() || rule.ipCidrs.isNotEmpty() || rule.ports.isNotBlank() || rule.network != "all") {
            "Правило «${rule.name}» не содержит условий"
        }
        val result = JSONObject()
        if (rule.domains.isNotEmpty()) {
            val normalized = rule.domains.map { value ->
                val source = value.trim()
                when {
                    source.startsWith("full:") -> "full:" + normalizeDomain(source.removePrefix("full:"))
                    source.startsWith("domain:") -> normalizeDomain(source.removePrefix("domain:"))
                    source.startsWith("keyword:") -> {
                        val keyword = source.removePrefix("keyword:").trim().lowercase()
                        require(keyword.length in 1..64 && keyword.all { it.isLetterOrDigit() || it == '-' || it == '.' }) { "Некорректное ключевое слово домена: $source" }
                        "keyword:$keyword"
                    }
                    source.startsWith("regexp:") -> {
                        val regex = source.removePrefix("regexp:")
                        require(regex.length <= 128 && runCatching { Regex(regex) }.isSuccess) { "Некорректное регулярное выражение домена" }
                        "regexp:$regex"
                    }
                    else -> normalizeDomain(source)
                }
            }
            val full = normalized.filter { it.startsWith("full:") }.map { it.removePrefix("full:") }
            val suffix = normalized.filterNot { it.startsWith("full:") || it.startsWith("keyword:") || it.startsWith("regexp:") }
            val keyword = normalized.filter { it.startsWith("keyword:") }.map { it.removePrefix("keyword:") }
            val regex = normalized.filter { it.startsWith("regexp:") }.map { it.removePrefix("regexp:") }
            if (full.isNotEmpty()) result.put("domain", JSONArray(full))
            if (suffix.isNotEmpty()) result.put("domain_suffix", JSONArray(suffix))
            if (keyword.isNotEmpty()) result.put("domain_keyword", JSONArray(keyword))
            if (regex.isNotEmpty()) result.put("domain_regex", JSONArray(regex))
        }
        if (rule.ipCidrs.isNotEmpty()) {
            rule.ipCidrs.forEach { cidr -> validateCidr(cidr) }
            result.put("ip_cidr", JSONArray(rule.ipCidrs.distinct()))
        }
        if (rule.network != "all") result.put("network", JSONArray().put(rule.network))
        if (rule.ports.isNotBlank()) {
            val (ports, ranges) = parsePorts(rule.ports)
            if (ports.isNotEmpty()) result.put("port", JSONArray(ports))
            if (ranges.isNotEmpty()) result.put("port_range", JSONArray(ranges))
        }
        when (rule.outbound) {
            "block" -> result.put("action", "reject")
            "direct" -> result.put("action", "route").put("outbound", "direct")
            else -> result.put("action", "route").put("outbound", finalOutbound)
        }
        return result
    }

    private fun parsePorts(value: String): Pair<List<Int>, List<String>> {
        val ports = linkedSetOf<Int>()
        val ranges = linkedSetOf<String>()
        value.split(',').map(String::trim).filter(String::isNotEmpty).forEach { token ->
            if ('-' in token) {
                val parts = token.split('-', limit = 2)
                require(parts.size == 2) { "Некорректный диапазон портов: $token" }
                val start = parts[0].toIntOrNull(); val end = parts[1].toIntOrNull()
                require(start != null && end != null && start in 1..65535 && end in start..65535) { "Некорректный диапазон портов: $token" }
                ranges += "$start:$end"
            } else {
                val port = token.toIntOrNull()
                require(port != null && port in 1..65535) { "Некорректный порт: $token" }
                ports += port
            }
        }
        require(ports.size + ranges.size <= 32) { "В одном правиле допускается не более 32 портов и диапазонов" }
        return ports.toList() to ranges.toList()
    }

    private fun validateCidr(value: String) {
        val parts = value.trim().split('/', limit = 2)
        require(parts.size == 2) { "IP-условие должно быть адресом или CIDR: $value" }
        val parsed = app.tornex.vpn.engine.IpLiteralParser.parse(parts[0])
        val prefix = parts[1].toIntOrNull() ?: throw IllegalArgumentException("Некорректная маска CIDR: $value")
        val max = if (parsed.address.size == 4) 32 else 128
        require(prefix in 0..max) { "Некорректная маска CIDR: $value" }
    }

    /** Parses one domain per line; wildcard prefixes are stored as suffix matches. */
    fun parseDomainLines(text: String): List<String> {
        val raw = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        require(raw.size <= 200) { "Можно добавить не более 200 доменов в один список" }
        return raw.map { normalizeDomain(it) }.distinct().sorted()
    }

    fun normalizeMode(value: String): String = when (value.trim().lowercase()) {
        MODE_INCLUDE, "only_selected", "только выбранные" -> MODE_INCLUDE
        MODE_EXCLUDE, "исключить выбранные" -> MODE_EXCLUDE
        else -> MODE_ALL
    }

    fun normalizePackageNames(values: List<String>): List<String> {
        require(values.size <= 500) { "Слишком много приложений в правиле маршрутизации" }
        return values.map(String::trim)
            .filter(::isValidPackageName)
            .distinct()
            .sorted()
    }

    private fun normalizeDomains(values: List<String>): List<String> {
        require(values.size <= 200) { "Можно добавить не более 200 доменов в один список" }
        return values.map(::normalizeDomain).distinct().sorted()
    }

    private fun normalizeDomain(value: String): String {
        val source = value.trim().lowercase().removePrefix("*.").trimStart('.').trimEnd('.')
        require(source.isNotBlank() && source.length <= 253) { "Пустой или слишком длинный домен" }
        require(!source.contains('/') && !source.contains(':') && !source.contains('@') && !source.contains(' ')) {
            "Укажите домен без протокола, пути или порта: $value"
        }
        val ascii = runCatching { IDN.toASCII(source, IDN.USE_STD3_ASCII_RULES).lowercase() }
            .getOrElse { throw IllegalArgumentException("Некорректное доменное имя: $value") }
        val labels = ascii.split('.')
        require(labels.all { it.length in 1..63 && !it.startsWith('-') && !it.endsWith('-') }) {
            "Некорректное доменное имя: $value"
        }
        return ascii
    }

    private fun isValidPackageName(value: String): Boolean =
        value.length in 3..255 && value.split('.').all { part ->
            part.isNotEmpty() && part.first().isLetter() && part.all { it.isLetterOrDigit() || it == '_' }
        }
}
