package app.ocmobile.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import app.ocmobile.Graph
import app.ocmobile.api.EventHub
import app.ocmobile.api.OpenCodeApi
import app.ocmobile.data.Catalog
import app.ocmobile.data.ChatHub
import app.ocmobile.data.Devices
import app.ocmobile.data.Prefs
import app.ocmobile.data.UsageTracker
import app.ocmobile.runtime.RuntimeController
import app.ocmobile.runtime.RuntimePaths
import app.ocmobile.ui.screens.Pong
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

/** Ping-pong on a tablet on its side: it takes the room it gets, so its scores, levels and ball stay on screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class MascotGamesLayoutTest {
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
    }

    private fun pong(name: String) {
        wire()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            OcTheme {
                Box(Modifier.fillMaxSize().background(Oc.c.bg), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) { Pong() }
                }
            }
        }
        compose.mainClock.advanceTimeBy(300)
        val dir = File("build/shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        val root = compose.onRoot().getUnclippedBoundsInRoot()
        for (label in listOf("Easy", "Normal", "Hard", "rally 0")) {
            val node = compose.onNodeWithText(label).getUnclippedBoundsInRoot()
            assertTrue("$label is squeezed to ${node.bottom - node.top}", node.bottom - node.top > 5.dp)
            assertTrue("$label ends at ${node.bottom} below the screen ${root.bottom}", node.bottom <= root.bottom)
        }
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-mdpi")
    fun tabletLandscape() = pong("pong-tablet-landscape")

    @Test @Config(qualifiers = "w800dp-h600dp-land-mdpi")
    fun smallLandscape() = pong("pong-small-landscape")
}
