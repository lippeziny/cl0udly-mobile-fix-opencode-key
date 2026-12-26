package app.ocmobile.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import app.ocmobile.Graph
import app.ocmobile.api.EventHub
import app.ocmobile.api.OpenCodeApi
import app.ocmobile.data.Catalog
import app.ocmobile.data.ChatHub
import app.ocmobile.data.ChessGame
import app.ocmobile.data.Devices
import app.ocmobile.data.Prefs
import app.ocmobile.data.UsageTracker
import app.ocmobile.runtime.RuntimeController
import app.ocmobile.runtime.RuntimePaths
import app.ocmobile.ui.screens.ChessScreen
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.OcTheme
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Chess on a phone held upright and on a tablet on its side: the board is no taller than the room left
 * under the two player strips and over the buttons, so the whole game stays on the screen.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class ChessLayoutTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun wire() {
        val a = compose.activity.application
        Graph.app = a
        a.applicationInfo.nativeLibraryDir = a.filesDir.absolutePath
        Graph.prefs = Prefs(a).apply { colorMode = "dark"; modelId = "deepseek-v4.1-flash"; providerId = "opencode" }
        Graph.paths = RuntimePaths(a)
        Graph.devices = Devices(Graph.prefs)
        Graph.api = OpenCodeApi(Graph.prefs)
        Graph.runtime = RuntimeController(a, Graph.paths, Graph.prefs, Graph.api)
        Graph.events = EventHub(Graph.api, Graph.runtime)
        Graph.chats = ChatHub(Graph.api, Graph.events, Graph.prefs)
        Graph.catalog = Catalog(Graph.api, Graph.prefs, Graph.events)
        Graph.usage = UsageTracker(a, Graph.api, Graph.prefs, Graph.events)
        ChessGame.load()
        ChessGame.talkOn(false)
        ChessGame.newGame(false, "engine", 3)
    }

    private fun shot(name: String, fontScale: Float = 1f) {
        wire()
        compose.setContent {
            OcTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    // the same frame the app puts every screen in: at most 720 dp wide, centered
                    Box(Modifier.fillMaxSize().background(Oc.c.bg), contentAlignment = Alignment.TopCenter) {
                        Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) { ChessScreen() }
                    }
                }
            }
        }
        compose.waitForIdle()
        val dir = File("build/shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        val root = compose.onRoot().getUnclippedBoundsInRoot()
        for (label in listOf("New game", "Undo", "Resign", "Quiet", "History")) {
            val text = compose.onNodeWithText(label).getUnclippedBoundsInRoot()
            val button = compose.onNodeWithTag("chess-control:$label").getUnclippedBoundsInRoot()
            assertTrue("$label is squeezed to ${text.bottom - text.top}", text.bottom - text.top > 10.dp)
            assertTrue("$label button is clipped to ${button.bottom - button.top}", button.bottom > button.top + 40.dp)
            assertTrue("$label is cut by its button: $text not inside $button", text.top >= button.top && text.bottom <= button.bottom && text.left >= button.left && text.right <= button.right)
            assertTrue("$label ends at ${button.bottom} below the screen ${root.bottom}", button.bottom <= root.bottom)
        }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun portrait() = shot("chess-portrait")

    @Test @Config(qualifiers = "w1280dp-h800dp-mdpi")
    fun tabletLandscape() = shot("chess-tablet-landscape")

    @Test @Config(qualifiers = "w800dp-h600dp-land-mdpi")
    fun smallLandscape() = shot("chess-small-landscape")

    /** Large system text on a tablet on its side: the buttons keep their full height and labels. */
    @Test @Config(qualifiers = "w1280dp-h800dp-mdpi")
    fun tabletLandscapeLargeText() = shot("chess-tablet-landscape-large-text", fontScale = 1.35f)

    /** The end-of-game page in landscape with the room's top bar and the phone's bottom bar over it. */
    @Test @Config(qualifiers = "w960dp-h600dp-land-mdpi")
    fun resultLandscape() {
        wire()
        ChessGame.talkOn(true)
        ChessGame.newGame(false, "engine", 3)
        compose.setContent {
            OcTheme {
                Box(Modifier.fillMaxSize().background(Oc.c.bg), contentAlignment = Alignment.TopCenter) {
                    Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                        Spacer(Modifier.fillMaxWidth().height(56.dp))
                        Box(Modifier.weight(1f).fillMaxWidth()) { ChessScreen() }
                        Spacer(Modifier.fillMaxWidth().height(48.dp))
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.activity.runOnUiThread { ChessGame.resign() }
        compose.waitForIdle()
        val dir = File("build/shots").apply { mkdirs() }
        File(dir, "chess-result-landscape.png").outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        val root = compose.onRoot().getUnclippedBoundsInRoot()
        for (label in listOf("Rematch", "Look at the board")) {
            val button = compose.onNodeWithText(label).getUnclippedBoundsInRoot()
            assertTrue("$label is squeezed to ${button.bottom - button.top}", button.bottom - button.top > 10.dp)
            assertTrue("$label ends at ${button.bottom} below the screen ${root.bottom}", button.bottom <= root.bottom)
        }
    }
}
