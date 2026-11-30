package app.tornex.vpn.importer

import app.tornex.vpn.data.NodeProfile
import app.tornex.vpn.engine.config.XrayJsonConfigConverter
import org.json.JSONObject
import org.json.JSONArray
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64

/** Parser for common share-link formats. Raw input is kept only in the encrypted vault. */
object ProfileParser {
    private const val MAX_IMPORTED_PROFILES = 2_000
    private val supportedSchemes = setOf("vless", "vmess", "trojan", "ss", "socks", "socks5", "hy2", "hysteria2", "tuic", "anytls")

    fun parseText(input: String): List<NodeProfile> {
        val text = input.trim().removePrefix("\uFEFF").trim()
        require(text.isNotEmpty()) { "Вставьте ссылку или текст подписки" }
        require(text.toByteArray(StandardCharsets.UTF_8).size <= 1_500_000) { "Импортируемый текст превышает лимит 1,5 МБ" }

        val firstConfigLine = text.removePrefix("\uFEFF").lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith(";") }
        if (firstConfigLine.equals("[Interface]", ignoreCase = true)) {
            val wireGuard = WireGuardConfigParser.parse(text)
            val firstPeer = wireGuard.peers.first()
            return listOf(
                NodeProfile(
                    name = "WireGuard · ${firstPeer.endpointHost}",
                    protocol = "WireGuard",
                    host = firstPeer.endpointHost,
                    port = firstPeer.endpointPort,
                    rawConfig = text
                )
            )
        }

        if (text.startsWith("{") || text.startsWith("[")) {
            require(text.toByteArray(StandardCharsets.UTF_8).size <= 1_500_000) {
                "Пользовательская JSON-подписка превышает 1,5 МБ"
            }
            return parseJsonProfiles(text)
        }

        val lines = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith(";") }
            .toList()
        require(lines.isNotEmpty()) { "В подписке нет конфигураций" }

        val candidateLines = if (lines.size == 1 && !hasKnownScheme(lines.first())) {
            val decoded = decodeBase64(lines.first())
            decoded?.toString(StandardCharsets.UTF_8)?.lineSequence()
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith(";") }
                ?.toList()
                ?: lines
        } else lines

        require(candidateLines.size <= MAX_IMPORTED_PROFILES) {
            "В одном импорте допускается не более $MAX_IMPORTED_PROFILES конфигураций"
        }
        val parsed = mutableListOf<NodeProfile>()
        val errors = mutableListOf<String>()
        candidateLines.forEachIndexed { index, line ->
            try {
                parsed += parseLink(line)
            } catch (e: Exception) {
                errors += "Строка ${index + 1}: ${e.message ?: "не удалось разобрать"}"
            }
        }
        if (parsed.isEmpty()) throw IllegalArgumentException(errors.firstOrNull() ?: "Не найдены поддерживаемые ссылки")
        return parsed.distinctBy { it.rawConfig }
    }

    private fun parseJsonProfiles(text: String): List<NodeProfile> {
        val rootObject = if (text.startsWith("{")) JSONObject(text) else null
        val configs = when {
            rootObject?.optJSONArray("configs") != null -> rootObject.optJSONArray("configs")!!
            text.startsWith("[") -> JSONArray(text)
            else -> null
        }
        if (configs != null) {
            require(configs.length() in 1..MAX_IMPORTED_PROFILES) {
                "JSON-подписка должна содержать от 1 до $MAX_IMPORTED_PROFILES конфигураций"
            }
            return (0 until configs.length()).mapIndexedNotNull { index, itemIndex ->
                val item = configs.optJSONObject(itemIndex)
                    ?: throw IllegalArgumentException("JSON-профиль ${index + 1} должен быть объектом")
                val normalized = normalizeJsonProfile(item)
                nodeFromJson(normalized, "JSON-профиль ${index + 1}")
            }.distinctBy { it.rawConfig }
        }
        val root = rootObject ?: throw IllegalArgumentException("JSON должен быть объектом или массивом конфигураций")
        val normalized = normalizeJsonProfile(root)
        return listOf(nodeFromJson(normalized, "Пользовательская JSON-конфигурация"))
    }

    private fun normalizeJsonProfile(source: JSONObject): JSONObject {
        if (XrayJsonConfigConverter.isXray(source)) {
            // Validate supported Xray semantics during import, not later when Connect is tapped.
            XrayJsonConfigConverter.convert(source)
            return source
        }
        if (source.has("protocol") && source.has("settings")) {
            val wrapped = JSONObject().put("outbounds", JSONArray().put(source))
            XrayJsonConfigConverter.convert(wrapped)
            return wrapped
        }
        if (source.has("type") && source.has("server")) {
            val outbound = JSONObject(source.toString())
            if (outbound.optString("tag").isBlank()) outbound.put("tag", "proxy")
            return JSONObject()
                .put("inbounds", JSONArray().put(defaultTunInbound()))
                .put("outbounds", JSONArray()
                    .put(outbound)
                    .put(JSONObject().put("type", "direct").put("tag", "direct"))
                    .put(JSONObject().put("type", "block").put("tag", "block")))
                .put("route", JSONObject().put("final", outbound.getString("tag")))
        }

        val outboundsValue = source.opt("outbounds")
        require(outboundsValue is JSONArray && outboundsValue.length() in 1..64) {
            "В sing-box JSON должен быть массив outbounds с 1–64 элементами"
        }
        require((0 until outboundsValue.length()).any { index ->
            val outbound = outboundsValue.optJSONObject(index)
            outbound != null && outbound.optString("type").isNotBlank()
        }) { "В sing-box JSON не найдено ни одного outbound с полем type" }

        val inboundsValue = source.opt("inbounds")
        require(inboundsValue == null || inboundsValue == JSONObject.NULL || inboundsValue is JSONArray) {
            "В sing-box JSON массив inbounds имеет неверный тип"
        }
        val inbounds = source.optJSONArray("inbounds") ?: JSONArray().also { source.put("inbounds", it) }
        if ((0 until inbounds.length()).none { inbounds.optJSONObject(it)?.optString("type") == "tun" }) {
            inbounds.put(defaultTunInbound())
        }
        return source
    }

    private fun defaultTunInbound(): JSONObject = JSONObject()
        .put("type", "tun")
        .put("tag", "tun-in")
        .put("address", JSONArray().put("172.19.0.1/30").put("fdfe:dcba:9876::1/126"))
        .put("mtu", 1400)
        .put("auto_route", true)
        .put("dns_mode", "hijack")

    private fun nodeFromJson(json: JSONObject, fallbackName: String): NodeProfile {
        val outbounds = json.optJSONArray("outbounds")
        val firstOutbound = outbounds?.optJSONObject(0)
        val settings = firstOutbound?.optJSONObject("settings")
        val vnext = settings?.optJSONArray("vnext")?.optJSONObject(0)
        val servers = settings?.optJSONArray("servers")?.optJSONObject(0)
        val host = firstOutbound?.optString("server")?.takeIf { !it.isNullOrBlank() }
            ?: vnext?.optString("address")?.takeIf { !it.isNullOrBlank() }
            ?: servers?.optString("address")?.takeIf { !it.isNullOrBlank() }
            ?: ""
        val port = firstOutbound?.optInt("server_port", 0)?.takeIf { it > 0 }
            ?: vnext?.optInt("port", 0)?.takeIf { it > 0 }
            ?: servers?.optInt("port", 0)?.takeIf { it > 0 }
            ?: 0
        val name = json.optString("remarks").takeIf { it.isNotBlank() }
            ?: json.optString("name").takeIf { it.isNotBlank() }
            ?: firstOutbound?.optString("tag")?.takeIf { it.isNotBlank() }
            ?: fallbackName
        val protocol = if (XrayJsonConfigConverter.isXray(json)) "Xray JSON" else "sing-box JSON"
        return NodeProfile(
            name = name.take(256),
            protocol = "JSON",
            host = host.take(253),
            port = port.coerceIn(0, 65535),
            rawConfig = json.toString()
        ).also { require(it.rawConfig.toByteArray(StandardCharsets.UTF_8).size <= 1_048_576) {
            "Одна JSON-конфигурация превышает 1 МиБ"
        } }
    }

    fun parseLink(raw: String): NodeProfile {
        val link = raw.trim()
        require(link.isNotEmpty()) { "Пустая ссылка" }
        val scheme = link.substringBefore("://", "").lowercase()
        require(scheme in supportedSchemes) { "Неподдерживаемый тип ссылки: ${scheme.ifBlank { "неизвестно" }}" }
        return if (scheme == "vmess") parseVmess(link) else parseUriLink(link, scheme)
    }

    private fun parseVmess(raw: String): NodeProfile {
        val encoded = raw.substringAfter("vmess://", "").substringBefore('#').substringBefore('?')
        val jsonBytes = decodeBase64(encoded) ?: throw IllegalArgumentException("Некорректная Base64-ссылка VMess")
        val json = JSONObject(String(jsonBytes, StandardCharsets.UTF_8))
        val host = json.optString("add").trim()
        val port = json.optString("port").toIntOrNull() ?: json.optInt("port", -1)
        require(host.isNotBlank() && port in 1..65535) { "В VMess отсутствует корректный адрес сервера или порт" }
        val name = json.optString("ps").takeIf { it.isNotBlank() } ?: "$host:$port"
        return NodeProfile(
            name = name,
            protocol = "VMess",
            host = host,
            port = port,
            rawConfig = raw
        )
    }

    private fun parseUriLink(raw: String, scheme: String): NodeProfile {
        val uri = if (scheme == "ss") normalizeShadowsocksUri(raw) else URI(raw)
        val host = uri.host ?: throw IllegalArgumentException("В ссылке не найден адрес сервера")
        val port = uri.port
        require(port in 1..65535) { "В ссылке не указан корректный порт" }

        val protocol = when (scheme) {
            "vless" -> "VLESS"
            "trojan" -> "Trojan"
            "ss" -> "Shadowsocks"
            "socks", "socks5" -> "SOCKS5"
            "hy2", "hysteria2" -> "Hysteria2"
            "tuic" -> "TUIC"
            "anytls" -> "AnyTLS"
            else -> scheme.uppercase()
        }
        val displayName = uri.rawFragment
            ?.let { decode(it) }
            ?.takeIf { it.isNotBlank() }
            ?: "$host:$port"
        return NodeProfile(
            name = displayName,
            protocol = protocol,
            host = host,
            port = port,
            rawConfig = raw
        )
    }

    private fun normalizeShadowsocksUri(raw: String): URI {
        val body = raw.removePrefix("ss://")
        val beforeFragment = body.substringBefore('#')
        val query = beforeFragment.indexOf('?').let { if (it >= 0) beforeFragment.substring(it) else "" }
        val authority = beforeFragment.substringBefore('?')
        if (!authority.contains('@')) {
            val decoded = decodeBase64(authority)
                ?: throw IllegalArgumentException("Некорректная Base64-строка Shadowsocks")
            val decodedText = String(decoded, StandardCharsets.UTF_8)
            return URI("ss://$decodedText$query${raw.substringAfter('#', "").let { if (it.isNotBlank()) "#$it" else "" }}")
        }
        val userInfo = authority.substringBefore('@')
        if (!userInfo.contains(':')) {
            val decoded = decodeBase64(userInfo)
                ?: throw IllegalArgumentException("Некорректные данные авторизации Shadowsocks")
            val decodedText = String(decoded, StandardCharsets.UTF_8)
            return URI("ss://$decodedText@${authority.substringAfter('@')}$query${raw.substringAfter('#', "").let { if (it.isNotBlank()) "#$it" else "" }}")
        }
        return URI(raw)
    }

    private fun decodeBase64(value: String): ByteArray? {
        // Subscription bodies are often wrapped across lines; strip whitespace and accept URL-safe alphabet.
        val clean = value.filterNot { it.isWhitespace() }.trimEnd('=')
        if (clean.isEmpty()) return null
        val padded = clean.replace('-', '+').replace('_', '/') + "=".repeat((4 - clean.length % 4) % 4)
        return try {
            Base64.getDecoder().decode(padded)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun hasKnownScheme(value: String): Boolean =
        value.substringBefore("://", "").lowercase() in supportedSchemes

    private fun decode(value: String): String = try {
        URLDecoder.decode(value, StandardCharsets.UTF_8.name())
    } catch (_: Exception) {
        value
    }
}
