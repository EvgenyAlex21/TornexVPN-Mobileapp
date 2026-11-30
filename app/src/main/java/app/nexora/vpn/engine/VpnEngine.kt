package app.Tornex.vpn.engine

import app.Tornex.vpn.data.NodeProfile
import kotlinx.coroutines.flow.StateFlow

/**
 * Boundary between the application and a native VPN implementation.
 * Implementations must publish CONNECTED only after the native tunnel is live.
 */
interface VpnEngine {
    val state: StateFlow<TunnelState>
    suspend fun connect(profile: NodeProfile)
    suspend fun disconnect()
}

sealed interface TunnelState {
    data object Disconnected : TunnelState
    data object Starting : TunnelState
    data object Connected : TunnelState
    data object Reconnecting : TunnelState
    data class Failed(val userMessage: String) : TunnelState
}

/** Explicit fail-closed adapter used until sing-box/libbox is integrated. */
class MissingVpnEngine : VpnEngine {
    private val mutableState = kotlinx.coroutines.flow.MutableStateFlow<TunnelState>(
        TunnelState.Failed("VPN-ядро не встроено в эту сборку")
    )
    override val state: StateFlow<TunnelState> = mutableState

    override suspend fun connect(profile: NodeProfile) {
        mutableState.value = TunnelState.Failed(
            "Невозможно подключиться: требуется интеграция sing-box/libbox и Android VpnService"
        )
        throw IllegalStateException("VPN engine is not available in this build")
    }

    override suspend fun disconnect() {
        mutableState.value = TunnelState.Disconnected
    }
}
