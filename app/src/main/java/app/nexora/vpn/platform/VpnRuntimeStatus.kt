package app.tornex.vpn.platform

/**
 * Process-aware interpretation of persisted VPN service state.
 * SharedPreferences survive process death, but the TUN descriptor and native runtime do not.
 * A status from a different PID must never be shown as an active tunnel.
 */
data class VpnRuntimeDisplayState(
    val state: String,
    val message: String
)

object VpnRuntimeStatus {
    const val DISCONNECTED = "DISCONNECTED"
    const val STARTING = "STARTING"
    const val TUN_READY = "TUN_READY"
    const val FAILED = "FAILED"
    private const val LEGACY_CONNECTED = "CONNECTED"

    fun normalizeForProcess(
        persistedState: String?,
        persistedMessage: String?,
        persistedPid: Int,
        currentPid: Int
    ): VpnRuntimeDisplayState {
        val raw = persistedState.orEmpty()
        val canonical = when (raw) {
            LEGACY_CONNECTED, TUN_READY -> TUN_READY
            STARTING -> STARTING
            FAILED -> FAILED
            else -> DISCONNECTED
        }
        val wasActive = canonical == TUN_READY || canonical == STARTING
        if (wasActive && (persistedPid <= 0 || persistedPid != currentPid)) {
            return VpnRuntimeDisplayState(
                DISCONNECTED,
                "Предыдущий процесс приложения завершился; состояние VPN сброшено. Запустите подключение заново."
            )
        }
        return VpnRuntimeDisplayState(
            canonical,
            persistedMessage.orEmpty().take(240)
        )
    }
}
