package app.ocmobile.ui.components

import android.graphics.BitmapFactory
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.api.Part
import app.ocmobile.api.long
import app.ocmobile.api.obj
import app.ocmobile.api.str
import app.ocmobile.data.Haptics
import app.ocmobile.data.HomeWidget
import app.ocmobile.data.I18n
import app.ocmobile.data.PhoneBridge
import app.ocmobile.data.Widgets
import app.ocmobile.data.value
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Mo
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.rememberMotionEnabled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A widget the agent made on this phone. In a chat of a computer it's an ordinary step: there is no page here to show. */
fun isWidget(p: Part) = p.type == "tool" && p.raw.str("tool") == "${PhoneBridge.NAME}_${Widgets.TOOL}" && !Graph.devices.isRemote && p.raw.obj("state")?.str("status") != "error"

fun widgetPath(p: Part): String = p.raw.obj("state")?.obj("input")?.str("path").orEmpty()

fun widgetPack(p: Part): String = p.raw.obj("state")?.obj("input")?.str("pack")?.trim().orEmpty()

private fun Part.widgetBusy() = raw.obj("state")?.str("status").let { it == "running" || it == "pending" }

/** One widget the agent made, or a whole pack of them, in the chat. */
@Composable
fun WidgetPart(parts: List<Part>) {
    val all by Widgets.list.collectAsState()
    val p = parts.last()
    val input = p.raw.obj("state")?.obj("input")
    val made = parts.mapNotNull { x -> widgetPath(x).takeIf { it.isNotBlank() }?.let { Widgets.find(it, x.raw.obj("state")?.obj("input")?.str("title").orEmpty(), all) } }.distinctBy { it.id }
    val busy = p.widgetBusy()
    val fresh = System.currentTimeMillis() - (p.raw.obj("state")?.obj("time")?.long("end") ?: 0) < 6_000
    when {
        made.isEmpty() && !busy -> Txt("This widget was deleted", Modifier.padding(vertical = 8.dp), size = 14.sp, color = Oc.c.textDim)
        parts.size > 1 || widgetPack(p).isNotBlank() && made.size > 1 -> WidgetPack(widgetPack(p), if (busy) made.filter { it.path != widgetPath(p) } else made, busy, fresh)
        else -> WidgetCard(made.firstOrNull().takeIf { !busy }, input?.str("size") ?: made.firstOrNull()?.size ?: "wide", fresh)
    }
}

/** The widget as it will look, with the button that puts it on the home screen. A tap opens the rest: its settings, a change, deleting. */
@Composable
fun WidgetCard(w: HomeWidget?, size: String, fresh: Boolean) {
    val c = Oc.c
    val lift = remember { Animatable(0f) }
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 4.dp, bottom = 10.dp).fillMaxWidth().clip(Oc.round(20.dp)).background(c.surface)) {
        Box(Modifier.fillMaxWidth().background(c.surfaceHigh).padding(20.dp), contentAlignment = Alignment.Center) {
            WidgetTile(w, w?.size ?: size, fresh, lift = { lift.value }, onClick = { open = true })
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 18.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt(w?.title ?: I18n.t("Making the widget"), size = 16.sp, raw = true, maxLines = 1)
                w?.let { Txt(under(it), size = 13.sp, color = c.textDim, raw = true, modifier = Modifier.padding(top = 2.dp)) }
            }
            if (w != null) {
                if (w.settings.isNotEmpty()) IconBtn(Ic.Sliders, { open = true }) else Spacer(Modifier.width(10.dp))
                AddButton(w, lift)
            }
        }
    }
    if (open && w != null) WidgetSheet(w) { open = false }
}

/** Widgets made as a set, laid out the way they'd stand on a home screen, and one button for all of them. */
@Composable
fun WidgetPack(name: String, all: List<HomeWidget>, busy: Boolean, fresh: Boolean) {
    val c = Oc.c
    val scope = rememberCoroutineScope()
    val motion = rememberMotionEnabled()
    val lift = remember { Animatable(0f) }
    val onHome by Widgets.onHome.collectAsState()
    var open by remember { mutableStateOf<String?>(null) }
    val left = all.filter { it.id !in onHome }
    Column(Modifier.padding(top = 4.dp, bottom = 10.dp).fillMaxWidth().clip(Oc.round(20.dp)).background(c.surface)) {
        Column(Modifier.fillMaxWidth().background(c.surfaceHigh).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 350.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val tiles = all.map { it to it.size } + if (busy) listOf(null to "wide") else emptyList()
                rows(tiles).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { (w, size) -> androidx.compose.runtime.key(w?.id) {
                            Box(Modifier.weight(1f)) { WidgetTile(w, size, fresh, lift = { lift.value }, onClick = { open = w?.id }) }
                        } }
                        if (row.size == 1 && row[0].second == "small") Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 18.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt(name, size = 16.sp, raw = true, maxLines = 1)
                Txt("Widgets in the pack: ${all.size}", size = 13.sp, color = c.textDim, modifier = Modifier.padding(top = 2.dp))
            }
            Spacer(Modifier.width(10.dp))
            if (!busy && all.isNotEmpty()) {
                if (left.isEmpty()) Placed()
                else SmallButton("Add all", {
                    Haptics.tick()
                    // on the app's own scope: the home screen comes up in the middle of it
                    Graph.scope.launch { if (!Widgets.askAll(left)) Graph.chats.toasts.tryEmit(BY_HAND) }
                    scope.launch { if (motion) { lift.animateTo(1f, tween(Mo.SMALL, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))); lift.animateTo(0f, spring(0.7f, 400f)) } }
                }, filled = true)
            }
        }
    }
    all.firstOrNull { it.id == open }?.let { w -> WidgetSheet(w) { open = null } }
}

/** Two small ones share a row, the rest take one each. */
internal fun rows(all: List<Pair<HomeWidget?, String>>): List<List<Pair<HomeWidget?, String>>> =
    all.filter { it.second == "small" }.chunked(2) + all.filter { it.second != "small" }.map { listOf(it) }

private const val BY_HAND = "Hold an empty spot on your home screen, tap Widgets and pick cl0udly there"

@Composable
private fun Placed() {
    Ico(Ic.Check, tint = Oc.c.ok, size = 18.dp); Spacer(Modifier.width(6.dp)); Txt("On the home screen", size = 14.sp, color = Oc.c.textDim); Spacer(Modifier.width(8.dp))
}

@Composable
private fun AddButton(w: HomeWidget, lift: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>) {
    val onHome by Widgets.onHome.collectAsState()
    val motion = rememberMotionEnabled()
    val scope = rememberCoroutineScope()
    if (w.id in onHome) Placed()
    else SmallButton("Add to home screen", {
        scope.launch {
            Haptics.tick()
            // it is picked up first, the way a finger lifts an icon, then the phone asks
            if (motion) lift.animateTo(1f, tween(Mo.SMALL, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)))
            if (!Widgets.ask(w)) Graph.chats.toasts.tryEmit(BY_HAND)
            lift.animateTo(0f, spring(0.7f, 400f))
        }
    }, filled = true)
}

/** The picture itself; a new one comes out of the little cloud that was making it, a changed one melts into place. */
@Composable
fun WidgetTile(w: HomeWidget?, size: String, fresh: Boolean, lift: () -> Float = { 0f }, onClick: (() -> Unit)? = null) {
    val c = Oc.c
    val motion = rememberMotionEnabled()
    val (bw, bh) = Widgets.box(w?.size ?: size)
    // 0 the cloud is at work, 1 the widget has come out of it
    val open = remember(w == null) { Animatable(if (w != null && (!fresh || !motion)) 1f else 0f) }
    val pic = widgetPicture(w)
    LaunchedEffect(pic != null) { if (pic != null && open.value < 1f) open.animateTo(1f, spring(0.62f, 380f)) }
    Box(Modifier.widthIn(max = bw.dp).fillMaxWidth().aspectRatio(bw / bh.toFloat()), contentAlignment = Alignment.Center) {
        val o = open.value
        if (o < 1f) Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = (1f - o * 1.6f).coerceIn(0f, 1f) }.clip(Oc.round(24.dp)).background(c.surface),
            contentAlignment = Alignment.Center,
        ) { MiniCloudIcon(56.dp, MiniMood.Idle) }
        pic?.let {
            Crossfade(it, Modifier.fillMaxSize().then(if (onClick != null) Modifier.tap(scale = 0.98f, onClick = onClick) else Modifier).graphicsLayer {
                val s = (0.6f + 0.4f * o) * (1f + 0.05f * lift())
                scaleX = s; scaleY = s; alpha = (o * 3f).coerceIn(0f, 1f); translationY = -14.dp.toPx() * lift()
                transformOrigin = TransformOrigin.Center
            }, tween(Mo.SMALL), label = "widget") { b -> Image(b, w?.title, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
    }
}

/** Everything about one widget. */
@Composable
fun WidgetSheet(w: HomeWidget, onDismiss: () -> Unit) {
    var drop by remember { mutableStateOf(false) }
    val lift = remember { Animatable(0f) }
    OcSheet(onDismiss, title = w.title) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            WidgetTile(w, w.size, fresh = false, lift = { lift.value })
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) { AddButton(w, lift) }
            Spacer(Modifier.height(16.dp))
            WidgetSettings(w)
            SettingsGroup {
                SettingsRow("Change it in a chat", icon = Ic.Edit, onClick = { onDismiss(); askToChange(w) })
                SettingsRow("Delete", icon = Ic.Trash, titleColor = Oc.c.danger, onClick = { drop = true })
            }
        }
    }
    if (drop) OcDialog("Delete this widget?", { drop = false }, "Delete", { drop = false; onDismiss(); Widgets.delete(w.id) }, danger = true) {
        Txt("If it is on your home screen, its spot there becomes empty.", Modifier.fillMaxWidth(), size = 15.sp, color = Oc.c.textDim, lineHeight = 21.sp)
    }
}

/** A new chat with the words ready: the user says what to change and sends it. */
fun askToChange(w: HomeWidget) = askWidget(I18n.t("Change my widget") + " \"${w.title}\" (${w.path}): ")
fun askWidget(text: String) {
    app.ocmobile.data.ShareInbox.pending.value = app.ocmobile.data.ShareInbox.Shared(text, emptyList())
    Graph.chats.openRequest.value = "route:home"
}

/** What the page lets the user set. Each change is drawn at once. */
@Composable
fun WidgetSettings(w: HomeWidget) {
    if (w.settings.isEmpty()) return
    val c = Oc.c
    var edit by remember { mutableStateOf<String?>(null) }
    SettingsGroup {
        w.settings.forEach { s ->
            val v = w.value(s)
            when (s.type) {
                "switch" -> SettingsRow(s.title, trailing = { OcSwitch(v == "true" || v == "on" || v == "1") { Widgets.set(w.id, s.id, it.toString()) } })
                "color" -> Column(Modifier.fillMaxWidth().background(c.surface).padding(horizontal = 20.dp, vertical = 14.dp)) {
                    Txt(s.title, size = 17.sp, raw = true)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        (s.options.ifEmpty { SWATCHES } + v).filter { it.isNotBlank() }.distinctBy { it.lowercase() }.forEach { hex ->
                            val col = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrNull() ?: return@forEach
                            val on = hex.equals(v, true)
                            Box(Modifier.size(40.dp).tap { Widgets.set(w.id, s.id, hex) }.clip(CircleShape).background(col).border(1.dp, c.border, CircleShape), contentAlignment = Alignment.Center) {
                                if (on) Ico(Ic.Check, tint = if (col.luminance() > 0.5f) Color.Black else Color.White, size = 20.dp)
                            }
                        }
                    }
                }
                else -> SettingsRow(s.title, subtitle = s.labels.getOrNull(s.options.indexOf(v)) ?: v.ifBlank { null }, chevron = true, onClick = { edit = s.id })
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    val s = w.settings.firstOrNull { it.id == edit } ?: return
    if (s.type == "choice") OcDialog(s.title, { edit = null }) {
        Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
            s.options.forEachIndexed { i, o -> ChoiceRow(s.labels.getOrElse(i) { o }, w.value(s) == o, { Widgets.set(w.id, s.id, o); edit = null }) }
        }
    } else {
        var text by remember(s.id) { mutableStateOf(w.value(s)) }
        OcDialog(s.title, { edit = null }, "Save", { Widgets.set(w.id, s.id, text.trim()); edit = null }) {
            OcTextField(text, { text = it.take(300) }, keyboardType = if (s.type == "number") androidx.compose.ui.text.input.KeyboardType.Decimal else androidx.compose.ui.text.input.KeyboardType.Text)
        }
    }
}

private val SWATCHES = listOf("#4a7dfb", "#3f8f6b", "#e5a93d", "#d9594c", "#7b61d9", "#f0eee6", "#141413")

private fun under(w: HomeWidget): String = when {
    w.every <= 0 -> I18n.t(when (w.size) { "small" -> "Small"; "large" -> "Large"; else -> "Wide" })
    w.every % 60 == 0 -> I18n.t("Updates every ${w.every / 60} h")
    else -> I18n.t("Updates every ${w.every} min")
}

@Composable
private fun widgetPicture(w: HomeWidget?): ImageBitmap? {
    val b by produceState<ImageBitmap?>(null, w?.id, w?.version) {
        value = w?.let { withContext(Dispatchers.IO) { BitmapFactory.decodeFile(Widgets.shot(it.id).path)?.asImageBitmap() } }
    }
    return b
}
