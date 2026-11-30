package app.tornex.vpn.importer

import app.tornex.vpn.data.NodeProfile
import org.json.JSONObject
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

        if (text.startsWith("{")) {
            require(text.toByteArray(StandardCharsets.UTF_8).size <= 1_048_576) {
                "Пользовательская JSON-конфигурация превышает 1 МиБ"
            }
            val json = JSONObject(text)
            require(json.has("outbounds") || json.has("inbounds")) {
                "JSON не похож на конфигурацию Xray или sing-box"
            }
            return listOf(
                NodeProfile(
                    name = "Пользовательская JSON-конфигурация",
                    protocol = "JSON",
                    host = "",
                    port = 0,
                    rawConfig = text
                )
            )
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
