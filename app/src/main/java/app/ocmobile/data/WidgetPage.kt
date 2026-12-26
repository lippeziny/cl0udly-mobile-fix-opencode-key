package app.ocmobile.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.os.BatteryManager
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import app.ocmobile.api.OcJson
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.math.roundToInt

/**
 * Draws a widget's page. A home screen can't show a web page, only a picture, so the page is opened off the screen,
 * waited for and photographed; its buttons and links come back as rectangles that the home screen makes tappable.
 * Each widget is a site of its own (its host): what it stores stays with it, and it reaches neither the app's files
 * nor the phone tools.
 */
object WidgetPage {
    /** Something on the page that answers a tap; the box is in pixels of the picture. */
    @Serializable
    class Target(val i: Int, val kind: String, val value: String = "", val label: String = "", val l: Float, val t: Float, val r: Float, val b: Float)

    /** A time the phone itself keeps right (data-clock), so the page isn't drawn again every minute. */
    @Serializable
    class Clock(val format: String, val color: List<Int>, val size: Float, val weight: Int, val align: String, val l: Float, val t: Float, val r: Float, val b: Float)

    @Serializable
    private class Found(val targets: List<Target> = emptyList(), val clocks: List<Clock> = emptyList(), val errors: List<String> = emptyList(), val offline: Boolean = false, val over: Boolean = false, val empty: Boolean = false)

    /** [full] has the clocks' text drawn in, for the picture in the chat; [bare] leaves it to the home screen. */
    class Shot(val full: Bitmap, val bare: Bitmap, val targets: List<Target>, val clocks: List<Clock>, val errors: List<String>, val offline: Boolean, val over: Boolean, val empty: Boolean, val late: Boolean)

    private class Live(val web: WebView, val w: Int, val h: Int, var used: Long)

    private val turn = Mutex()
    private val live = HashMap<String, Live>()
    private val json = Json { ignoreUnknownKeys = true }

    fun host(id: String) = "$id.widget.invalid"

    /** The page of [dir] at [w] by [h] pixels; [tap] is pressed first. */
    suspend fun shoot(ctx: Context, id: String, dir: File, w: Int, h: Int, tap: Target? = null, settings: String = "{}", limit: Long = 8_000): Shot = turn.withLock {
        withContext(Dispatchers.Main) {
            val old = live[id]
            // taps in a row go to the page that is still open; anything else starts it afresh
            val page = if (tap != null && old != null && old.w == w && old.h == h) old else {
                close(id)
                val p = Live(open(ctx, id, dir, w, h, settings), w, h, 0)
                live[id] = p
                p
            }
            try {
                var ready = settle(page.web, limit)
                var found = look(page.web)
                if (tap != null) {
                    page.web.js("__tap(${tap.i}," + Json.encodeToString(tap.label) + ")")
                    delay(60)
                    ready = settle(page.web, limit)
                    found = look(page.web)
                }
                drawn(page.web)
                val full = picture(page.web, w, h)
                val bare = if (found.clocks.isEmpty()) full else {
                    page.web.js("__clocks(false)"); drawn(page.web)
                    picture(page.web, w, h).also { page.web.js("__clocks(true)") }
                }
                Shot(full, bare, found.targets, found.clocks, found.errors, found.offline, found.over, found.empty, !ready)
            } finally {
                page.used = System.currentTimeMillis()
                page.web.postDelayed({ live[id]?.let { if (it === page && System.currentTimeMillis() - it.used >= KEEP - 500) close(id) } }, KEEP)
            }
        }
    }

    private const val KEEP = 20_000L

    fun close(id: String) { live.remove(id)?.web?.let { it.stopLoading(); it.destroy() } }

    @SuppressLint("SetJavaScriptEnabled")
    private fun open(ctx: Context, id: String, dir: File, w: Int, h: Int, settings: String): WebView {
        val web = WebView(ctx)
        web.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true
            allowFileAccess = false; allowContentAccess = false
            textZoom = 100; mediaPlaybackRequiresUserGesture = true
        }
        web.setBackgroundColor(0)
        // a page off the screen has no window to be composed in: drawn by the processor it still can be photographed
        web.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        web.isVerticalScrollBarEnabled = false; web.isHorizontalScrollBarEnabled = false
        val boot = boot(ctx, settings)
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                if (req.url.host != host(id)) return null
                return serve(dir, req.url.path.orEmpty(), boot)
            }
            /** A widget stays on its own page: a link is for a tap on the home screen. */
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest) = req.url.host != host(id)
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean { close(id); return true }
        }
        web.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        web.layout(0, 0, w, h)
        web.loadUrl("https://${host(id)}/index.html")
        return web
    }

    /** The files change under the same names when the agent edits them. */
    private val FRESH = mapOf("Cache-Control" to "no-store")

    internal fun serve(dir: File, path: String, boot: String): WebResourceResponse {
        val root = dir.canonicalFile
        val f = File(root, path.trimStart('/').ifBlank { "index.html" }).canonicalFile
        if (!f.path.startsWith(root.path + File.separator) || !f.isFile) return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", FRESH, "".byteInputStream()) // i18n-ignore
        val type = when (f.extension.lowercase()) {
            "html", "htm" -> "text/html"; "css" -> "text/css"; "js", "mjs" -> "text/javascript"; "json" -> "application/json"; "svg" -> "image/svg+xml"
            "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "webp" -> "image/webp"; "gif" -> "image/gif"; "woff2" -> "font/woff2"; "woff" -> "font/woff"; "ttf" -> "font/ttf"
            else -> "application/octet-stream"
        }
        val data = if (f.name == "index.html") withBoot(f.readText(), boot).toByteArray() else f.readBytes()
        return WebResourceResponse(type, if (type.startsWith("text") || "json" in type) "utf-8" else null, 200, "OK", FRESH, data.inputStream()) // i18n-ignore
    }

    /** Our script goes before the page's own, but after the doctype: ahead of it the browser would switch to its old rules. */
    internal fun withBoot(html: String, boot: String): String {
        val at = (Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(html) ?: Regex("<html[^>]*>", RegexOption.IGNORE_CASE).find(html) ?: Regex("<!doctype[^>]*>", RegexOption.IGNORE_CASE).find(html))?.range?.last?.plus(1) ?: 0
        return html.substring(0, at) + boot + html.substring(at)
    }

    /** What the page may know about the phone, and what makes a still picture of it possible. */
    private fun boot(ctx: Context, settings: String): String {
        val b = ctx.getSystemService(BatteryManager::class.java)
        val dark = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val phone = "{battery:${b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)},charging:${b.isCharging},dark:$dark,hour24:${android.text.format.DateFormat.is24HourFormat(ctx)},lang:${Json.encodeToString(I18n.code)}}"
        return "<meta name=viewport content='width=device-width,initial-scale=1'><style>html,body{margin:0;height:100%;overflow:hidden;background:transparent}[data-clock]{font-family:sans-serif!important;white-space:nowrap}*{transition:none!important;caret-color:transparent!important}</style><script>window.phone=$phone;window.settings=${settings.replace("</", "<\\/")};$BOOT</script>"
    }

    private suspend fun WebView.js(code: String): String {
        val d = CompletableDeferred<String>()
        evaluateJavascript(code) { d.complete(it ?: "null") }
        return withTimeoutOrNull(3_000) { d.await() } ?: "null"
    }

    /** Loaded, its requests answered, and still so a moment later. */
    private suspend fun settle(web: WebView, limit: Long): Boolean = withTimeoutOrNull(limit) {
        var calm = 0
        while (calm < 2) { delay(70); if (web.js("typeof __ready=='function'&&__ready()") == "true") calm++ else calm = 0 }
        true
    } ?: false

    private suspend fun look(web: WebView): Found = runCatching {
        // the answer is a string of JSON inside a JSON string
        json.decodeFromString(Found.serializer(), OcJson.parseToJsonElement(web.js("typeof __look=='function'?__look():'{\"empty\":true}'")).jsonPrimitive.content)
    }.getOrElse { Found(errors = listOf("The page didn't load"), empty = true) } // i18n-ignore

    private suspend fun drawn(web: WebView) {
        val d = CompletableDeferred<Unit>()
        web.postVisualStateCallback(1, object : WebView.VisualStateCallback() { override fun onComplete(requestId: Long) { d.complete(Unit) } })
        withTimeoutOrNull(600) { d.await() }
        delay(40)
    }

    private fun picture(web: WebView, w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { web.draw(Canvas(it)) }

    /** Rounded like the phone's own widgets; before Android 12 nobody else does it. */
    fun rounded(b: Bitmap, radius: Float): Bitmap {
        val out = b.copy(Bitmap.Config.ARGB_8888, true)
        val hole = Path().apply {
            fillType = Path.FillType.INVERSE_WINDING
            addRoundRect(0f, 0f, b.width.toFloat(), b.height.toFloat(), radius, radius, Path.Direction.CW)
        }
        Canvas(out).drawPath(hole, Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
        return out
    }

    fun px(ctx: Context, dp: Int) = (dp * ctx.resources.displayMetrics.density).roundToInt()

    private val BOOT = """
(function(){
var E=[],N=0,OFF=false;
function err(s){s=String(s).slice(0,300);if(E.length<8&&E.indexOf(s)<0)E.push(s)}
addEventListener('error',function(e){if(e.message)err(e.message+' (line '+e.lineno+')');else if(e.target&&(e.target.src||e.target.href))err('did not load: '+(e.target.src||e.target.href))},true);
addEventListener('unhandledrejection',function(e){err(e.reason&&e.reason.message||e.reason)});
var F=window.fetch;
window.fetch=function(u){N++;var a=String(u&&u.url||u),done=function(){setTimeout(function(){N--},60)};
return F.apply(window,arguments).then(function(r){if(!r.ok)err('HTTP '+r.status+' '+a);done();return r},function(e){OFF=true;err('no answer (offline, or the site forbids other pages, CORS): '+a);done();throw e})};
window.requestAnimationFrame=function(f){return setTimeout(function(){f(performance.now())},16)};
window.cancelAnimationFrame=clearTimeout;
window.__ready=function(){return document.readyState=='complete'&&N<=0&&(!document.fonts||document.fonts.status!='loading')};
var T=[];
function box(e){var r=e.getBoundingClientRect(),k=devicePixelRatio;return{l:r.left*k,t:r.top*k,r:r.right*k,b:r.bottom*k}}
function seen(e){var r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>4&&r.height>4&&r.right>0&&r.bottom>0&&r.left<innerWidth&&r.top<innerHeight&&s.visibility!='hidden'}
function name(e){return(e.dataset.tap||e.id||e.getAttribute('aria-label')||e.textContent||'').trim().slice(0,60)}
window.__look=function(){
(document.getAnimations?document.getAnimations():[]).forEach(function(a){try{a.finish()}catch(x){a.pause()}});
T=[].slice.call(document.querySelectorAll('a[href],[data-ask],[data-settings],[data-tap],button,[onclick],input,label')).filter(seen).slice(0,30);
var t=T.map(function(e,i){var o=box(e);o.i=i;o.label=name(e);
if(e.dataset.ask){o.kind='ask';o.value=e.dataset.ask}else if('settings' in e.dataset)o.kind='settings';else if(e.tagName=='A'&&/^(https?|tel|mailto|geo):/.test(e.href)&&e.host!=location.host){o.kind='link';o.value=e.href}else o.kind='tap';return o});
var c=[].slice.call(document.querySelectorAll('[data-clock]')).filter(seen).slice(0,4).map(function(e){var o=box(e),s=getComputedStyle(e);
o.format=e.dataset.clock||'HH:mm';o.color=(s.color.match(/[\d.]+/g)||[0,0,0]).map(function(x,i){return Math.round(i==3?x*255:+x)});if(o.color.length<4)o.color.push(255);
o.size=parseFloat(s.fontSize)*devicePixelRatio;o.weight=+s.fontWeight||400;o.align=s.textAlign;return o});
var d=document.documentElement,b=document.body;
return JSON.stringify({targets:t,clocks:c,errors:E,offline:OFF,over:b.scrollHeight>innerHeight+2||b.scrollWidth>innerWidth+2,empty:!b.innerText.trim()&&!document.querySelector('svg,canvas,img')});
};
window.__clocks=function(on){[].forEach.call(document.querySelectorAll('[data-clock]'),function(e){e.style.visibility=on?'':'hidden'})};
window.__tap=function(i,l){var e=T[i];if(!e||name(e)!=l)e=T.filter(function(x){return name(x)==l})[0]||e;if(e)e.click()};
})();
""".trim()
}
