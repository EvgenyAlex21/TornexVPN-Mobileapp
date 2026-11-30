package app.tornex.vpn.importer

import app.tornex.vpn.engine.IpLiteralParser
import java.net.IDN
import java.util.Base64

/** Strict, dependency-light parser for standard WireGuard INI configuration files. */
object WireGuardConfigParser {
    data class Peer(
        val endpointHost: String,
        val endpointPort: Int,
        val publicKey: String,
        val preSharedKey: String?,
        val allowedIps: List<String>,
        val keepaliveSeconds: Int?,
        val reserved: List<Int>
    )

    data class Config(
        val addresses: List<String>,
        val privateKey: String,
        val dnsServers: List<String>,
        val mtu: Int,
        val peers: List<Peer>
    )

    fun parse(source: String): Config {
        val sections = mutableListOf<MutableMap<String, String>>()
        var currentSection: MutableMap<String, String>? = null
        source.removePrefix("\uFEFF").lineSequence().forEachIndexed { index, rawLine ->
            val line = rawLine.substringBefore('#').substringBefore(';').trim()
            if (line.isEmpty()) return@forEachIndexed
            if (line.startsWith('[') && line.endsWith(']')) {
                val sectionName = line.substring(1, line.length - 1).trim().lowercase()
                require(sectionName == "interface" || sectionName == "peer") {
                    "Строка ${index + 1}: неизвестная секция [$sectionName]"
                }
                val section = linkedMapOf<String, String>()
                sections += section
                if (sectionName == "interface") {
                    require(sections.count { it.containsKey("__interface_marker") } == 0) {
                        "Поддерживается только одна секция [Interface]"
                    }
                    section["__interface_marker"] = "1"
                }
                currentSection = section
                return@forEachIndexed
            }
            val section = currentSection ?: throw IllegalArgumentException("Строка ${index + 1}: параметр указан до секции")
            val separator = line.indexOf('=')
            require(separator > 0) { "Строка ${index + 1}: ожидался параметр Key = Value" }
            val key = line.substring(0, separator).trim().lowercase()
            val value = line.substring(separator + 1).trim()
            require(key.isNotBlank() && value.isNotBlank()) { "Строка ${index + 1}: пустое имя или значение параметра" }
            require(key !in section) { "Строка ${index + 1}: параметр $key указан повторно" }
            section[key] = value
        }

        val interfaceSection = sections.firstOrNull { it.containsKey("__interface_marker") }
            ?: throw IllegalArgumentException("В файле отсутствует секция [Interface]")
        val peerSections = sections.filter { !it.containsKey("__interface_marker") }
        require(peerSections.isNotEmpty()) { "В файле отсутствует секция [Peer]" }

        val addresses = splitList(interfaceSection["address"])
        require(addresses.isNotEmpty()) { "В [Interface] отсутствует Address" }
        addresses.forEach { require(isCidr(it)) { "Некорректный адрес интерфейса: $it" } }

        val privateKey = interfaceSection["privatekey"].orEmpty()
        require(isWireGuardKey(privateKey)) { "В [Interface] отсутствует корректный PrivateKey" }
        val mtu = interfaceSection["mtu"]?.toIntOrNull() ?: 1408
        require(mtu in 576..9000) { "MTU должен быть в диапазоне 576–9000" }
        val dnsServers = splitList(interfaceSection["dns"])
        dnsServers.forEach { server ->
            require(isValidEndpointHost(server)) { "Некорректный DNS-сервер WireGuard: $server" }
        }

        val peers = peerSections.mapIndexed { index, section ->
            val endpoint = parseEndpoint(section["endpoint"].orEmpty(), index + 1)
            val publicKey = section["publickey"].orEmpty()
            require(isWireGuardKey(publicKey)) { "В [Peer ${index + 1}] отсутствует корректный PublicKey" }
            val psk = section["presharedkey"]?.also {
                require(isWireGuardKey(it)) { "В [Peer ${index + 1}] некорректный PresharedKey" }
            }
            val allowedIps = splitList(section["allowedips"])
            require(allowedIps.isNotEmpty()) { "В [Peer ${index + 1}] отсутствует AllowedIPs" }
            allowedIps.forEach { require(isCidr(it)) { "Некорректный AllowedIPs: $it" } }
            val keepalive = section["persistentkeepalive"]?.let {
                it.toIntOrNull()?.also { value -> require(value in 0..65535) { "Некорректный PersistentKeepalive" } }
                    ?: throw IllegalArgumentException("Некорректный PersistentKeepalive")
            }
            val reserved = section["reserved"]?.let(::parseReserved).orEmpty()
            Peer(endpoint.first, endpoint.second, publicKey, psk, allowedIps, keepalive, reserved)
        }

        return Config(addresses, privateKey, dnsServers, mtu, peers)
    }

    private fun parseEndpoint(value: String, peerNumber: Int): Pair<String, Int> {
        require(value.isNotBlank()) { "В [Peer $peerNumber] отсутствует Endpoint" }
        val host: String
        val portText: String
        if (value.startsWith("[")) {
            val closing = value.indexOf(']')
            require(closing > 1 && value.getOrNull(closing + 1) == ':') { "Некорректный Endpoint: $value" }
            host = value.substring(1, closing)
            portText = value.substring(closing + 2)
        } else {
            val colon = value.lastIndexOf(':')
            require(colon > 0) { "Некорректный Endpoint: $value" }
            host = value.substring(0, colon)
            portText = value.substring(colon + 1)
        }
        val port = portText.toIntOrNull()
        require(isValidEndpointHost(host) && port in 1..65535) {
            "Некорректный Endpoint: $value"
        }
        return host to port!!
    }

    private fun parseReserved(value: String): List<Int> {
        val items = splitList(value)
        require(items.size == 3) { "Reserved должен содержать три числа от 0 до 255" }
        return items.map {
            it.toIntOrNull()?.also { number -> require(number in 0..255) { "Reserved должен содержать три числа от 0 до 255" } }
                ?: throw IllegalArgumentException("Некорректное значение Reserved")
        }
    }

    private fun isWireGuardKey(value: String): Boolean = try {
        Base64.getDecoder().decode(value).size == 32
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun splitList(value: String?): List<String> = value.orEmpty()
        .split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    private fun isValidEndpointHost(host: String): Boolean {
        if (host.isBlank() || host.length > 253 || host.contains('%')) return false
        if (host.contains(':')) {
            return runCatching { IpLiteralParser.parse(host).address.size == 16 }.getOrDefault(false)
        }
        if (host.all { it.isDigit() || it == '.' }) {
            return runCatching { IpLiteralParser.parse(host).address.size == 4 }.getOrDefault(false)
        }
        return runCatching {
            val ascii = IDN.toASCII(host.trimEnd('.'), IDN.USE_STD3_ASCII_RULES)
            ascii.isNotBlank() && ascii.length <= 253 && ascii.split('.').all { label ->
                label.isNotEmpty() && label.length <= 63 &&
                    label.first().isLetterOrDigit() && label.last().isLetterOrDigit() &&
                    label.all { it.isLetterOrDigit() || it == '-' }
            }
        }.getOrDefault(false)
    }

    /** Strict CIDR validation uses the local numeric parser and can never perform DNS. */
    private fun isCidr(value: String): Boolean {
        if (value.count { it == '/' } != 1) return false
        val host = value.substringBefore('/', missingDelimiterValue = "")
        val prefix = value.substringAfter('/', missingDelimiterValue = "").toIntOrNull() ?: return false
        if (host.isBlank()) return false
        return runCatching {
            val address = IpLiteralParser.parse(host)
            val maxPrefix = if (address.address.size == 4) 32 else 128
            prefix in 0..maxPrefix
        }.getOrDefault(false)
    }
}
