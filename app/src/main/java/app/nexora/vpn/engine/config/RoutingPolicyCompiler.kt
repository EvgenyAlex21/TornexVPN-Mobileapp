package app.tornex.vpn.engine.config

import app.tornex.vpn.data.AppSettings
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

    fun buildRoute(settings: AppSettings, finalOutbound: String): JSONObject {
        require(finalOutbound.isNotBlank()) { "Не задан конечный маршрут" }
        val packages = settings.selectedPackages
            .map(String::trim)
            .filter(::isValidPackageName)
            .distinct()
            .sorted()
        require(packages.size <= 500) { "Слишком много приложений в правиле маршрутизации" }
        val directDomains = normalizeDomains(settings.directDomains)
        val blockedDomains = normalizeDomains(settings.blockedDomains)

        val mode = normalizeMode(settings.routingMode)
        val rules = JSONArray()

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
        if (packages.isNotEmpty() && mode != MODE_ALL) {
            val target = if (mode == MODE_INCLUDE) finalOutbound else "direct"
            rules.put(
                JSONObject()
                    .put("package_name", JSONArray(packages))
                    .put("action", "route")
                    .put("outbound", target)
            )
        }

        val final = when (mode) {
            MODE_INCLUDE -> if (packages.isEmpty()) "direct" else "direct"
            MODE_EXCLUDE, MODE_ALL -> finalOutbound
            else -> finalOutbound
        }
        return JSONObject().put("rules", rules).put("final", final)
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
