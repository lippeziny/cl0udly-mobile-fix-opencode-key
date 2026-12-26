package app.ocmobile.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.TextClock
import android.widget.ViewFlipper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import app.ocmobile.Graph
import app.ocmobile.R
import app.ocmobile.api.EventHub
import app.ocmobile.api.OpenCodeApi
import app.ocmobile.data.Catalog
import app.ocmobile.data.ChatHub
import app.ocmobile.data.Devices
import app.ocmobile.data.Prefs
import app.ocmobile.data.UsageTracker
import app.ocmobile.data.WidgetPage
import app.ocmobile.data.Widgets
import app.ocmobile.runtime.RuntimeController
import app.ocmobile.runtime.RuntimePaths
import app.ocmobile.ui.components.WidgetCard
import app.ocmobile.ui.screens.WidgetsScreen
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.OcTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Widgets the agent makes: what goes to the home screen, and how they look in the app. Pictures go to app/build/shots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class WidgetsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val id = Widgets.idOf("/root/widgets/habit/index.html")

    private fun wire(dark: Boolean = true) {
        val a = compose.activity.application
        Graph.app = a
        a.applicationInfo.nativeLibraryDir = a.filesDir.absolutePath
        Graph.prefs = Prefs(a).apply { colorMode = if (dark) "dark" else "light" }
        Graph.paths = RuntimePaths(a)
        Graph.devices = Devices(Graph.prefs)
        Graph.api = OpenCodeApi(Graph.prefs)
        Graph.runtime = RuntimeController(a, Graph.paths, Graph.prefs, Graph.api)
        Graph.events = EventHub(Graph.api, Graph.runtime)
        Graph.chats = ChatHub(Graph.api, Graph.events, Graph.prefs)
        Graph.catalog = Catalog(Graph.api, Graph.prefs, Graph.events)
        Graph.usage = UsageTracker(a, Graph.api, Graph.prefs, Graph.events)
    }

    private fun save(name: String, b: Bitmap) { File("build/shots").mkdirs(); File("build/shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    /** As it stands once the movement is over: a picture taken in its first instant is still empty. */
    private fun still(v: View) { v.clearAnimation(); if (v is android.view.ViewGroup) { v.layoutAnimation = null; (0 until v.childCount).forEach { still(v.getChildAt(it)) } } }
    private val sample by lazy { javaClass.getResourceAsStream("/widget-sample.png")!!.use { BitmapFactory.decodeStream(it) } }

    private fun seed() {
        val root = File(Graph.app.filesDir, "widgets")
        File(root, id).mkdirs()
        File(root, "$id/shot.png").outputStream().use { sample.compress(Bitmap.CompressFormat.PNG, 100, it) }
        for ((n, r) in listOf("a" to R.drawable.widget_sample_small, "b" to R.drawable.widget_sample_small, "d" to R.drawable.widget_sample_wide)) {
            File(root, n).mkdirs(); File(root, "$n/shot.png").outputStream().use { BitmapFactory.decodeResource(Graph.app.resources, r).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        File(root, "state.json").writeText("""{"widgets":[{"id":"$id","title":"Reading","size":"wide","path":"/root/widgets/habit/index.html","version":1,"settings":[{"id":"goal","title":"Goal","type":"number","value":"7"},{"id":"w","title":"Show weekends","type":"switch","value":"true"},{"id":"c","title":"Color","type":"color","value":"#3f8f6b"}]},{"id":"a","title":"A","size":"small","pack":"Calm","path":"/root/widgets/a/index.html"},{"id":"b","title":"B","size":"small","pack":"Calm","path":"/root/widgets/b/index.html"},{"id":"d","title":"D","size":"wide","pack":"Calm","path":"/root/widgets/d/index.html"}]}""")
        // the object outlives a test: it reads its file once
        Widgets::class.java.getDeclaredField("read").apply { isAccessible = true }.setBoolean(Widgets, false)
        Widgets.load()
    }

    @Test
    fun ourScriptGoesAfterTheDoctype() {
        assertEquals("<!doctype html><html><head>B<title>", WidgetPage.withBoot("<!doctype html><html><head><title>", "B"))
        assertEquals("<!DOCTYPE html>B<p>", WidgetPage.withBoot("<!DOCTYPE html><p>", "B"))
        assertEquals("B<p>", WidgetPage.withBoot("<p>", "B"))
    }

    @Test
    fun aPageSeesOnlyItsOwnFolder() {
        val dir = File(compose.activity.filesDir, "page").apply { mkdirs() }
        File(dir, "index.html").writeText("<p>"); File(dir.parentFile, "secret.txt").writeText("key")
        assertEquals(200, WidgetPage.serve(dir, "/", "").statusCode.let { if (it == 0) 200 else it })
        assertEquals(404, WidgetPage.serve(dir, "/../secret.txt", "").statusCode)
    }

    @Test
    fun samePageIsTheSameWidget() {
        assertEquals(id, Widgets.idOf("/root/widgets/habit/index.html"))
        assertNotEquals(id, Widgets.idOf("/root/widgets/habits/index.html"))
        assertTrue(Regex("[a-z0-9]+").matches(id))
    }

    /** The home screen builds the widget from what we send: its buttons and clocks lie exactly where the page has them. */
    @Test
    fun homeScreenBuildsIt() {
        wire(); seed()
        val pic = Bitmap.createScaledBitmap(sample, 1050, 510, true)
        val s = WidgetPage.Shot(pic, pic, listOf(WidgetPage.Target(0, "tap", "", "one", 100f, 200f, 300f, 350f), WidgetPage.Target(1, "link", "https://example.com", "two", 500f, 200f, 700f, 350f)),
            listOf(WidgetPage.Clock("HH:mm", listOf(240, 0, 0, 255), 90f, 700, "right", 600f, 40f, 1000f, 150f)), emptyList(), false, false, false, false)
        val w = Widgets.byId(id)!!
        for (landing in listOf(true, false)) {
            val rv = Widgets.views(w, 7, s, landing, 0)
            val v = rv.apply(compose.activity, FrameLayout(compose.activity))
            v.measure(View.MeasureSpec.makeMeasureSpec(1050, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(510, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, 1050, 510)
            val over = v.findViewById<FrameLayout>(R.id.widget_over)
            assertEquals(3, over.childCount)
            val clock = v.findViewById<TextClock>(R.id.widget_time)
            assertEquals(600, clock.left); assertEquals(400, clock.width); assertEquals(90f, clock.textSize)
            val hit = over.getChildAt(1).findViewById<View>(R.id.widget_hit)
            assertEquals(listOf(100, 200, 300, 350), listOf(hit.left, hit.top, hit.right, hit.bottom))
            assertTrue(hit.hasOnClickListeners())
            assertEquals(if (landing) 1 else 0, v.findViewById<ViewFlipper>(R.id.widget_flip).displayedChild)
            // the next picture goes into the same views, as a home screen does it
            if (!landing) { Widgets.views(w, 7, s, false, 1).reapply(compose.activity, v); assertEquals(1, v.findViewById<ViewFlipper>(R.id.widget_flip).displayedChild); assertEquals(3, over.childCount) }
            still(v)
            save("widget-" + if (landing) "landed" else "home", Bitmap.createBitmap(1050, 510, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) })
        }
        val land = android.widget.RemoteViews(Graph.app.packageName, R.layout.widget_land).apply(compose.activity, FrameLayout(compose.activity))
        land.measure(View.MeasureSpec.makeMeasureSpec(1050, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(510, View.MeasureSpec.EXACTLY)); land.layout(0, 0, 1050, 510); still(land)
        save("widget-cloud", Bitmap.createBitmap(1050, 510, Bitmap.Config.ARGB_8888).also { land.draw(Canvas(it)) })
    }

    private fun look(dark: Boolean, name: String, full: Boolean) {
        wire(dark); seed()
        compose.setContent { OcTheme { if (full) WidgetsScreen(Nav()) else Column(Modifier.fillMaxSize().background(Oc.c.bg).padding(16.dp)) { WidgetCard(null, "wide", true); app.ocmobile.ui.components.WidgetPack("Calm", Widgets.list.value.filter { it.pack == "Calm" }, false, false) } } }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithText("Reading").assertExists() }.isSuccess || !full }
        Thread.sleep(300); compose.waitForIdle()
        save(name, compose.onRoot().captureToImage().asAndroidBitmap())
    }

    @Test
    fun readsSettingsHoweverTheyAreWritten() {
        val (l, wrong) = Widgets.settingsOf("""<body><script type="application/json" id="settings">[{"id":"u","options":[{"value":"c","label":"C"},"f"],"value":"c"},{"id":"on","title":"On","type":"toggle","value":true},{"id":"n","type":"number","value":8}]</script>""")
        assertEquals(null, wrong)
        assertEquals(listOf("choice", "switch", "number"), l.map { it.type }); assertEquals(listOf("C", "f"), l[0].labels)
        val w = app.ocmobile.data.HomeWidget("x", "X", "wide", settings = l, values = mapOf("n" to "9,5"))
        assertEquals("""{"u":"c","on":true,"n":9.5}""", Widgets.settingsJson(w))
        assertTrue(Widgets.settingsOf("<script id=settings>[{oops</script>").second != null)
        assertEquals(0, Widgets.settingsOf("<p>").first.size)
    }

    /** A new chat may write the page elsewhere: by its name it is still the same widget. */
    @Test
    fun findsAWidgetByPathOrName() {
        wire(); seed()
        assertEquals(id, Widgets.find("/root/widgets/habit/index.html", "")?.id)
        assertEquals(id, Widgets.find("/root/other/page.html", "reading")?.id)
        assertEquals(null, Widgets.find("/root/other/page.html", "Else"))
        assertTrue("/root/widgets/habit/index.html" in Widgets.describe())
    }

    @Test
    fun setupScreen() {
        wire(); seed()
        compose.setContent { OcTheme { WidgetSetupScreen(5, id, {}, {}) } }
        compose.waitForIdle(); Thread.sleep(400); compose.waitForIdle()
        save("widget-setup", compose.onRoot().captureToImage().asAndroidBitmap())
    }

    @Test fun card() = look(true, "widget-card", false)
    @Test fun screenLight() = look(false, "widget-screen", true)
}
