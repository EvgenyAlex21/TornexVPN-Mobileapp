package app.tornex.vpn.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.Inet4Address
import java.net.Inet6Address

class IpLiteralParserTest {
    @Test fun parsesIpv4WithoutNameResolution() {
        val address = IpLiteralParser.parse("1.1.1.1")
        assertTrue(address is Inet4Address)
        assertArrayEquals(byteArrayOf(1, 1, 1, 1), address.address)
    }

    @Test fun parsesIpv6Literal() {
        val address = IpLiteralParser.parse("2606:4700:4700::1111")
        assertTrue(address is Inet6Address)
        assertEquals(16, address.address.size)
    }

    @Test fun preservesIpv4MappedIpv6AsIpv6() {
        val address = IpLiteralParser.parse("::ffff:192.0.2.1")
        assertTrue(address is Inet6Address)
        assertArrayEquals(
            byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, -1, -1, -64, 0, 2, 1),
            address.address
        )
    }

    @Test fun parsesIpv4EmbeddedInIpv6() {
        val address = IpLiteralParser.parse("2001:db8::192.0.2.1")
        assertTrue(address is Inet6Address)
        assertEquals(16, address.address.size)
        assertEquals(0xc000, ((address.address[12].toInt() and 0xff) shl 8) or
            (address.address[13].toInt() and 0xff))
    }

    @Test fun rejectsHostnamesAndMalformedAddresses() {
        listOf(
            "example.com", "256.0.0.1", "1.1.1", "1.1.1.1/24", "010.1.1.1", "[::1]",
            "1:::2", "2001:db8::gggg", "1:2:3:4:5:6:7:8:9", "1:2:3:4:5:6:7"
        ).forEach { input ->
            try {
                IpLiteralParser.parse(input)
                fail("Expected rejection for $input")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }
}
