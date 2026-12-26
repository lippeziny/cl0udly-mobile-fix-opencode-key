package app.ocmobile

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.ocmobile.data.AppControl
import app.ocmobile.data.Devices
import app.ocmobile.data.I18n
import app.ocmobile.data.PhoneBridge
import app.ocmobile.data.Prefs
import app.ocmobile.runtime.RuntimePaths
import app.ocmobile.ui.screens.spots
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The app's settings in the agent's hands: what it finds, what it may change, what waits for the user's yes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AppControlTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Before fun wire() {
        Graph.app = compose.activity.application.also { it.applicationInfo.nativeLibraryDir = it.filesDir.absolutePath }
        Graph.prefs = Prefs(Graph.app).apply { language = "ru" }
        Graph.paths = RuntimePaths(Graph.app)
        Graph.devices = Devices(Graph.prefs)
        I18n.lang = "ru"
    }
    @After fun back() { I18n.lang = "system" }

    private val never: suspend (String, String) -> Boolean = { _, _ -> error("asked for a harmless change") }
    private fun change(k: String, v: String, ask: suspend (String, String) -> Boolean = never) = runBlocking { AppControl.change(k, v, ask) }

    @Test fun everySettingHasItsPlaceAndAValueItKnows() {
        assertEquals(AppControl.settings.size, AppControl.settings.map { it.id }.toSet().size)
        AppControl.settings.forEach { s ->
            assertTrue(s.id + ": " + s.place, spots.any { it.title == s.place })
            assertTrue(s.id + " = " + s.get(), s.values.any { it.first == s.get() })
        }
    }

    @Test fun findsByIdAndByNameInEitherLanguage() {
        assertEquals("text_size", AppControl.setting("Text size")?.id)
        assertEquals("text_size", AppControl.setting(I18n.t("Text size"))?.id)
        assertEquals("Storage", AppControl.place("storage"))
        assertEquals(null, AppControl.setting("server_password"))
    }

    @Test fun changesWhatWasAsked() {
        change("text_size", "Large"); assertEquals("large", Graph.prefs.textSize)
        change("amoled", "true"); assertTrue(Graph.prefs.amoled)
        change("reply_font", "serif"); change("reply_font", "default"); assertEquals("", Graph.prefs.replyFont)
        assertTrue(change("amoled", "on").startsWith("It is already"))
        assertTrue(runCatching { change("text_size", "purple") }.isFailure)
    }

    @Test fun looseningTheGuardNeedsAYes() {
        Graph.prefs.permissionMode = "ask"
        var asked = 0
        assertTrue(runCatching { change("permissions", "auto") { _, _ -> asked++; false } }.isFailure)
        assertEquals("ask", Graph.prefs.permissionMode); assertEquals(1, asked)
        change("permissions", "auto") { _, _ -> true }; assertEquals("auto", Graph.prefs.permissionMode)
        // back to stricter needs no question
        change("permissions", "ask"); assertEquals("ask", Graph.prefs.permissionMode)
    }

    @Test fun theListHasNoSecrets() {
        val all = AppControl.describe("")
        assertFalse(Graph.prefs.serverPassword in all); assertFalse(PhoneBridge.token in all)
        assertTrue("text_size" in AppControl.describe("размер текста")); assertFalse("vibration |" in AppControl.describe("размер текста"))
        assertNotNull(PhoneBridge.enabledTools().firstOrNull { it.name == AppControl.CHANGE })
    }
}
