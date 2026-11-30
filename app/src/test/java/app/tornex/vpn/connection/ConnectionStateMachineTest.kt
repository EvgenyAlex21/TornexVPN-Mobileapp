package app.tornex.vpn.connection

import org.junit.Assert.*
import org.junit.Test

class ConnectionStateMachineTest {
    @Test fun beginsInDisconnectedState() {
        assertEquals(ConnectionPhase.DISCONNECTED, ConnectionStateMachine().status.phase)
    }

    @Test fun requiresPermissionBeforeStarting() {
        val machine = ConnectionStateMachine()
        val id = machine.beginAttempt()!!
        assertEquals(ConnectionPhase.AWAITING_PERMISSION, machine.status.phase)
        assertTrue(machine.onPermissionResult(id, true))
        assertEquals(ConnectionPhase.STARTING, machine.status.phase)
    }

    @Test fun deniedPermissionFailsClosed() {
        val machine = ConnectionStateMachine()
        val id = machine.beginAttempt()!!
        assertTrue(machine.onPermissionResult(id, false))
        assertEquals(ConnectionPhase.FAILED, machine.status.phase)
        assertNull(machine.beginStop())
    }

    @Test fun tunReadyRequiresNativeConfirmation() {
        val machine = ConnectionStateMachine()
        val id = machine.beginAttempt()!!
        machine.onPermissionResult(id, true)
        assertTrue(machine.onNativeTunReady(id, false))
        assertEquals(ConnectionPhase.FAILED, machine.status.phase)
    }

    @Test fun nativeTunMovesToReadyOnlyAfterConfirmation() {
        val machine = ConnectionStateMachine()
        val id = machine.beginAttempt()!!
        machine.onPermissionResult(id, true)
        assertTrue(machine.onNativeTunReady(id, true))
        assertEquals(ConnectionPhase.TUN_READY, machine.status.phase)
    }

    @Test fun duplicateStartIsRejected() {
        val machine = ConnectionStateMachine()
        assertNotNull(machine.beginAttempt())
        assertNull(machine.beginAttempt())
    }

    @Test fun failedAttemptCanBeRetriedWithANewId() {
        val machine = ConnectionStateMachine()
        val firstId = machine.beginAttempt()!!
        machine.onPermissionResult(firstId, false)
        val retryId = machine.beginAttempt()!!
        assertTrue(retryId > firstId)
        assertEquals(ConnectionPhase.AWAITING_PERMISSION, machine.status.phase)
        assertEquals(retryId, machine.status.attemptId)
    }

    @Test fun staleCallbacksCannotChangeCurrentAttempt() {
        val machine = ConnectionStateMachine()
        val oldId = machine.beginAttempt()!!
        machine.onPermissionResult(oldId, false)
        assertTrue(machine.resetAfterFailure())
        val newId = machine.beginAttempt()!!
        assertFalse(machine.onPermissionResult(oldId, true))
        assertEquals(newId, machine.status.attemptId)
        assertEquals(ConnectionPhase.AWAITING_PERMISSION, machine.status.phase)
    }

    @Test fun stopHasAnExplicitStoppingPhase() {
        val machine = ConnectionStateMachine()
        val id = machine.beginAttempt()!!
        machine.onPermissionResult(id, true)
        machine.onNativeTunReady(id, true)
        assertEquals(id, machine.beginStop())
        assertEquals(ConnectionPhase.STOPPING, machine.status.phase)
        assertTrue(machine.onNativeStopped(id))
        assertEquals(ConnectionPhase.DISCONNECTED, machine.status.phase)
    }

    @Test fun failureMessageIsBounded() {
        val machine = ConnectionStateMachine()
        val id = machine.beginAttempt()!!
        machine.onPermissionResult(id, true)
        assertTrue(machine.onFailure(id, "x".repeat(500)))
        assertEquals(240, machine.status.detail!!.length)
    }
}
