package app.ocmobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.api.Part
import app.ocmobile.api.long
import app.ocmobile.api.obj
import app.ocmobile.api.str
import app.ocmobile.data.AppControl
import app.ocmobile.data.I18n
import app.ocmobile.data.PhoneBridge
import app.ocmobile.ui.screens.spots
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.rememberMotionEnabled

/** Which of [AppControl]'s tools a call is, whoever's server ran it: this phone's ("phone_…") or a computer's ("cl0udly_…"). */
fun appTool(name: String?): String? = name?.substringAfter('_', "")?.takeIf { it in AppControl.TOOLS && (name.startsWith("${PhoneBridge.NAME}_") || name.startsWith("cl0udly_")) }

/** A call that shows as a settings row in the chat (reading the list is an ordinary step). */
fun isAppRow(p: Part) = p.type == "tool" && appTool(p.raw.str("tool")).let { it == AppControl.CHANGE || it == AppControl.SHOW }

/**
 * What the agent changed or showed in the app, as rows of the real settings: the name, the way to it and a live
 * switch, so the change is seen, understood and undone in one place. A tap on the name opens the screen itself.
 * Calls in a row share one card; the same setting twice stays once.
 */
@Composable
fun AppSettingsCard(parts: List<Part>) {
    val rows = parts.mapNotNull { p -> p.raw.obj("state")?.obj("input")?.let { i -> (i.str("setting") ?: i.str("what"))?.takeIf { it.isNotBlank() } }?.let { it to p } }
        .associate { (key, p) -> (AppControl.setting(key)?.id ?: AppControl.place(key) ?: key) to p }
    // a name the app doesn't know: the agent got the list back and tries again, there is nothing to show
    val known = rows.filter { (key, p) -> AppControl.setting(key) != null || AppControl.place(key) != null || !p.here() }
    if (known.isEmpty()) return
    Column(Modifier.padding(top = 4.dp, bottom = 10.dp).fillMaxWidth().clip(Oc.round(20.dp)), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        known.forEach { (key, p) -> androidx.compose.runtime.key(key) { AppRow(key, p) } }
    }
}

/** The call ran against this very app: its switch is live. One from a computer's chat only tells what was set there. */
private fun Part.here() = raw.str("tool").orEmpty().startsWith("${PhoneBridge.NAME}_") && !Graph.devices.isRemote

@Composable
private fun AppRow(key: String, p: Part) {
    val c = Oc.c
    val state = p.raw.obj("state")
    val status = state?.str("status")
    val said = state?.str("output") ?: state?.str("error") ?: ""
    val s = AppControl.setting(key)
    val place = s?.place ?: AppControl.place(key)
    val here = p.here()
    val asked = state?.obj("input")?.str("value")?.let { v -> if (s != null) AppControl.value(s, v) else v }
    val waits = here && s != null && asked != null && (status == "running" || status == "pending") && s.careful(asked) != null
    val refused = "didn't agree" in said // i18n-ignore
    val open: (() -> Unit)? = if (here && place != null) ({ Graph.chats.openRequest.value = "route:place:$place" }) else null

    // a change made just now is seen happening: the switch starts from where it was and goes over
    val before = remember(p.id) {
        val fresh = System.currentTimeMillis() - (state?.obj("time")?.long("end") ?: 0) < 4_000
        if (s != null && fresh && s.options == null && said.startsWith("Done")) if (s.get() == "on") "off" else "on" else null
    }
    val motion = rememberMotionEnabled()
    var arrived by remember(p.id) { mutableStateOf(before == null || !motion) }
    LaunchedEffect(p.id) { if (!arrived) { kotlinx.coroutines.delay(280); arrived = true } }

    Column(Modifier.fillMaxWidth().background(c.surface).padding(bottom = 2.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).then(if (open != null) Modifier.tap(scale = 0.98f, onClick = open) else Modifier).padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Ico(spots.firstOrNull { it.title == place }?.icon ?: Ic.Settings, tint = c.text, size = 22.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Txt(s?.title ?: place ?: key, size = 16.sp)
                    val under = when {
                        waits -> I18n.t("Waiting for your OK")
                        refused -> I18n.t("Left as it was")
                        !here -> I18n.t("On the computer")
                        else -> AppControl.path(place!!)
                    }
                    Txt(under, size = 13.sp, color = c.textDim, raw = true, modifier = Modifier.padding(top = 2.dp))
                }
            }
            when {
                !here -> asked?.let { Txt(s?.label(it) ?: it, size = 15.sp, color = c.textDim) }
                s == null -> Ico(Ic.ChevronRight, tint = c.textDim, size = 20.dp)
                s.options == null -> OcSwitch((if (arrived) s.get() else before) == "on") { s.set(if (it) "on" else "off") }
                !s.short() -> Choice(s)
            }
        }
        if (here && s != null && s.short()) Segmented(s.values, s.get(), { s.set(it) }, Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp))
    }
}

/** Two or three short words fit side by side; more of them open as a list. */
private fun AppControl.Setting.short() = options != null && options.size <= 3 && options.all { I18n.t(it.second).length <= 11 }

/** The value in use on a button; the rest of them open in the app's own picker. */
@Composable
private fun Choice(s: AppControl.Setting) {
    var open by remember { mutableStateOf(false) }
    SmallButton(s.label(s.get()), { open = true })
    if (open) PickerFrame(s.title, { open = false }, skipHalf = false) {
        s.values.forEach { (v, label) -> PickRow(label, { s.set(v); open = false }, selected = v == s.get()) }
    }
}
