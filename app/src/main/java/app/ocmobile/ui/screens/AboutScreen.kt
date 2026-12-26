package app.ocmobile.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.ocmobile.BuildConfig
import app.ocmobile.Graph
import app.ocmobile.data.Haptics
import app.ocmobile.data.I18n
import app.ocmobile.data.Updater
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.MiniCloudIcon
import app.ocmobile.ui.components.MiniMood
import app.ocmobile.ui.components.OcSwitch
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.SectionLabel
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.riseIn
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.openLink
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.MarkFamily
import app.ocmobile.ui.theme.MarkTracking
import app.ocmobile.ui.theme.Mo
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.rememberMotionEnabled
import app.ocmobile.ui.theme.screenBackdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object Links {
    const val ALMOST = "https://almost-apps.vercel.app/en"
    const val SITE = "$ALMOST/download/cl0udly"
    const val TELEGRAM = "https://t.me/almost_offi"
    const val GITHUB = "https://github.com/mistqkw/cl0udly-mobile"
}

/**
 * About, laid out like the one in f0to: the name large, its version, one thing worth knowing in plain words, then
 * the rows, the licences and the workshop's sign at the very end.
 */
@Composable
fun AboutScreen(nav: Nav) {
    val c = Oc.c
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().screenBackdrop("MoreScreens5")) {
        TopBar(left = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Ic.Back, { nav.pop() })
                Txt("About", Modifier.padding(start = 10.dp), size = 18.sp, weight = FontWeight.SemiBold, maxLines = 1)
            }
        })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            Column(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BigName(Modifier.weight(1f))
                    // the cloud you know from the home screen; how often it was petted is behind it
                    Box(Modifier.tap { nav.push(Route.MascotSettings) }.padding(6.dp)) { MiniCloudIcon(68.dp, MiniMood.Idle) }
                }
                val oc = Graph.prefs.opencodeVersion
                Txt(
                    I18n.t("Version") + " " + BuildConfig.VERSION_NAME + if (oc.isNotBlank()) ", OpenCode $oc" else "",
                    Modifier.padding(top = 8.dp).riseIn(1), size = 14.sp, color = c.textDim, raw = true,
                )
                Column(Modifier.padding(top = 26.dp).riseIn(2)) {
                    Txt("No server in the middle", size = 21.sp, weight = FontWeight.SemiBold, lineHeight = 27.sp)
                    Txt(
                        "Chats, files and keys are kept on this phone. A message goes straight to the provider of the model you picked. We see none of it.",
                        Modifier.padding(top = 6.dp), size = 15.sp, color = c.textDim, lineHeight = 22.sp,
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
            SettingsGroup(Modifier.riseIn(3)) {
                SettingsRow("What's new", icon = Ic.Sparkle, onClick = { app.ocmobile.ui.components.WhatsNewUi.open = true })
                val upd by Updater.state.collectAsState()
                SettingsRow(
                    "Check for updates", icon = Ic.Download,
                    subtitle = when (val u = upd) {
                        is Updater.State.Checking -> "Checking GitHub…"
                        is Updater.State.UpToDate -> "You're on the newest version"
                        is Updater.State.Available -> "${u.r.name} is out. Tap to install"
                        is Updater.State.Downloading -> "Downloading ${(u.progress * 100).toInt()}%"
                        is Updater.State.Installing -> "Installing…"
                        is Updater.State.Failed -> u.message
                        else -> null
                    },
                    onClick = {
                        if (upd !is Updater.State.Available) Updater.check()
                        app.ocmobile.ui.components.UpdateUi.open.value = true
                    },
                )
                SettingsRow("Check automatically", icon = Ic.Refresh, trailing = { OcSwitch(Graph.prefs.updateAuto) { Graph.prefs.updateAuto = it } })
            }
            SectionLabel("Where to find us")
            SettingsGroup(Modifier.riseIn(4)) {
                SettingsRow("Website", icon = Ic.Globe, onClick = { ctx.openLink(Links.SITE) })
                SettingsRow("Telegram channel", icon = Ic.Chat, onClick = { ctx.openLink(Links.TELEGRAM) })
                SettingsRow("Source on GitHub", icon = Ic.GitHub, onClick = { ctx.openLink(Links.GITHUB) })
                SettingsRow("OpenCode documentation", icon = Ic.External, onClick = { ctx.openLink("https://opencode.ai/docs") })
                SettingsRow("OpenCode Go console", icon = Ic.External, onClick = { ctx.openLink("https://opencode.ai/console") })
            }
            SectionLabel("Licences")
            Txt(
                "cl0udly is free software under the GNU GPL, version 3 or later. It comes with no warranty. An unofficial client for OpenCode (MIT). It carries proot and libtalloc from the Termux packages (GPL-2.0, LGPL-3.0) and downloads Ubuntu Base 24.04 on the first run. The fonts typ0, Source Serif 4 and JetBrains Mono are under the SIL Open Font License.",
                Modifier.padding(horizontal = 24.dp), size = 14.sp, color = c.textDim, lineHeight = 20.sp,
            )
            Pill("Copy details for a bug report", {
                (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText("cl0udly", bugDetails()))
                app.ocmobile.ui.components.copiedNote()
            }, Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp).fillMaxWidth(), filled = false)
            MadeByAlmost(Modifier.padding(top = 20.dp).align(Alignment.CenterHorizontally)) { ctx.openLink(Links.ALMOST) }
        }
    }
}

/** "cl0udly", its letters rising one after another as the page opens; a tap turns the zero over like a coin. */
@Composable
private fun BigName(modifier: Modifier = Modifier) {
    val c = Oc.c
    val motion = rememberMotionEnabled()
    val scope = rememberCoroutineScope()
    val word = "cl0udly"
    val rise = remember { List(word.length) { Animatable(if (motion) 0f else 1f) } }
    val coin = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.forEachIndexed { i, a -> launch { a.animateTo(1f, tween(Mo.SCREEN, delayMillis = 28 * i, easing = Mo.Out)) } } }
    Row(modifier.tap(scale = 1f) {
        if (motion && !coin.isRunning) scope.launch { Haptics.tick(); coin.animateTo(360f, spring(0.62f, Spring.StiffnessLow)); coin.snapTo(0f) }
    }.clearAndSetSemantics { contentDescription = word }) {
        word.forEachIndexed { i, ch ->
            Text(
                ch.toString(),
                Modifier.graphicsLayer {
                    val k = rise[i].value
                    alpha = k; translationY = (1f - k) * 14.dp.toPx()
                    if (ch == '0') { rotationY = coin.value; cameraDistance = 10f * density }
                },
                color = c.text, fontSize = 50.sp, lineHeight = 56.sp, fontFamily = MarkFamily, letterSpacing = MarkTracking.em, maxLines = 1,
            )
        }
    }
}

/**
 * The workshop's sign, "made by almost", the last letter pale as in the mark itself. The letter is written last:
 * when the sign first comes into view it drops into its place with a light tick of the phone.
 */
@Composable
fun MadeByAlmost(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Oc.c
    val motion = rememberMotionEnabled()
    val t = remember { Animatable(if (motion) 0f else 1f) }
    var seen by remember { mutableStateOf(!motion) }
    val screen = LocalWindowInfo.current.containerSize.height
    LaunchedEffect(seen) { if (seen && t.value < 1f) { delay(260); Haptics.tick(); t.animateTo(1f, spring(0.55f, 700f)) } }
    Row(
        modifier.onGloballyPositioned { if (!seen && it.boundsInWindow().let { b -> b.height > 0 && b.bottom < screen }) seen = true }
            .clip(Oc.pill).tap(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp).clearAndSetSemantics { contentDescription = "made by almost" }, // i18n-ignore
        horizontalArrangement = Arrangement.Center,
    ) {
        Text("made by almos", color = c.text, fontSize = 17.sp, fontFamily = MarkFamily, letterSpacing = MarkTracking.em) // i18n-ignore
        Text(
            "t",
            Modifier.graphicsLayer { val k = t.value; alpha = (k * 1.4f).coerceIn(0f, 1f); translationY = -(1f - k) * 12.dp.toPx() },
            color = c.text.copy(alpha = if (c.isDark) 0.4f else 0.32f), fontSize = 17.sp, fontFamily = MarkFamily, letterSpacing = MarkTracking.em,
        )
    }
}

/** What a report needs and nothing about you: versions, the phone, the server's state. Always in English. */
private fun bugDetails(): String = buildString {
    appendLine("cl0udly ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})") // i18n-ignore
    appendLine("Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}), ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, ${android.os.Build.SUPPORTED_ABIS.firstOrNull()}") // i18n-ignore
    appendLine("OpenCode ${Graph.prefs.opencodeVersion.ifBlank { "not installed" }}, server ${Graph.runtime.state.value.javaClass.simpleName}, crashes lately ${Graph.runtime.recentCrashes}, compatibility mode ${Graph.prefs.noSeccomp}") // i18n-ignore
    appendLine("Free space ${Graph.paths.rootfs.parentFile?.usableSpace?.div(1_000_000) ?: "?"} MB, language ${I18n.code}") // i18n-ignore
}
