package app.ocmobile.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Mo
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.rememberMotionEnabled
import kotlinx.coroutines.launch

/** One thing a version brought: an icon, a short name and a line saying what it does for you. */
class Feature(val icon: ImageVector, val title: String, val text: String)

/** The features of each version for [WhatsNewPage]; older versions only have plain lines in WhatsNew.notes. */
object WhatsNewFeatures {
    val byVersion: Map<String, List<Feature>> by lazy {
        mapOf(
            "0.0.5 beta-1" to listOf(
                Feature(Ic.Phone, "It makes Android apps", "Install the kit in Settings, OpenCode, Local server, then describe an app or a game. The agent builds an APK right on the phone, and you install it. This is the first version of it"),
                Feature(Ic.Chart, "Long tasks use fewer tokens", "Old command output is shortened before it is sent again. The chat itself keeps everything"),
                Feature(Ic.Clock, "A time limit for commands", "A command that hangs is stopped after 10 minutes, and the agent goes on. Change the limit in Settings, Sub-agents"),
                Feature(Ic.Key, "Providers with the Anthropic format", "Custom provider in Providers now takes them too: paste the address and the key"),
                Feature(Ic.FontSize, "A typeface of our own", "typ0, drawn by us, in the whole app"),
                Feature(Ic.Check, "Fixed", "A crash after opening many chats, an error when you edited a message while the reply was still going, limits that disappeared on mobile data, a hint that ran under the microphone"),
            ),
            "0.0.4 beta-6" to listOf(
                Feature(Ic.Sections, "Widgets for your home screen", "Say what you want to see there, and the agent makes it: a habit to tick off, the weather, days until something. One tap puts it on the home screen. They have settings, and come in packs"),
                Feature(Ic.Wrench, "It fixes itself", "When a mistake in the settings, a broken file or a full phone stops the server, cl0udly finds the cause, repairs it and starts again. Your chats and files stay"),
                Feature(Ic.Zap, "Starts faster", "Your chats and models are there as soon as the app opens, and the server is ready sooner. A start that hangs is caught within a minute"),
                Feature(Ic.Refresh, "Free models step in for each other", "When one runs out or doesn't answer, the next one goes on from the same place"),
                Feature(Ic.Plus, "Ask it to add things", "\"Add this connector\", \"make me a command for this\", \"the model is missing\": the agent sets it up in the chat, and it works from the next message"),
                Feature(Ic.Key, "OpenCode Go in one sign-in", "Go and Zen in Providers open the guided sign-in, and one key turns on both"),
                Feature(Ic.Check, "Fixed", "A crash while the server was still starting. If the app does close, it opens again by itself"),
            ),
            "0.0.4 beta-4" to listOf(
                Feature(Ic.Sparkle, "What to do next", "When the work is done, the cloud sits on the input and offers the next step. The arrow sends it, a tap on the cloud shows another, or just type your own"),
                Feature(Ic.Image, "Games and pages in the chat", "A picture, the name and one button: Play or Open"),
                Feature(Ic.Eye, "A new preview", "The page takes the whole screen. When something breaks on it, one tap asks the agent to fix it"),
                Feature(Ic.Shield, "Replies start on more phones", "A first load that was cut off heals itself, and Xiaomi, Infinix and others get a button to their Autostart page"),
                Feature(Ic.Check, "The plan in the chat", "While the agent works you see what is done, what it is on and what is left"),
                Feature(Ic.Menu, "Shorter menus", "Copy, select and share side by side on a message, the rare things under More. Chats show their time and go by days"),
                Feature(Ic.Wrench, "Fixed", "Replies that never started, a black screen instead of a game, a bar over selected text that covered half the screen, Reply and Read aloud wiping what you had copied, the first start waiting for a 30 MB download"),
            ),
            "0.0.4 beta-3" to listOf(
                Feature(Ic.Sliders, "Ask for a setting", "\"Make the text bigger\", \"turn on the dark theme\": cl0udly changes its own settings, and the switch is right in the chat"),
                Feature(Ic.Code, "Watch it write", "A file appears line by line while the agent writes it. Code has clear colors, and tables fit the screen"),
                Feature(Ic.Search, "Find in chat", "Search inside the open chat and step between the places. It's in ⋯"),
                Feature(Ic.Share, "A chat as a file", "The whole chat in Markdown, to keep or to send"),
                Feature(Ic.Sparkle, "Softer to the touch", "Switches, choices and dialogs move and feel better, and About is new"),
                Feature(Ic.Scroll, "Long chats go on by themselves", "When a provider says a request is too big, the chat is shortened and the task continues"),
                Feature(Ic.Folder, "Several files at once", "Hold a file in Files, pick more, then delete or share them together"),
                Feature(Ic.Refresh, "Restart a bot", "One button in Integrations, and the agent restarts it itself after changing its code"),
                Feature(Ic.ArrowUp, "Enter sends", "With a keyboard connected. Settings, Enter key changes it"),
                Feature(Ic.Clock, "Weekly tasks on your day", "Pick the day, and a task starts the server itself if it sleeps"),
                Feature(Ic.Check, "Fixed", "Messages lost when you left a chat, a chat that went quiet after Stop, the server restarting while it was busy, signing in to OpenCode that never finished, long commands cut off after two minutes, downloads starting over, iPhone photos, chess on a wide screen, crashes in Artifacts and the memory graph"),
            ),
            "0.0.4 beta-2" to listOf(
                Feature(Ic.Globe, "Your own language", "Didn't find yours? In Settings, Language the agent translates the app in a chat"),
                Feature(Ic.Wrench, "Problems fixed in a chat", "Tell the agent what's wrong: it fixes the server's setup itself or writes the report for you"),
                Feature(Ic.Chart, "Reply speed", "Tokens a second and the wait for the first word, under every reply"),
                Feature(Ic.Key, "Your saved keys", "Every key you've entered, shown after the phone's lock"),
                Feature(Ic.Shield, "Safer", "The agent asks before it reads your clipboard or opens a link"),
                Feature(Ic.Check, "Fixed", "Reading aloud that didn't stop, notifications that stayed, plan steps, helper cards you couldn't hide, the server restarting on some phones, the thinking level resetting, the models hint with a provider connected"),
            ),
            "0.0.4 beta-1" to listOf(
                Feature(Ic.Sparkle, "Think deeper", "Under a reply, ⋯ asks the same again at the model's deepest thinking"),
                Feature(Ic.Chart, "Your plan's limits", "ChatGPT, Claude, Copilot and Go show their own numbers for the model in use"),
                Feature(Ic.Menu, "Quieter and simpler", "Fewer colors, cleaner menus, and everything in the language you chose"),
                Feature(Ic.Back, "Back follows your finger", "Swipe back and the screen moves with you, the side menu too"),
                Feature(Ic.Drive, "Storage", "See what takes space and clear it in one tap. cl0udly tells you when it grows past 3 GB"),
                Feature(Ic.Folder, "A folder for each chat", "What you send and what the agent makes stay with their chat and go with it"),
                Feature(Ic.Waveform, "Voice mode", "One quiet shape that listens, thinks and talks"),
                Feature(Ic.Terminal, "Files and Terminal", "Look through everything in Ubuntu and run commands yourself, in OpenCode settings"),
                Feature(Ic.Clock, "Questions don't stall a task", "No answer in 10 minutes and the agent picks the best option itself"),
                Feature(Ic.Check, "Fixes", "Saving several files, menus that showed the chat through them, screens that blinked after back, photo crop, big files"),
            ),
        )
    }
}

/** A version with a name of its own: shown big instead of "What's new". */
val WhatsNewHeadline = mapOf("0.0.4 beta-2" to "Mega Bug Fix")

/** "What's new" opened by hand from About: shows the newest version's page again. */
object WhatsNewUi { var open by androidx.compose.runtime.mutableStateOf(false) }

/**
 * What's new after an update, in the almost way: the version's sign (a ball of dots with a moon on its ring) on
 * top, the version, then plain lines, a name and what it does, and one button at the bottom. No colors, no tiles.
 */
@Composable
fun WhatsNewPage(version: String, features: List<Feature>, onDone: () -> Unit) {
    val c = Oc.c
    val scope = rememberCoroutineScope()
    val motion = rememberMotionEnabled()
    val enter = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(Mo.SCREEN, easing = Mo.Out)) }
    fun close() = scope.launch { if (motion) enter.animateTo(0f, tween(Mo.SMALL, easing = Mo.Out)); onDone() }
    BackHandler { close() }
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = enter.value }.background(c.bg)
            .clickable(remember { MutableInteractionSource() }, null) {},
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 140.dp)
                .graphicsLayer { translationY = (1f - enter.value) * 24.dp.toPx() },
        ) {
            OrbitMark(Modifier.fillMaxWidth().height(260.dp).riseIn(0), dot = c.text.copy(alpha = 0.62f), line = c.text.copy(alpha = 0.16f))
            Txt(version, Modifier.riseIn(0), size = 14.sp, color = c.textDim, raw = true)
            Spacer(Modifier.height(4.dp))
            val headline = WhatsNewHeadline[version]
            if (headline != null) Txt(headline, Modifier.riseIn(0), size = 44.sp, weight = FontWeight.SemiBold, lineHeight = 48.sp, raw = true)
            else Txt("What's new", Modifier.riseIn(0), size = 30.sp, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(26.dp))
            features.forEachIndexed { i, f ->
                Column(Modifier.fillMaxWidth().padding(bottom = 20.dp).riseIn(i + 1, 12.dp)) {
                    Txt(f.title, size = 16.sp, weight = FontWeight.Medium, lineHeight = 21.sp)
                    Spacer(Modifier.height(2.dp))
                    Txt(f.text, size = 15.sp, color = c.textDim, lineHeight = 21.sp)
                }
            }
        }
        // the button stays at the thumb, the list fades out under it on the page's own color
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(0f to c.bg.copy(alpha = 0f), 0.35f to c.bg, 1f to c.bg))
                .navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 36.dp, bottom = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Pill("Got it", { close() }, Modifier.widthIn(max = 512.dp).fillMaxWidth().riseIn(features.size + 1))
        }
    }
}
