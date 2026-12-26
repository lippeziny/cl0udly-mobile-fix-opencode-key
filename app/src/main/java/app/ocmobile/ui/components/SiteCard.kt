package app.ocmobile.ui.components

import android.graphics.Bitmap
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.ocmobile.Graph
import app.ocmobile.data.PhoneBridge
import app.ocmobile.ui.NavMemory
import app.ocmobile.ui.Route
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Pictures of the pages the agent made, taken once from the running page and kept until the file changes. */
internal object PageShots {
    private val shots = mutableStateMapOf<String, ImageBitmap>()
    private val dir get() = File(Graph.app.cacheDir, "pages").apply { mkdirs() }
    private fun key(f: File) = Integer.toHexString(f.path.hashCode()) + "-" + f.lastModified()

    fun of(f: File): ImageBitmap? = shots[key(f)]

    suspend fun load(f: File) {
        val k = key(f)
        if (k in shots) return
        val b = withContext(Dispatchers.IO) { File(dir, "$k.jpg").takeIf { it.isFile }?.let { runCatching { android.graphics.BitmapFactory.decodeFile(it.path) }.getOrNull() } } ?: return
        shots[k] = b.asImageBitmap()
    }

    /** The page as it looks now; false when nothing is drawn yet (one flat colour), so it isn't kept. */
    suspend fun take(web: WebView, f: File): Boolean {
        if (web.width < 50 || web.height < 50) return false
        val k = key(f)
        val w = minOf(web.width, 720); val s = w.toFloat() / web.width
        val b = runCatching {
            Bitmap.createBitmap(w, (web.height * s).toInt().coerceAtMost(w * 2), Bitmap.Config.ARGB_8888).also { bmp ->
                android.graphics.Canvas(bmp).apply { scale(s, s); translate(-web.scrollX.toFloat(), -web.scrollY.toFloat()); web.draw(this) }
            }
        }.getOrNull() ?: return false
        if (withContext(Dispatchers.Default) { flat(b) }) return false
        shots[k] = b.asImageBitmap()
        withContext(Dispatchers.IO) {
            runCatching {
                val old = dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }
                old.filter { it.name.startsWith(k.substringBefore('-') + "-") }.forEach { it.delete() }
                old.drop(40).forEach { it.delete() }
                File(dir, "$k.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            }
        }
        return true
    }

    internal fun flat(b: Bitmap): Boolean {
        val first = b.getPixel(b.width / 2, b.height / 2)
        for (y in 0 until 24) for (x in 0 until 24) if (b.getPixel(x * (b.width - 1) / 23, y * (b.height - 1) / 23) != first) return false
        return true
    }
}

/** A game rather than a page: it draws on a canvas or keeps a loop, and listens to keys or fingers. */
internal fun isGame(html: String): Boolean =
    ("requestAnimationFrame" in html || "setInterval" in html) && ("keydown" in html || "touchstart" in html || "pointerdown" in html) &&
        ("<canvas" in html || Regex("(?i)\\b(game over|score|highscore|игра окончена|счёт)\\b").containsMatchIn(html)) // i18n-ignore

/** What the page calls itself, else the file's name without the extension. */
internal fun pageTitle(head: String, file: String): String =
    Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)?.replace(Regex("\\s+"), " ")?.trim()
        ?.let { android.text.Html.fromHtml(it, 0).toString() }?.takeIf { it.isNotBlank() } ?: file.substringBeforeLast('.')

/**
 * A page or a game the agent made: what it looks like, its own name and one button that opens it. The picture is the
 * page itself, run for a moment in the card; phones short of memory get the card without it until the page is opened.
 */
@Composable
internal fun SiteCard(f: File, sessionId: String?, ready: Boolean) {
    val c = Oc.c
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val shape = Oc.round(20.dp)
    val stamp = f.lastModified()
    val title by produceState(f.nameWithoutExtension, f.path, stamp) {
        value = withContext(Dispatchers.IO) { runCatching { pageTitle(f.bufferedReader().use { r -> CharArray(16_000).let { b -> String(b, 0, r.read(b).coerceAtLeast(0)) } }, f.name) }.getOrDefault(f.nameWithoutExtension) }
    }
    LaunchedEffect(f.path, stamp) { PageShots.load(f) }
    val shot = PageShots.of(f)
    val weak = remember { (ctx.getSystemService(android.app.ActivityManager::class.java))?.let { it.isLowRamDevice || it.memoryClass < 192 } ?: false }
    var menu by remember { mutableStateOf(false) }
    val guest = remember(f.path) { "/" + f.relativeTo(Graph.paths.rootfs).path }
    val open = { NavMemory.nav?.push(Route.Preview(PhoneBridge.previewUrl(guest), sessionId)); Unit }
    val game by produceState(false, f.path, stamp) { value = withContext(Dispatchers.IO) { runCatching { f.length() < 3_000_000 && isGame(f.readText()) }.getOrDefault(false) } }
    Column(
        Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(shape).background(c.surface)
            .tap(scale = 0.98f, onLongClick = { menu = true }, onClick = open),
    ) {
        if (shot != null || (ready && !weak)) Box(Modifier.fillMaxWidth().aspectRatio(1.25f).background(c.codeBg)) {
            if (shot != null) Image(shot, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            else LivePage(PhoneBridge.previewUrl(guest), f)
            // the card is one button: touches never reach the page inside it
            Box(Modifier.fillMaxSize().tap(scale = 1f, onLongClick = { menu = true }, onClick = open))
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 13.dp, bottom = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt(title, size = 17.sp, weight = FontWeight.SemiBold, maxLines = 1, raw = true)
                Txt(app.ocmobile.data.I18n.t(if (game) "Game" else "Page") + ", " + OutFiles.human(f.length()), size = 13.sp, color = c.textDim, maxLines = 1, raw = true)
            }
            Box(Modifier.padding(start = 4.dp).size(40.dp).clip(Oc.pill).tap { menu = true }, contentAlignment = Alignment.Center) { Ico(Ic.More, tint = c.textDim, size = 20.dp, contentDescription = app.ocmobile.data.I18n.t("More")) }
            Spacer(Modifier.width(4.dp))
            Box(Modifier.height(40.dp).clip(Oc.pill).background(c.text).tap(scale = 0.96f, onClick = open).padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
                Txt(if (game) "Play" else "Open", size = 15.sp, color = c.bg, weight = FontWeight.Medium)
            }
        }
        if (menu) FloatMenu({ menu = false }, listOf(
            FloatItem("View code", Ic.Code) { FileView.open(ViewSrc.Local(f)) },
            FloatItem("Save to Downloads", Ic.Download) { scope.launch { runCatching { OutFiles.save(ctx, f) }.onFailure { Graph.chats.toasts.tryEmit(it.message ?: "Could not save") } } },
            FloatItem("Share", Ic.Share) { OutFiles.share(ctx, f) },
        ))
    }
}

/** The page running in the card until its picture is taken, then stopped: a game must not play on inside the chat. */
@Composable
private fun LivePage(url: String, f: File) {
    var web by remember(url) { mutableStateOf<WebView?>(null) }
    var loaded by remember(url) { mutableStateOf(false) }
    LaunchedEffect(web, loaded) {
        val w = web ?: return@LaunchedEffect
        if (!loaded) return@LaunchedEffect
        for (wait in listOf(900L, 1_500L, 3_000L)) { delay(wait); if (PageShots.take(w, f)) return@LaunchedEffect }
        w.onPause()
    }
    AndroidView(
        factory = { cx ->
            WebView(cx).apply {
                layoutParams = android.view.ViewGroup.LayoutParams(-1, -1)
                @android.annotation.SuppressLint("SetJavaScriptEnabled")
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                isFocusable = false; isVerticalScrollBarEnabled = false
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                webViewClient = object : WebViewClient() { override fun onPageFinished(view: WebView, u: String?) { loaded = true } }
                loadUrl(url); web = this
            }
        },
        modifier = Modifier.fillMaxSize(),
        onRelease = { it.destroy() },
    )
}
