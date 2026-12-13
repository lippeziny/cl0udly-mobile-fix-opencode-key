package app.ocmobile.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeAccountKeyTest {
    @Test fun acceptsOldAndChangedKeyFormats() {
        assertTrue(isOpenCodeApiKey("sk-abcdefghijklmnopqrstuvwxyz123456"))
        assertTrue(isOpenCodeApiKey("opencode_live_abcdefghijklmnopqrstuvwxyz"))
        assertTrue(isOpenCodeApiKey("oc_live/abcdefghijklmnopqrstuvwxyz+="))
    }

    @Test fun trimsButRejectsShortOrWhitespaceContainingValues() {
        assertTrue(isOpenCodeApiKey("  oc_live_abcdefghijklmnopqrstuvwxyz  "))
        assertFalse(isOpenCodeApiKey("short"))
        assertFalse(isOpenCodeApiKey("opencode key with spaces"))
        assertFalse(isOpenCodeApiKey("!@#$%^&*()_+-=abcdefghijklmnop"))
    }
}
