package app.ocmobile.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class EnterKeyModeTest {

    private data class Case(
        val hasPhysicalKeyboard: Boolean,
        val shiftPressed: Boolean,
        val expected: Boolean,
    )

    @Test
    fun enterShouldSend_always_sendsUnlessShiftPressed() {
        val cases = listOf(
            Case(hasPhysicalKeyboard = false, shiftPressed = false, expected = true),
            Case(hasPhysicalKeyboard = false, shiftPressed = true, expected = false),
            Case(hasPhysicalKeyboard = true, shiftPressed = false, expected = true),
            Case(hasPhysicalKeyboard = true, shiftPressed = true, expected = false),
        )
        for (case in cases) {
            assertEquals(
                "Always physical=${case.hasPhysicalKeyboard} shift=${case.shiftPressed}",
                case.expected,
                enterShouldSend(EnterKeyMode.Always, case.hasPhysicalKeyboard, case.shiftPressed),
            )
        }
    }

    @Test
    fun enterShouldSend_physical_sendsOnlyWithPhysicalKeyboardUnlessShiftPressed() {
        val cases = listOf(
            Case(hasPhysicalKeyboard = true, shiftPressed = false, expected = true),
            Case(hasPhysicalKeyboard = true, shiftPressed = true, expected = false),
            Case(hasPhysicalKeyboard = false, shiftPressed = false, expected = false),
            Case(hasPhysicalKeyboard = false, shiftPressed = true, expected = false),
        )
        for (case in cases) {
            assertEquals(
                "Physical physical=${case.hasPhysicalKeyboard} shift=${case.shiftPressed}",
                case.expected,
                enterShouldSend(EnterKeyMode.Physical, case.hasPhysicalKeyboard, case.shiftPressed),
            )
        }
    }

    @Test
    fun enterShouldSend_never_neverSends() {
        val cases = listOf(
            Case(hasPhysicalKeyboard = true, shiftPressed = false, expected = false),
            Case(hasPhysicalKeyboard = true, shiftPressed = true, expected = false),
            Case(hasPhysicalKeyboard = false, shiftPressed = false, expected = false),
            Case(hasPhysicalKeyboard = false, shiftPressed = true, expected = false),
        )
        for (case in cases) {
            assertEquals(
                "Never physical=${case.hasPhysicalKeyboard} shift=${case.shiftPressed}",
                case.expected,
                enterShouldSend(EnterKeyMode.Never, case.hasPhysicalKeyboard, case.shiftPressed),
            )
        }
    }

    @Test
    fun enterKeyModeFromPref_mapsKnownValuesAndDefaultsToPhysical() {
        assertEquals(EnterKeyMode.Physical, enterKeyModeFromPref("physical"))
        assertEquals(EnterKeyMode.Always, enterKeyModeFromPref("always"))
        assertEquals(EnterKeyMode.Never, enterKeyModeFromPref("never"))
        assertEquals(EnterKeyMode.Physical, enterKeyModeFromPref(null))
        assertEquals(EnterKeyMode.Physical, enterKeyModeFromPref(""))
        assertEquals(EnterKeyMode.Physical, enterKeyModeFromPref("garbage"))
        assertEquals(EnterKeyMode.Physical, enterKeyModeFromPref("ALWAYS"))
    }

    @Test
    fun prefValue_roundTripsAndUsesExactStrings() {
        assertEquals("physical", EnterKeyMode.Physical.prefValue())
        assertEquals("always", EnterKeyMode.Always.prefValue())
        assertEquals("never", EnterKeyMode.Never.prefValue())

        for (mode in EnterKeyMode.entries) {
            assertEquals(mode, enterKeyModeFromPref(mode.prefValue()))
        }
    }
}
