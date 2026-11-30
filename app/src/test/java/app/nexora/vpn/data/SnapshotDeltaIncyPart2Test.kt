package app.tornex.vpn.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SnapshotDeltaIncyPart2Test {
    @Test
    fun rebaseKeepsNewHomePreferencesWhenEdited() {
        val base = AppSnapshot()
        val edited = base.copy(settings = base.settings.copy(
            showMemoryMonitor = true,
            keepScreenOnWhileConnected = true
        ))
        val latest = base.copy(settings = base.settings.copy(themeMode = "green"))

        val merged = SnapshotDelta.rebase(base, edited, latest)

        assertEquals(true, merged.settings.showMemoryMonitor)
        assertEquals(true, merged.settings.keepScreenOnWhileConnected)
        assertEquals("green", merged.settings.themeMode)
    }

    @Test
    fun rebaseDoesNotLoseConcurrentHomePreferencesWhenUiEditsOtherField() {
        val base = AppSnapshot()
        val edited = base.copy(settings = base.settings.copy(themeMode = "dendi"))
        val latest = base.copy(settings = base.settings.copy(
            showMemoryMonitor = true,
            keepScreenOnWhileConnected = true
        ))

        val merged = SnapshotDelta.rebase(base, edited, latest)

        assertEquals("dendi", merged.settings.themeMode)
        assertEquals(true, merged.settings.showMemoryMonitor)
        assertEquals(true, merged.settings.keepScreenOnWhileConnected)
    }
}
