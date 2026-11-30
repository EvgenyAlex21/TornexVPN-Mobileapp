package app.tornex.vpn.connection

/**
 * Platform-independent gate for the Android VPN lifecycle.
 * TUN_READY means only that Android supplied a TUN descriptor; it is not proof
 * of remote authentication or successful packet forwarding.
 */
enum class ConnectionPhase {
    DISCONNECTED,
    AWAITING_PERMISSION,
    STARTING,
    TUN_READY,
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

    /** Starts a new attempt only from an idle or explicitly reset failure state. */
    @Synchronized
    fun beginAttempt(): Long? {
        if (current.phase != ConnectionPhase.DISCONNECTED && current.phase != ConnectionPhase.FAILED) {
            return null
        }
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
            ConnectionStatus(attemptId, ConnectionPhase.FAILED, "Разрешение VPN не предоставлено")
        }
        return true
    }

    /** Marks readiness only after the native/platform layer confirms a live TUN descriptor. */
    @Synchronized
    fun onNativeTunReady(attemptId: Long, tunEstablished: Boolean): Boolean {
        if (!isCurrent(attemptId, ConnectionPhase.STARTING)) return false
        current = if (tunEstablished) {
            ConnectionStatus(attemptId, ConnectionPhase.TUN_READY)
        } else {
            ConnectionStatus(attemptId, ConnectionPhase.FAILED, "Ядро не создало системный VPN-туннель")
        }
        return true
    }

    @Synchronized
    fun beginStop(): Long? {
        if (current.phase != ConnectionPhase.STARTING && current.phase != ConnectionPhase.TUN_READY) {
            return null
        }
        current = ConnectionStatus(current.attemptId, ConnectionPhase.STOPPING)
        return current.attemptId
    }

    @Synchronized
    fun onNativeStopped(attemptId: Long): Boolean {
        if (!isCurrent(attemptId, ConnectionPhase.STOPPING)) return false
        current = ConnectionStatus(attemptId, ConnectionPhase.DISCONNECTED)
        return true
    }

    @Synchronized
    fun onFailure(attemptId: Long, message: String): Boolean {
        if (current.attemptId != attemptId || current.phase == ConnectionPhase.DISCONNECTED || current.phase == ConnectionPhase.FAILED) {
            return false
        }
        current = ConnectionStatus(attemptId, ConnectionPhase.FAILED, message.take(240))
        return true
    }

    @Synchronized
    fun resetAfterFailure(): Boolean {
        if (current.phase != ConnectionPhase.FAILED) return false
        current = ConnectionStatus(current.attemptId, ConnectionPhase.DISCONNECTED)
        return true
    }

    private fun isCurrent(attemptId: Long, phase: ConnectionPhase): Boolean =
        current.attemptId == attemptId && current.phase == phase
}
