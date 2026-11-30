package app.tornex.vpn.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconnectPolicyTest {
    @Test
    fun retriesUseBoundedExponentialBackoff() {
        assertEquals(1_000L, ReconnectPolicy.delayMillis(1))
        assertEquals(2_000L, ReconnectPolicy.delayMillis(2))
        assertEquals(4_000L, ReconnectPolicy.delayMillis(3))
        assertEquals(8_000L, ReconnectPolicy.delayMillis(4))
        assertEquals(16_000L, ReconnectPolicy.delayMillis(5))
    }

    @Test(expected = IllegalArgumentException::class)
    fun retryOutsideBoundIsRejected() {
        ReconnectPolicy.delayMillis(6)
    }

    @Test
    fun stopOrDisabledPreferencePreventsRetry() {
        assertTrue(ReconnectPolicy.shouldRetry(0, enabled = true, userRequestedStop = false))
        assertFalse(ReconnectPolicy.shouldRetry(0, enabled = false, userRequestedStop = false))
        assertFalse(ReconnectPolicy.shouldRetry(0, enabled = true, userRequestedStop = true))
        assertFalse(ReconnectPolicy.shouldRetry(5, enabled = true, userRequestedStop = false))
    }
}
