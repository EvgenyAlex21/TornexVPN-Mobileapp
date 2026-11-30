package app.tornex.vpn.connection

/**
 * Platform-independent connection lifecycle gate.
 * CONNECTED can only be published after the native engine explicitly confirms startup.
 * Attempt IDs make late callbacks from an old start/stop operation harmless.
 */
enum class ConnectionPhase {
    DISCONNECTED,
    AWAITING_PERMISSION,
    STARTING,
    CONNECTED,
    STOPPING,
    FAILED
}

data class ConnectionStatus(
    val attemptId: Long,
    val phase: ConnectionPhase,
    val detail: String? = null
)

class ConnectionStateMachine {
    private var nextAttemptId = 1L
    @Volatile
    private var current = ConnectionStatus(0L, ConnectionPhase.DISCONNECTED)

    val status: ConnectionStatus
        @Synchronized get() = current

    @Synchronized
    fun beginAttempt(): Long? {
        if (current.phase !in setOf(ConnectionPhase.DISCONNECTED, ConnectionPhase.FAILED)) return null
        val id = nextAttemptId++
        current = ConnectionStatus(id, ConnectionPhase.AWAITING_PERMISSION)
        return id
    }

    @Synchronized
    fun onPermissionResult(attemptId: Long, granted: Boolean): Boolean {
        if (!isCurrent(attemptId, ConnectionPhase.AWAITING_PERMISSION)) return false
        current = if (granted) {
            ConnectionStatus(attemptId, ConnectionPhase.STARTING)
        } else {
            ConnectionStatus(attemptId, ConnectionPhase.FAILED, "Пользователь не предоставил разрешение VPN")
        }
        return true
    }

    /** The caller must pass true only from the native engine's successful start callback. */
    @Synchronized
    fun onNativeStarted(attemptId: Long, nativeStartConfirmed: Boolean): Boolean {
        if (!isCurrent(attemptId, ConnectionPhase.STARTING)) return false
        current = if (nativeStartConfirmed) {
            ConnectionStatus(attemptId, ConnectionPhase.CONNECTED)
        } else {
            ConnectionStatus(attemptId, ConnectionPhase.FAILED, "Ядро не подтвердило запуск VPN-туннеля")
        }
        return true
    }

    @Synchronized
    fun beginStop(): Long? {
        if (current.phase !in setOf(ConnectionPhase.STARTING, ConnectionPhase.CONNECTED)) return null
        current = current.copy(phase = ConnectionPhase.STOPPING, detail = null)
        return current.attemptId
    }

    @Synchronized
    fun onNativeStopped(attemptId: Long): Boolean {
        if (!isCurrent(attemptId, ConnectionPhase.STOPPING)) return false
        current = ConnectionStatus(attemptId, ConnectionPhase.DISCONNECTED)
        return true
    }

    @Synchronized
    fun onFailure(attemptId: Long, safeMessage: String): Boolean {
        if (attemptId != current.attemptId || current.phase in setOf(ConnectionPhase.DISCONNECTED, ConnectionPhase.FAILED)) {
            return false
        }
        current = ConnectionStatus(attemptId, ConnectionPhase.FAILED, safeMessage.take(240))
        return true
    }

    @Synchronized
    fun resetAfterFailure(): Boolean {
        if (current.phase != ConnectionPhase.FAILED) return false
        current = ConnectionStatus(current.attemptId, ConnectionPhase.DISCONNECTED)
        return true
    }

    private fun isCurrent(attemptId: Long, expected: ConnectionPhase): Boolean =
        current.attemptId == attemptId && current.phase == expected
}
