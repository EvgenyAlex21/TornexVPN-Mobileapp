package app.tornex.vpn.engine

import org.junit.Assert.*
import org.junit.Test

class LibboxConfigValidatorTest {
    @Test fun passesConfigToNativeCheckerAndReturnsByteCount() {
        var received: String? = null
        val result = LibboxConfigValidator.validateUsing("{\"route\":{}}") { received = it }
        assertEquals("{\"route\":{}}", received)
        assertTrue(result.coreVersion.isNotBlank())
        assertEquals(12, result.configBytes)
    }

    @Test fun rejectsEmptyConfigBeforeCallingCore() {
        var called = false
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            LibboxConfigValidator.validateUsing("") { called = true }
        }
        assertFalse(called)
        assertTrue(error.message.orEmpty().contains("пуст"))
    }

    @Test fun rejectsOversizedConfigBeforeCallingCore() {
        var called = false
        val config = "x".repeat(LibboxConfigValidator.MAX_CONFIG_BYTES + 1)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            LibboxConfigValidator.validateUsing(config) { called = true }
        }
        assertFalse(called)
    }

    @Test fun propagatesNativeValidationFailure() {
        val error = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            LibboxConfigValidator.validateUsing("{}") { throw IllegalArgumentException("invalid config") }
        }
        assertEquals("invalid config", error.message)
    }
}
