package app.tornex.vpn.engine

import java.net.Inet6Address
import java.net.InetAddress

/** Strict IP-literal parser: hostnames are rejected and never trigger a DNS lookup. */
object IpLiteralParser {
    private val ipv4Chars = Regex("^[0-9.]+$")
    private val ipv6Chars = Regex("^[0-9a-fA-F:.]+$")
    private val hextet = Regex("^[0-9a-fA-F]{1,4}$")

    @JvmStatic
    fun parse(value: String): InetAddress {
        val literal = value.trim()
        require(literal.isNotEmpty() && literal.length <= 64 &&
            !literal.contains('/') && !literal.contains('%') &&
            !literal.startsWith('[') && !literal.endsWith(']')) {
            "Ожидался числовой IP-адрес"
        }

        if (ipv4Chars.matches(literal)) {
            return InetAddress.getByAddress(parseIpv4Bytes(literal))
        }

        require(literal.contains(':') && ipv6Chars.matches(literal)) {
            "Ожидался числовой IPv6-адрес"
        }
        return Inet6Address.getByAddress(null, parseIpv6Bytes(literal), -1)
    }

    private fun parseIpv4Bytes(value: String): ByteArray {
        val octets = value.split('.')
        require(octets.size == 4) { "Некорректный IPv4-адрес" }
        return octets.map { part ->
            require(part.isNotEmpty() && part.length <= 3 &&
                (part == "0" || !part.startsWith('0'))) {
                "Некорректный IPv4-адрес"
            }
            part.toIntOrNull()?.takeIf { it in 0..255 }?.toByte()
                ?: throw IllegalArgumentException("Некорректный IPv4-адрес")
        }.toByteArray()
    }

    /** Parses IPv6 ourselves so IPv4-mapped literals remain 16-byte IPv6 addresses. */
    private fun parseIpv6Bytes(input: String): ByteArray {
        var literal = input

        // An embedded IPv4 address is legal only as the final 32 bits of IPv6.
        if (literal.contains('.')) {
            val lastColon = literal.lastIndexOf(':')
            require(lastColon >= 0) { "Некорректный IPv6-адрес" }
            val ipv4Bytes = parseIpv4Bytes(literal.substring(lastColon + 1))
            val first = ((ipv4Bytes[0].toInt() and 0xff) shl 8) or
                (ipv4Bytes[1].toInt() and 0xff)
            val second = ((ipv4Bytes[2].toInt() and 0xff) shl 8) or
                (ipv4Bytes[3].toInt() and 0xff)
            literal = literal.substring(0, lastColon + 1) +
                first.toString(16) + ":" + second.toString(16)
        }

        val compression = literal.indexOf("::")
        val groups: List<String> = if (compression >= 0) {
            require(literal.indexOf("::", compression + 2) < 0) {
                "Некорректное сжатие IPv6"
            }
            val left = parseHextetPart(literal.substring(0, compression))
            val right = parseHextetPart(literal.substring(compression + 2))
            val zeroCount = 8 - left.size - right.size
            require(zeroCount >= 1) { "Некорректная длина IPv6-адреса" }
            left + List(zeroCount) { "0" } + right
        } else {
            parseHextetPart(literal).also {
                require(it.size == 8) { "Некорректная длина IPv6-адреса" }
            }
        }

        require(groups.size == 8) { "Некорректная длина IPv6-адреса" }
        val bytes = ByteArray(16)
        groups.forEachIndexed { index, group ->
            require(hextet.matches(group)) { "Некорректная группа IPv6" }
            val number = group.toInt(16)
            bytes[index * 2] = (number ushr 8).toByte()
            bytes[index * 2 + 1] = number.toByte()
        }
        return bytes
    }

    private fun parseHextetPart(part: String): List<String> {
        if (part.isEmpty()) return emptyList()
        val groups = part.split(':')
        require(groups.all { hextet.matches(it) }) { "Некорректная группа IPv6" }
        return groups
    }
}
