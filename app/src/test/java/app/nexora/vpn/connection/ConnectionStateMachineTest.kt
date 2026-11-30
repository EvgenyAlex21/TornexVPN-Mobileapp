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
        assertFalse(machine.beginStop().let { it != null })
    }

    @Test fun connectedRequiresNativeConfirmation() {
        val machine = ConnectionStateMachine()
        val id = machine.beginAttempt()!!
        machine.onPermissionResult(id, true)
        assertTrue(machine.onNativeStarted(id, false))
        assertEquals(ConnectionPhase.FAILED, machine.status.phase)
    }

    @Test fun nativeStartMovesToConnectedOnlyAfterConfirmation() {
        val machine = ConnectionStateMachine()
        val id = machine.beginAttempt()!!
        machine.onPermissionResult(id, true)
        assertTrue(machine.onNativeStarted(id, true))
        assertEquals(ConnectionPhase.CONNECTED, machine.status.phase)
    }

    @Test fun duplicateStartIsRejected() {
        val machine = ConnectionStateMachine()
        assertNotNull(machine.beginAttempt())
        assertNull(machine.beginAttempt())
    }

    @Test fun staleCallbacksCannotChangeCurrentAttempt() {
        val machine = ConnectionStateMachine()
        val oldId = machine.beginAttempt()!!
        machine.onPermissionResult(oldId, false)
        machine.resetAfterFailure()
        val newId = machine.beginAttempt()!!
        assertFalse(machine.onPermissionResult(oldId, true))
        assertEquals(newId, machine.status.attemptId)
        assertEquals(ConnectionPhase.AWAITING_PERMISSION, machine.status.phase)
    }

    @Test fun stopHasAnExplicitStoppingPhase() {
        val machine = ConnectionStateMachine()
        val id = machine.beginAttempt()!!
        machine.onPermissionResult(id, true)
        machine.onNativeStarted(id, true)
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
