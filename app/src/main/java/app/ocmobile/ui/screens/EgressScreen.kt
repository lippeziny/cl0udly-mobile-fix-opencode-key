package app.ocmobile.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.runtime.Egress
import app.ocmobile.runtime.RuntimeState
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.OcSwitch
import app.ocmobile.ui.components.SectionLabel
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.SmallButton
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Mo
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.screenBackdrop
import kotlinx.coroutines.launch

/** Settings → New IP: the exit route for the OpenCode server and the swap that resets a free model's allowance. */
@Composable
fun EgressScreen(nav: Nav) {
    val c = Oc.c
    val p = Graph.prefs
    val st by Egress.state.collectAsState()
    val rt by Graph.runtime.state.collectAsState()
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().screenBackdrop("Egress")) {
        TopBar("New IP", left = { IconBtn(Ic.Back, { nav.pop() }) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            Txt(
                "Free models have a daily allowance per IP. With a route on, the OpenCode server sends its traffic through a local proxy inside this app: when a free model says its limit is used up, the exit IP is swapped and the same message is sent again, so the work goes on.",
                Modifier.padding(horizontal = 20.dp).padding(bottom = 14.dp), size = 15.sp, color = c.textDim, lineHeight = 21.sp,
            )
            SectionLabel("Route")
            SettingsGroup {
                Choice("Exit route", listOf("off" to "Off", "warp" to "Cloudflare WARP", "proxy" to "Free proxy list", "tor" to "Tor"), p.egressPreset) { v ->
                    if (v != p.egressPreset) scope.launch { runCatching { Egress.selectPreset(v) } }
                }
                SettingsRow(
                    "New IP automatically",
                    subtitle = "When a free model hits its limit or gets stuck",
                    icon = Ic.Zap,
                    trailing = { OcSwitch(p.egressAuto) { p.egressAuto = it } },
                )
            }
            Txt(
                "The server restarts when the route changes. WARP needs no account or root; its peer is registered once. A free proxy is tested for a live exit; Tor is installed in Ubuntu the first time.",
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp), size = 13.sp, color = c.textDim, lineHeight = 18.sp,
            )
            SectionLabel("Now")
            SettingsGroup {
                SettingsRow("State", subtitle = when {
                    st.busy -> if (st.phase == "rotating") "Swapping the exit IP…" else "Bringing the route up…"
                    st.phase == "ready" -> "Ready"
                    st.phase == "error" -> "Not ready"
                    p.egressPreset == "off" -> "Off"
                    else -> "Idle"
                }, icon = Ic.Globe)
                if (st.ip.isNotBlank()) SettingsRow(
                    "Exit IP",
                    subtitle = listOfNotNull(st.ip, st.loc.takeIf { it.isNotBlank() }, st.warp.takeIf { it.isNotBlank() }?.let { "warp=$it" }).joinToString(" · "),
                    icon = Ic.Shield,
                )
                if (st.backend.isNotBlank()) SettingsRow("Backend", subtitle = st.backend, icon = Ic.Server)
            }
            if (st.message.isNotBlank()) Txt(st.message, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), size = 13.sp, color = c.warn, lineHeight = 18.sp)
            Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallButton(if (st.busy) "Working…" else "Get a new IP now", {
                    if (!st.busy) scope.launch { runCatching { Egress.rotate() } }
                }, filled = true)
                SmallButton("Re-check", {
                    if (!st.busy) scope.launch { runCatching { Egress.ensureReady() } }
                })
            }
            if (p.egressPreset != "off") Txt(
                if (rt is RuntimeState.Running) "The server is running with this route." else "Start the OpenCode server to use this route.",
                Modifier.padding(horizontal = 20.dp, vertical = 4.dp), size = 13.sp, color = c.textDim, lineHeight = 18.sp,
            )
            SectionLabel("How it works")
            Txt(
                "1. The server talks to 127.0.0.1:${Egress.FRONT_PORT}, a relay in this app.\n" +
                    "2. The relay forwards to the active route: a WARP WireGuard tunnel in user space (wireproxy), an HTTP proxy from a public list, or Tor.\n" +
                    "3. On a limit (429, usage limit, credits) the app brings up a second WARP tunnel on another Cloudflare endpoint, rejects the same /64 and any exit burned in the last 24 h, then switches the relay without restarting the server.",
                Modifier.padding(horizontal = 20.dp, vertical = 6.dp), size = 13.sp, color = c.textDim, lineHeight = 19.sp,
            )
            if (st.log.isNotEmpty()) {
                SectionLabel("Log")
                SettingsGroup {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        st.log.takeLast(14).forEach { line -> Txt(line, size = 12.sp, color = c.textDim, family = Oc.mono, raw = true) }
                    }
                }
            }
        }
    }
}

/** A row with a value; tapping it lists the options under it. */
@Composable
private fun Choice(title: String, options: List<Pair<String, String>>, value: String, onPick: (String) -> Unit) {
    val c = Oc.c
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(c.surface).animateContentSize(tween(Mo.SMALL, easing = Mo.Out))) {
        SettingsRow(title, trailing = { Txt(options.firstOrNull { it.first == value }?.second ?: value, size = 16.sp, color = c.textDim) }, onClick = { open = !open })
        if (open) {
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { (k, label) ->
                    val sel = k == value
                    Box(
                        Modifier.clip(Oc.round(10.dp)).then(if (sel) Modifier.background(c.text) else Modifier.border(1.dp, c.border, Oc.round(10.dp)))
                            .tap { onPick(k); open = false }.padding(horizontal = 14.dp, vertical = 8.dp),
                    ) { Txt(label, size = 15.sp, color = if (sel) c.bg else c.text) }
                }
            }
        }
    }
}
