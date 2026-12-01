package app.tornex.vpn.diagnostics

import app.tornex.vpn.data.NodeProfile
import java.net.ConnectException
import java.net.InetAddress
import java.net.HttpURLConnection
import java.net.URL
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException

sealed interface EndpointProbeResult {
    data class TcpReachable(
        val resolvedAddress: String,
        val dnsMillis: Long,
        val connectMillis: Long
    ) : EndpointProbeResult

    data class DnsResolved(
        val resolvedAddress: String,
        val dnsMillis: Long,
        val note: String = "UDP-порт нельзя достоверно проверить обычным TCP-тестом"
    ) : EndpointProbeResult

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


data class TunnelHttpProbeResult(
    val host: String,
    val elapsedMillis: Long,
    val method: String = "GET"
)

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
                val body = runCatching { connection.inputStream }.getOrNull()
                body?.use { stream ->
                    // A health check needs only a small response sample. Bound the read so
                    // a custom endpoint cannot make auto-selection download an unbounded body.
                    val buffer = ByteArray(4096)
                    var remainingBytes = 64 * 1024
                    while (remainingBytes > 0) {
                        val count = stream.read(buffer, 0, minOf(buffer.size, remainingBytes))
                        if (count <= 0) break
                        remainingBytes -= count
                    }
                }
                reusableForKeepAlive = keepAlive
                best = minOf(best, elapsed)
            } finally {
                if (!reusableForKeepAlive) connection.disconnect()
            }
        }
        return best
    }

    fun probeCurrentTunnelHttpWithFallback(
        urlTexts: List<String>,
        timeoutMillis: Int = 4_000,
        method: String = "GET",
        repeats: Int = 1,
        keepAlive: Boolean = false
    ): TunnelHttpProbeResult {
        require(timeoutMillis in 250..30_000) { "Некорректный тайм-аут HTTP-проверки" }
        val urls = urlTexts.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        require(urls.isNotEmpty()) { "Не задан URL для проверки VPN" }
        var lastError: Exception? = null
        for (urlText in urls) {
            try {
                val uri = java.net.URI(urlText)
                val elapsed = probeCurrentTunnelHttp(
                    urlText = urlText,
                    method = method,
                    timeoutMillis = timeoutMillis,
                    repeats = repeats,
                    keepAlive = keepAlive
                )
                return TunnelHttpProbeResult(uri.host.orEmpty(), elapsed.coerceAtLeast(1L), method)
            } catch (error: Exception) {
                lastError = error
            }
        }
        throw IllegalStateException(lastError?.message ?: "Нет HTTPS-ответа через VPN")
    }

    private fun elapsedMillis(startNanos: Long, endNanos: Long): Long {
        val elapsedNanos = (endNanos - startNanos).coerceAtLeast(0L)
        if (elapsedNanos == 0L) return 1L
        // Round up: a successful sub-millisecond operation must never appear as 0 ms.
        return ((elapsedNanos + 999_999L) / 1_000_000L).coerceAtLeast(1L)
    }
}

fun EndpointProbeResult.latencyMillisOrNull(): Long? = when (this) {
    is EndpointProbeResult.TcpReachable -> connectMillis
    is EndpointProbeResult.IcmpReachable -> elapsedMillis
    is EndpointProbeResult.DnsResolved, is EndpointProbeResult.Failed -> null
}

fun EndpointProbeResult.toUiText(): String = when (this) {
    is EndpointProbeResult.TcpReachable -> "Порт сервера: TCP ${connectMillis} мс · DNS ${dnsMillis} мс · $resolvedAddress (авторизация ещё не проверена)"
    is EndpointProbeResult.DnsResolved -> "Только DNS ${dnsMillis} мс · $resolvedAddress · UDP-порт и работа VPN не проверены"
    is EndpointProbeResult.IcmpReachable -> "ICMP/system ${elapsedMillis} мс · $resolvedAddress · Android fallback возможен"
    is EndpointProbeResult.Failed -> "Ошибка: $reason"
}
