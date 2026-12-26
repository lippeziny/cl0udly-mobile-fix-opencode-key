package app.ocmobile.ui.screens

import app.ocmobile.ui.theme.screenBackdrop
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.ocmobile.Graph
import app.ocmobile.api.obj
import app.ocmobile.api.str
import app.ocmobile.data.PhoneBridge
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.tap
import androidx.compose.foundation.border
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * The app's browser. Two jobs:
 * - live preview of what the agent builds: a dev server from the environment (localhost is shared with the app)
 *   or the project's .html file through the bridge; when the agent edits files, the page reloads by itself;
 * - any web page from a chat link, like Claude's in-app browser: you browse inside, back goes back a page.
 * The side menu can't be pulled out here (Root turns its swipe off), so scrolling the page is never taken over.
 */
@OptIn(FlowPreview::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PreviewScreen(url: String, sessionId: String?, nav: Nav) {
    val c = Oc.c
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var web by remember { mutableStateOf<WebView?>(null) }
    var title by remember { mutableStateOf(label(url)) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf<String?>(null) }
    var broken by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    var canBack by remember { mutableStateOf(false) }
    var canForward by remember { mutableStateOf(false) }
    // a page from the web (not the project's own server or file): browse freely, no "Live" bar
    val web0 = remember(url) { Uri.parse(url) }
    val browsing = remember(url) { web0.host !in setOf("127.0.0.1", "localhost") }

    // the agent edited a file: reload (with a pause, so a series of edits gives one reload)
    if (!browsing) LaunchedEffect(Unit) {
        Graph.events.events.filter { e ->
            e.type == "file.edited" || (e.type == "message.part.updated" && e.props.obj("part")?.let { p ->
                p.str("tool") in setOf("edit", "write", "apply_patch", "patch", "multiedit") && p.obj("state")?.str("status") == "completed"
            } == true)
        }.debounce(700).collect { broken = null; web?.reload() }
    }
    fun external() { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web?.url ?: url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    // a picture of the running page for its card in the chat
    if (!browsing && url.contains(":${PhoneBridge.PORT}/")) LaunchedEffect(web, loading) {
        val w = web ?: return@LaunchedEffect
        if (loading) return@LaunchedEffect
        kotlinx.coroutines.delay(1_200)
        val guest = Uri.parse(url).path.orEmpty().removePrefix("/preview/").substringAfter('/')
        app.ocmobile.ui.components.OutFiles.host("/$guest")?.let { f -> if (app.ocmobile.ui.components.PageShots.of(f) == null) app.ocmobile.ui.components.PageShots.take(w, f) }
    }
    BackHandler(canBack) { web?.goBack() }
    // <input type=file> on the page: the system picker, as in Chrome (a game's "Choose ZIP" did nothing before)
    var pickFor by remember { mutableStateOf<android.webkit.ValueCallback<Array<Uri>>?>(null) }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        pickFor?.onReceiveValue(android.webkit.WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data)); pickFor = null
    }
    DisposableEffect(Unit) { onDispose { web?.destroy() } }

    Column(Modifier.fillMaxSize().screenBackdrop("PreviewScreen1")) {
        if (browsing) TopBar(title, left = { IconBtn(Ic.Close, { nav.pop() }) }, right = {
            IconBtn(Ic.Refresh, { failed = null; web?.reload() })
            IconBtn(Ic.External, { external() })
        }) else TopBar(null, left = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                IconBtn(Ic.Back, { nav.pop() })
                Txt(title, Modifier.weight(1f, fill = false).padding(start = 4.dp), size = 17.sp, weight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1)
            }
        }, right = {
            // the same joined pill as in the chat's top bar
            Row(Modifier.clip(CircleShape).background(c.surfaceHigh.copy(alpha = 0.7f)).border(1.dp, c.border, CircleShape), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(CircleShape).tap { failed = null; broken = null; web?.reload() }, contentAlignment = Alignment.Center) { Ico(Ic.Refresh, size = 20.dp, contentDescription = app.ocmobile.data.I18n.t("Reload")) }
                Box(Modifier.size(48.dp).clip(CircleShape).tap { menu = true }, contentAlignment = Alignment.Center) { Ico(Ic.More, size = 22.dp, contentDescription = app.ocmobile.data.I18n.t("More")) }
                if (menu) app.ocmobile.ui.components.FloatMenu({ menu = false }, listOfNotNull(
                    app.ocmobile.ui.components.FloatItem("Open in browser", Ic.External) { external() },
                    if (sessionId != null) app.ocmobile.ui.components.FloatItem("Publish on the web", Ic.Globe) {
                        Graph.scope.launch { runCatching { Graph.chats.send(ctx, sessionId, "Publish this site to GitHub Pages (create the repo if needed) and send me the link.", emptyList()) } }
                        nav.pop()
                    } else null,
                ))
            }
        })
        // a thin line that fills as the page loads, then becomes the usual divider
        Box(Modifier.fillMaxWidth().height(2.dp).background(if (browsing) c.border else androidx.compose.ui.graphics.Color.Transparent)) {
            if (loading) Box(Modifier.fillMaxWidth((progress.coerceIn(8, 100)) / 100f).height(2.dp).background(c.text))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { cx ->
                    WebView(cx).apply {
                        // without a size of its own the page is measured as "as tall as its content": anything built on
                        // 100% or 100vh (most games) came out zero high, a black screen with the game running unseen
                        layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.allowFileAccess = false
                        settings.setSupportZoom(true)
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.mediaPlaybackRequiresUserGesture = true
                        // the page scrolls by itself: no glow or stretch fighting with it at the edges
                        overScrollMode = android.view.View.OVER_SCROLL_NEVER
                        isVerticalScrollBarEnabled = false
                        webChromeClient = object : android.webkit.WebChromeClient() {
                            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                                // only the page's own crashes, not a missing favicon or a warning
                                if (!browsing && broken == null && m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR && m.message().startsWith("Uncaught")) // i18n-ignore
                                    broken = m.message().take(300) + "\n" + m.sourceId().substringAfterLast('/') + ":" + m.lineNumber()
                                return false
                            }
                            override fun onProgressChanged(view: WebView, p: Int) { if (progress != p) progress = p }
                            override fun onShowFileChooser(view: WebView, cb: android.webkit.ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                                pickFor?.onReceiveValue(null); pickFor = cb
                                return runCatching { picker.launch(params.createIntent()) }.isSuccess.also { if (!it) pickFor = null }
                            }
                        }
                        // a file the page offers to download goes to the phone's browser, which saves it
                        setDownloadListener { u, _, _, _, _ ->
                            if (u.startsWith("http")) runCatching { cx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                                val scheme = req.url.scheme ?: return false
                                // mail, phone, app links: their own apps
                                if (scheme != "http" && scheme != "https") {
                                    runCatching { cx.startActivity(Intent(Intent.ACTION_VIEW, req.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                    return true
                                }
                                // web links open right here like in a browser, back comes back to the project
                                return false
                            }
                            override fun onPageStarted(view: WebView, u: String?, favicon: Bitmap?) { loading = true; progress = 0 }
                            override fun doUpdateVisitedHistory(view: WebView, u: String?, isReload: Boolean) { canBack = view.canGoBack(); canForward = view.canGoForward() }
                            override fun onPageFinished(view: WebView, u: String?) { loading = false; title = if (failed != null) label(u ?: url) else view.title?.takeIf { it.isNotBlank() && !it.startsWith("http") } ?: label(u ?: url) }
                            override fun onReceivedError(view: WebView, req: WebResourceRequest, err: android.webkit.WebResourceError) {
                                if (req.isForMainFrame) { failed = err.description?.toString() ?: "Could not open the page"; title = label(url) }
                            }
                        }
                        loadUrl(url)
                        web = this
                    }
                },
                // the view lives as long as the screen; destroyed once, in onDispose above
                onRelease = {},
            )
            failed?.let { msg ->
                Column(Modifier.fillMaxSize().screenBackdrop("PreviewScreen2").padding(28.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Txt("The page didn't open", size = 20.sp)
                    Spacer(Modifier.height(8.dp))
                    Txt(if (url.contains(":${PhoneBridge.PORT}/")) msg else "$msg\n\nIs the dev server still running? Ask OpenCode to start it again.", size = 15.sp, color = c.textDim, lineHeight = 21.sp, align = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                        Pill("Try again", { failed = null; web?.reload() }, filled = sessionId == null || url.contains(":${PhoneBridge.PORT}/"))
                        // the agent stopped its server: one tap asks it to start it again, the chat shows it working
                        if (sessionId != null && !url.contains(":${PhoneBridge.PORT}/")) Pill("Ask to start it", {
                            scope.launch { runCatching { Graph.chats.send(ctx, sessionId, "Start the dev server for this project again and keep it running, then send me the address.", emptyList()) } }
                            nav.pop()
                        })
                    }
                }
            }
        }
        if (browsing) Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Ic.Back, { web?.goBack() }, tint = if (canBack) c.text else c.textDim.copy(alpha = 0.4f))
            IconBtn(Ic.Back, { web?.goForward() }, Modifier.graphicsLayer { rotationZ = 180f }, tint = if (canForward) c.text else c.textDim.copy(alpha = 0.4f))
            Txt(Uri.parse(web?.url ?: url).host.orEmpty().removePrefix("www."), Modifier.weight(1f).padding(horizontal = 8.dp), size = 13.sp, color = c.textDim, maxLines = 1, align = androidx.compose.ui.text.style.TextAlign.Center)
            IconBtn(Ic.Share, { runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, web?.url ?: url), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }, iconSize = 21.dp)
        }
        // the page itself reported an error: the cloud offers to have it fixed, with the error already in the message
        if (!browsing) androidx.compose.animation.AnimatedVisibility(broken != null && sessionId != null) {
            val err = remember { mutableStateOf("") }.apply { broken?.let { value = it } }.value
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (Oc.look.id == "cloud") { app.ocmobile.ui.components.MiniCloudIcon(30.dp, app.ocmobile.ui.components.MiniMood.Rain); Spacer(Modifier.size(12.dp)) }
                Column(Modifier.weight(1f)) {
                    Txt("Something broke on this page", size = 15.sp, maxLines = 1)
                    Txt(err.substringBefore('\n'), size = 13.sp, color = c.textDim, maxLines = 1, raw = true)
                }
                Spacer(Modifier.size(10.dp))
                Pill("Fix it", {
                    val text = app.ocmobile.data.I18n.t("The page shows an error, fix it:") + "\n" + err
                    if (sessionId != null) Graph.scope.launch { runCatching { Graph.chats.send(Graph.app, sessionId, text, emptyList()) }.onFailure { Graph.chats.toasts.tryEmit(it.message ?: "Send failed") } }
                    nav.pop()
                })
            }
        }
        if (!browsing) Spacer(Modifier.navigationBarsPadding())
    }
}

private fun label(u: String): String {
    val uri = Uri.parse(u)
    return if (uri.port == PhoneBridge.PORT) uri.path.orEmpty().substringAfterLast('/').ifBlank { "Preview" }
    else "${uri.host}:${uri.port}${uri.path.orEmpty().takeIf { it != "/" }.orEmpty()}"
}

/** What from the chat can be opened in the preview: the addresses of dev servers in its output. */
fun previewTargets(chat: app.ocmobile.data.Chat): List<Pair<String, String>> {
    val out = LinkedHashMap<String, String>()
    val re = Regex("""https?://(?:localhost|127\.0\.0\.1|0\.0\.0\.0):(\d{2,5})(/[^\s"'`)\]<>]*)?""")
    chat.messages.takeLast(14).asReversed().forEach { m ->
        m.parts.asReversed().forEach { p ->
            val st = p.raw.obj("state")
            val text = when (p.type) { "text" -> p.text; "tool" -> (st?.str("output") ?: "") + " " + (st?.obj("input")?.str("command") ?: ""); else -> "" }
            re.findAll(text).forEach { mt ->
                val port = mt.groupValues[1]
                if (port != "4096" && port != "${PhoneBridge.PORT}") out.putIfAbsent("localhost:$port", "http://127.0.0.1:$port" + mt.groupValues[2])
            }
        }
    }
    return out.entries.take(2).map { it.key to it.value }
}
