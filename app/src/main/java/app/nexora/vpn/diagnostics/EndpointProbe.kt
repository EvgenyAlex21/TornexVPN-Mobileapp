package app.tornex.vpn.diagnostics

import app.tornex.vpn.data.NodeProfile
import java.net.ConnectException
import java.net.InetAddress
import java.net.HttpURLConnection
import java.net.URL
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * A lightweight endpoint reachability check. This is NOT a VPN tunnel test and does not
 * authenticate to the provider. It only resolves the host and, for TCP protocols, opens
 * and immediately closes a TCP socket to the advertised port.
 */
sealed interface EndpointProbeResult {
    data class TcpReachable(
        val resolvedAddress: String,
        val dnsMillis: Long,
        val connectMillis: Long
    ) : EndpointProbeResult

    /** UDP has no connection handshake, so a TCP socket test would be misleading. */
    data class DnsResolved(
        val resolvedAddress: String,
        val dnsMillis: Long,
        val note: String = "UDP-порт нельзя достоверно проверить обычным TCP-тестом"
    ) : EndpointProbeResult

    /** Android's system reachability API; it may fall back to TCP when ICMP is unavailable. */
    data class IcmpReachable(val resolvedAddress: String, val elapsedMillis: Long, val systemFallbackPossible: Boolean = true) : EndpointProbeResult

    data class Failed(val reason: String) : EndpointProbeResult
}

fun interface HostResolver {
    fun resolve(host: String): List<InetAddress>
}

fun interface TcpConnector {
    @Throws(Exception::class)
    fun connect(address: InetAddress, port: Int, timeoutMillis: Int)
}

fun interface MonotonicClock {
    fun nanoTime(): Long
}

object EndpointProbe {
    private const val DEFAULT_TIMEOUT_MILLIS = 3_500
    private val udpProtocols = setOf("HYSTERIA2", "TUIC", "WIREGUARD")

    fun probe(
        profile: NodeProfile,
        timeoutMillis: Int = DEFAULT_TIMEOUT_MILLIS,
        resolver: HostResolver = HostResolver { InetAddress.getAllByName(it).toList() },
        connector: TcpConnector = TcpConnector { address, port, timeout ->
            Socket().use { socket -> socket.connect(java.net.InetSocketAddress(address, port), timeout) }
        },
        clock: MonotonicClock = MonotonicClock { System.nanoTime() }
    ): EndpointProbeResult {
        if (profile.host.isBlank()) return EndpointProbeResult.Failed("У профиля нет отдельного адреса сервера")
        if (profile.port !in 1..65535) return EndpointProbeResult.Failed("Некорректный порт сервера")
        if (timeoutMillis !in 250..15_000) return EndpointProbeResult.Failed("Некорректный тайм-аут проверки")

        val dnsStart = clock.nanoTime()
        val addresses = try {
            resolver.resolve(profile.host)
        } catch (_: UnknownHostException) {
            return EndpointProbeResult.Failed("Не удалось разрешить DNS-имя сервера")
        } catch (_: SecurityException) {
            return EndpointProbeResult.Failed("Система запретила DNS-запрос")
        } catch (_: Exception) {
            return EndpointProbeResult.Failed("Ошибка DNS-разрешения")
        }
        val dnsMillis = elapsedMillis(dnsStart, clock.nanoTime())
        val address = addresses.firstOrNull()
            ?: return EndpointProbeResult.Failed("DNS не вернул IP-адрес")

        if (profile.protocol.uppercase() in udpProtocols) {
            return EndpointProbeResult.DnsResolved(address.hostAddress.orEmpty(), dnsMillis)
        }

        val connectStart = clock.nanoTime()
        return try {
            connector.connect(address, profile.port, timeoutMillis)
            EndpointProbeResult.TcpReachable(
                resolvedAddress = address.hostAddress.orEmpty(),
                dnsMillis = dnsMillis,
                connectMillis = elapsedMillis(connectStart, clock.nanoTime())
            )
        } catch (_: SocketTimeoutException) {
            EndpointProbeResult.Failed("Тайм-аут TCP-подключения к серверу")
        } catch (_: ConnectException) {
            EndpointProbeResult.Failed("TCP-порт недоступен или соединение отклонено")
        } catch (_: SecurityException) {
            EndpointProbeResult.Failed("Система запретила TCP-подключение")
        } catch (_: Exception) {
            EndpointProbeResult.Failed("Не удалось установить TCP-соединение")
        }
    }

    fun probeIcmp(
        profile: NodeProfile,
        timeoutMillis: Int = 5_000,
        resolver: HostResolver = HostResolver { InetAddress.getAllByName(it).toList() },
        clock: MonotonicClock = MonotonicClock { System.nanoTime() }
    ): EndpointProbeResult {
        if (profile.host.isBlank()) return EndpointProbeResult.Failed("У профиля нет адреса сервера")
        if (timeoutMillis !in 250..30_000) return EndpointProbeResult.Failed("Некорректный тайм-аут проверки")
        val address = try {
            resolver.resolve(profile.host).firstOrNull()
                ?: return EndpointProbeResult.Failed("DNS не вернул IP-адрес")
        } catch (_: Exception) {
            return EndpointProbeResult.Failed("Не удалось разрешить адрес сервера")
        }
        val started = clock.nanoTime()
        return try {
            if (!address.isReachable(timeoutMillis)) {
                EndpointProbeResult.Failed("ICMP/system reachability не получил ответ; Android может блокировать echo")
            } else {
                EndpointProbeResult.IcmpReachable(address.hostAddress.orEmpty(), elapsedMillis(started, clock.nanoTime()))
            }
        } catch (_: SecurityException) {
            EndpointProbeResult.Failed("Android запретил системную проверку доступности")
        } catch (_: Exception) {
            EndpointProbeResult.Failed("Системная проверка доступности не выполнена")
        }
    }

    /**
     * Tests an HTTPS endpoint through the device's currently active routing path. When
     * Tornex's VpnService is active, Android routes this app request through that tunnel.
     * It does not create temporary tunnels and therefore is not a per-profile proxy ping.
     */
    fun probeCurrentTunnelHttp(
        urlText: String,
        method: String,
        timeoutMillis: Int = 5_000,
        repeats: Int = 1,
        keepAlive: Boolean = false
    ): Long {
        require(method == "GET" || method == "HEAD") { "Поддерживаются только GET и HEAD" }
        require(timeoutMillis in 250..30_000) { "Некорректный тайм-аут HTTP-проверки" }
        require(repeats in 1..2) { "Допускается один или два запроса" }
        val uri = java.net.URI(urlText)
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null) {
            "URL проверки должен использовать HTTPS и не содержать учётных данных"
        }
        var best = Long.MAX_VALUE
        repeat(repeats) {
            val connection = URL(uri.toString()).openConnection() as HttpURLConnection
            var reusableForKeepAlive = false
            try {
                connection.requestMethod = method
                connection.connectTimeout = timeoutMillis
                connection.readTimeout = timeoutMillis
                // Redirects are rejected: a test URL must not silently switch hosts or schemes.
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.setRequestProperty("Cache-Control", "no-cache, no-store")
                connection.setRequestProperty("Pragma", "no-cache")
                connection.setRequestProperty("Connection", if (keepAlive) "keep-alive" else "close")
                connection.setRequestProperty("User-Agent", "Tornex-Ping/1.0 Android")
                val started = System.nanoTime()
                val status = connection.responseCode
                val elapsed = elapsedMillis(started, System.nanoTime())
                require(status in 200..299) { "HTTP endpoint вернул статус $status" }
                // Consume the entity so HttpURLConnection can return a keep-alive socket
                // to its connection pool for the next same-host request.
                val body = runCatching { connection.inputStream }.getOrNull()
                body?.use { stream ->
                    val buffer = ByteArray(4096)
                    while (stream.read(buffer) >= 0) Unit
                }
                reusableForKeepAlive = keepAlive
                best = minOf(best, elapsed)
            } finally {
                if (!reusableForKeepAlive) connection.disconnect()
            }
        }
        return best
    }

    private fun elapsedMillis(startNanos: Long, endNanos: Long): Long =
        ((endNanos - startNanos).coerceAtLeast(0L) / 1_000_000L)
}

/** A comparable endpoint latency exists only for a completed TCP handshake. */
fun EndpointProbeResult.latencyMillisOrNull(): Long? = when (this) {
    is EndpointProbeResult.TcpReachable -> connectMillis
    is EndpointProbeResult.IcmpReachable -> elapsedMillis
    is EndpointProbeResult.DnsResolved, is EndpointProbeResult.Failed -> null
}

fun EndpointProbeResult.toUiText(): String = when (this) {
    is EndpointProbeResult.TcpReachable -> "TCP ${connectMillis} мс · DNS ${dnsMillis} мс · $resolvedAddress"
    is EndpointProbeResult.DnsResolved -> "DNS ${dnsMillis} мс · $resolvedAddress · UDP-порт не проверен"
    is EndpointProbeResult.IcmpReachable -> "ICMP/system ${elapsedMillis} мс · $resolvedAddress · Android fallback возможен"
    is EndpointProbeResult.Failed -> "Ошибка: $reason"
}
