package app.tornex.vpn.diagnostics

import app.tornex.vpn.data.NodeProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class EndpointProbeTest {
    private val address = InetAddress.getByName("203.0.113.10")

    @Test
    fun tcpProfileMeasuresDnsAndConnectWithoutRealNetwork() {
        var calls = 0
        var tick = 0L
        val result = EndpointProbe.probe(
            profile = node(protocol = "VLESS"),
            resolver = HostResolver { calls++; listOf(address) },
            connector = TcpConnector { actualAddress, port, timeout ->
                assertEquals(address, actualAddress)
                assertEquals(443, port)
                assertEquals(3_500, timeout)
            },
            clock = MonotonicClock { tick.also { tick += 12_000_000L } }
        )

        assertEquals(1, calls)
        assertTrue(result is EndpointProbeResult.TcpReachable)
        result as EndpointProbeResult.TcpReachable
        assertEquals(12L, result.dnsMillis)
        assertEquals(12L, result.connectMillis)
        assertEquals(12L, result.latencyMillisOrNull())
    }

    @Test
    fun udpProfileOnlyResolvesDnsAndNeverAttemptsTcp() {
        var tcpCalled = false
        val result = EndpointProbe.probe(
            profile = node(protocol = "Hysteria2"),
            resolver = HostResolver { listOf(address) },
            connector = TcpConnector { _, _, _ -> tcpCalled = true }
        )

        assertTrue(result is EndpointProbeResult.DnsResolved)
        assertEquals(null, result.latencyMillisOrNull())
        assertFalse(tcpCalled)
    }

    @Test
    fun unknownHostReturnsSafeDnsError() {
        val result = EndpointProbe.probe(
            profile = node(),
            resolver = HostResolver { throw UnknownHostException("private input must not leak") }
        )
        assertEquals("Не удалось разрешить DNS-имя сервера", (result as EndpointProbeResult.Failed).reason)
    }

    @Test
    fun socketTimeoutIsReportedAsTimeout() {
        val result = EndpointProbe.probe(
            profile = node(),
            resolver = HostResolver { listOf(address) },
            connector = TcpConnector { _, _, _ -> throw SocketTimeoutException() }
        )
        assertEquals("Тайм-аут TCP-подключения к серверу", (result as EndpointProbeResult.Failed).reason)
    }

    @Test
    fun successfulSubMillisecondTcpProbeIsRoundedUpToOneMs() {
        var tick = 0L
        val result = EndpointProbe.probe(
            profile = node(),
            resolver = HostResolver { listOf(address) },
            connector = TcpConnector { _, _, _ -> },
            clock = MonotonicClock { tick.also { tick += 100_000L } }
        ) as EndpointProbeResult.TcpReachable

        assertEquals(1L, result.dnsMillis)
        assertEquals(1L, result.connectMillis)
    }

    @Test
    fun invalidPortIsRejectedBeforeDns() {
        var resolved = false
        val result = EndpointProbe.probe(
            profile = node(port = 70_000),
            resolver = HostResolver { resolved = true; listOf(address) }
        )
        assertEquals("Некорректный порт сервера", (result as EndpointProbeResult.Failed).reason)
        assertFalse(resolved)
    }

    private fun node(protocol: String = "VLESS", port: Int = 443) = NodeProfile(
        name = "test",
        protocol = protocol,
        host = "example.invalid",
        port = port,
        rawConfig = "redacted"
    )
}
