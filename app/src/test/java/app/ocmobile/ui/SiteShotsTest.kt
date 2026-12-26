package app.ocmobile.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
import app.ocmobile.ui.components.FileCards
import app.ocmobile.ui.screens.PreviewScreen
import app.ocmobile.ui.theme.Oc
import androidx.compose.foundation.layout.padding
import org.junit.Assert.assertNotNull
import org.robolectric.Shadows.shadowOf
import app.ocmobile.ui.theme.OcTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The card of a page the agent made, the cloud's suggestions and the page's own screen. Pictures go to app/build/shots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class SiteShotsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun wire() {
        val a = compose.activity.application
        Graph.app = a
        a.applicationInfo.nativeLibraryDir = a.filesDir.absolutePath
        Graph.prefs = Prefs(a).apply { colorMode = "dark"; modelId = "DeepSeek V3.2 Exp Thinking Free"; providerId = "opencode" }
        Graph.paths = RuntimePaths(a)
        Graph.devices = Devices(Graph.prefs)
        Graph.api = OpenCodeApi(Graph.prefs)
        Graph.runtime = RuntimeController(a, Graph.paths, Graph.prefs, Graph.api)
        Graph.events = EventHub(Graph.api, Graph.runtime)
        Graph.chats = ChatHub(Graph.api, Graph.events, Graph.prefs)
        // the catalog first: the usage tracker asks it for the plan in use as soon as it is made
        Graph.catalog = Catalog(Graph.api, Graph.prefs, Graph.events)
        Graph.usage = UsageTracker(a, Graph.api, Graph.prefs, Graph.events)
    }

    private fun save(name: String) {
        val dir = File("build/shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun page(name: String, title: String, drawn: Boolean): File {
        val f = File(Graph.paths.rootfs, "root/chats/$name").apply { parentFile!!.mkdirs(); writeText("<html><head><title>$title</title></head>" + (if (drawn) "<canvas></canvas><script>onkeydown=0;addEventListener('keydown',go);requestAnimationFrame(go)</script>" else "") + "</html>") }
        if (drawn) {
            // the snake, as the card would have photographed it
            val b = Bitmap.createBitmap(720, 1000, Bitmap.Config.ARGB_8888); val k = android.graphics.Canvas(b); val p = android.graphics.Paint()
            k.drawColor(0xFF10261A.toInt()); p.color = 0xFF6FCF7C.toInt()
            for (i in 0..6) k.drawRect(120f + i * 44, 240f, 160f + i * 44, 280f, p)
            p.color = 0xFFE5604D.toInt(); k.drawRect(560f, 340f, 600f, 380f, p)
            File(Graph.app.cacheDir, "pages").apply { mkdirs() }.let { File(it, Integer.toHexString(f.path.hashCode()) + "-" + f.lastModified() + ".jpg") }.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        }
        return f
    }

    private fun chat(name: String, mode: String) {
        wire(); Graph.prefs.colorMode = mode
        val snake = page("snake.html", "Snake", true); val plain = page("a-very-long-file-name-for-a-page.html", "Приветственная страница нашего маленького магазина", false)
        compose.setContent {
            OcTheme {
                Column(Modifier.fillMaxWidth().background(Oc.c.bg).padding(horizontal = 20.dp)) {
                    Spacer(Modifier.height(20.dp))
                    FileCards(listOf(snake), "s")
                    Spacer(Modifier.height(16.dp))
                    FileCards(listOf(plain), "s", ready = false)
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
        compose.waitUntil(5_000) { app.ocmobile.ui.components.PageShots.of(snake) != null }
        compose.waitForIdle(); save(name)
    }

    @Test @Config(qualifiers = "w360dp-h780dp-xxhdpi")
    fun chatDark() = chat("site-chat-360-dark", "dark")

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun chatLight() = chat("site-chat-411-light", "light")

    private fun web(v: android.view.View): android.webkit.WebView? = v as? android.webkit.WebView
        ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { web(g.getChildAt(it)) } }

    @Test @Config(qualifiers = "w360dp-h780dp-xxhdpi")
    fun pageWithAnError() {
        wire()
        compose.setContent { OcTheme { PreviewScreen("http://localhost:3000/", "s", Nav()) } }
        compose.waitForIdle()
        val w = web(compose.activity.window.decorView); assertNotNull(w)
        compose.runOnUiThread {
            shadowOf(w).webViewClient.onPageFinished(w, "http://localhost:3000/")
            shadowOf(w).webChromeClient!!.onConsoleMessage(android.webkit.ConsoleMessage("Uncaught TypeError: snake.move is not a function", "http://localhost:3000/game.js", 42, android.webkit.ConsoleMessage.MessageLevel.ERROR))
        }
        compose.waitForIdle(); save("preview-error-360")
    }
}
