package app.tornex.vpn.connection

/** Bounded exponential retry policy for unexpected native VPN shutdowns. */
object ReconnectPolicy {
    const val MAX_RETRIES = 5
    private val delaysMillis = longArrayOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L)

    /** retryNumber is one-based; values beyond MAX_RETRIES are rejected. */
    fun delayMillis(retryNumber: Int): Long {
        require(retryNumber in 1..MAX_RETRIES) { "Номер повтора вне допустимого диапазона" }
        return delaysMillis[retryNumber - 1]
    }

    fun shouldRetry(retriesScheduled: Int, enabled: Boolean, userRequestedStop: Boolean): Boolean =
        enabled && !userRequestedStop && retriesScheduled < MAX_RETRIES
}
