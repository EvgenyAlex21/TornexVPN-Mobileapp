package app.tornex.vpn.platform

import org.junit.Assert.assertEquals
import org.junit.Test

class VpnRuntimeStatusTest {
    @Test fun activeTunStateSurvivesActivityRecreationInSameProcess() {
        val result = VpnRuntimeStatus.normalizeForProcess("TUN_READY", "TUN created", 1234, 1234)
        assertEquals(VpnRuntimeStatus.TUN_READY, result.state)
        assertEquals("TUN created", result.message)
    }

    @Test fun activeStateFromDeadProcessIsReset() {
        val result = VpnRuntimeStatus.normalizeForProcess("TUN_READY", "old state", 1234, 5678)
        assertEquals(VpnRuntimeStatus.DISCONNECTED, result.state)
        assertEquals(true, result.message.contains("завершился"))
    }

    @Test fun startupStateFromDeadProcessIsReset() {
        val result = VpnRuntimeStatus.normalizeForProcess("STARTING", "starting", 1234, 5678)
        assertEquals(VpnRuntimeStatus.DISCONNECTED, result.state)
    }

    @Test fun legacyConnectedStateIsOnlyTreatedAsTunReadyInSameProcess() {
        val current = VpnRuntimeStatus.normalizeForProcess("CONNECTED", "legacy", 7, 7)
        val stale = VpnRuntimeStatus.normalizeForProcess("CONNECTED", "legacy", 7, 8)
        assertEquals(VpnRuntimeStatus.TUN_READY, current.state)
        assertEquals(VpnRuntimeStatus.DISCONNECTED, stale.state)
    }

    @Test fun missingPidFailsClosed() {
        val result = VpnRuntimeStatus.normalizeForProcess("TUN_READY", "", -1, 5678)
        assertEquals(VpnRuntimeStatus.DISCONNECTED, result.state)
    }

    @Test fun pausedStateSurvivesProcessNormalization() {
        val sameProcess = VpnRuntimeStatus.normalizeForProcess("PAUSED", "paused", 7, 7)
        val restartedProcess = VpnRuntimeStatus.normalizeForProcess("PAUSED", "paused", 7, 8)
        assertEquals(VpnRuntimeStatus.PAUSED, sameProcess.state)
        assertEquals(VpnRuntimeStatus.PAUSED, restartedProcess.state)
    }

    @Test fun persistedMessageIsBounded() {
        val result = VpnRuntimeStatus.normalizeForProcess("FAILED", "x".repeat(500), 1, 2)
        assertEquals(VpnRuntimeStatus.FAILED, result.state)
        assertEquals(240, result.message.length)
    }
}
