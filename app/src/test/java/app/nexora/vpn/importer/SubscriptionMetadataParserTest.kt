package app.tornex.vpn.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubscriptionMetadataParserTest {
    @Test
    fun parsesCommonUsageHeader() {
        val parsed = SubscriptionMetadataParser.parseUsage(
            "upload=1024; download=2048; total=8192; expire=1893456000",
            fetchedAtMillis = 1234L
        )
        assertEquals(1024L, parsed?.uploadBytes)
        assertEquals(2048L, parsed?.downloadBytes)
        assertEquals(8192L, parsed?.totalBytes)
        assertEquals(1893456000L, parsed?.expiresAtEpochSeconds)
        assertEquals(1234L, parsed?.fetchedAtMillis)
    }

    @Test
    fun ignoresMalformedAndNegativeHeaderValues() {
        val parsed = SubscriptionMetadataParser.parseUsage("upload=-1;download=nope;total=bad")
        assertNull(parsed)
    }

    @Test
    fun onlyAcceptsSafeHttpsWebPageUrls() {
        assertEquals("https://provider.example/profile", SubscriptionMetadataParser.parseWebPageUrl("https://provider.example/profile"))
        assertNull(SubscriptionMetadataParser.parseWebPageUrl("http://provider.example/profile"))
        assertNull(SubscriptionMetadataParser.parseWebPageUrl("https://user:pass@provider.example/profile"))
    }
}
