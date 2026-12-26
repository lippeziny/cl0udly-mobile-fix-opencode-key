package app.ocmobile.ui.components

import app.ocmobile.ui.openIn
import app.ocmobile.ui.theme.Mo

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.delay

/**
 * Code in replies and in the agent's steps: the language (or the file) on top, line numbers down the side, colours
 * from [highlight]. While the agent still types it ([live]) a long one is a window on its last lines with the count
 * going up, so the writing is seen and the chat doesn't run away; done, it opens from its first line.
 */
@Composable
fun CodeBlock(code: String, lang: String = "", modifier: Modifier = Modifier, file: String? = null, live: Boolean = false, start: Int = 1) {
    val c = Oc.c
    val wrap = Graph.prefs.wrapLines
    val text = code.trimEnd('\n')
    val lines = remember(text) { text.lines() }
    // long code opens folded: the first lines and a row to show the rest; opened by hand it stays open while it grows
    var opened by remember { mutableStateOf(false) }
    val all = opened || lines.size <= FOLD_AT
    // prose (a prompt, a list, a letter) in a code block: no numbers, no colors on "1." and quotes, and it
    // wraps, so it reads like text in a box instead of a strip you scroll sideways
    val prose = file == null && lang.lowercase() in PROSE
    // a Markdown document (a cheat sheet, a README): shown laid out, the way it will read; copy still gives the source
    // an unlabelled fence holding a whole Markdown page (headings, tables, bold) is one too: the models often
    // forget to write "md" on it, and then the reader got raw "##" and "**"
    val doc = file?.let { it.endsWith(".md") || it.endsWith(".markdown") } ?: (lang.lowercase() in DOC || (lang.isBlank() && remember(text) { looksLikeMarkdown(text) }))
    val window = live && !prose && !doc && lines.size > LIVE_LINES
    val from = if (window) lines.size - LIVE_LINES else 0
    val shown = when { window -> lines.drop(from).joinToString("\n"); all || live -> text; else -> lines.take(FOLD_KEEP).joinToString("\n") }
    val name = lang.ifBlank { file?.substringAfterLast('.', "").orEmpty() }
    val styled = remember(shown, name, c) { if (prose) AnnotatedString(shown) else highlight(shown, name, c) }
    val numbers = !prose && lines.size > 1
    val shape = Oc.round(16.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(c.codeBg)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp).height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            if (file != null || lang.isNotBlank()) Txt(file?.substringAfterLast('/') ?: languageName(lang), size = 14.sp, color = c.textDim, weight = androidx.compose.ui.text.font.FontWeight.Medium, maxLines = 1, raw = true, modifier = Modifier.weight(1f))
            else Txt("Code", size = 14.sp, color = c.textDim, weight = androidx.compose.ui.text.font.FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f))
            if (live) { if (numbers) Txt("${lines.size} lines", size = 13.sp, color = c.textDim, modifier = Modifier.padding(end = 12.dp)) }
            else { CopyButton(text); CodeMore(text, lang, file) }
        }
        if (doc) Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = if (all) 16.dp else 4.dp)) { Markdown(shown) }
        else Row(Modifier.padding(top = 2.dp, bottom = if (all || live) 16.dp else 4.dp).then(if (window) Modifier.fadeTop(c.codeBg) else Modifier)) {
            // numbers stay put while the code scrolls sideways
            if (numbers) Text(
                (from + start until from + start + 1 + shown.count { it == '\n' }).joinToString("\n"), color = c.textDim.copy(alpha = 0.4f), fontFamily = Oc.mono, fontSize = blockSp(-2), lineHeight = blockLh(),
                textAlign = TextAlign.End, softWrap = false, modifier = Modifier.padding(start = 12.dp, end = 12.dp).widthIn(min = 16.dp),
            )
            val body = @Composable {
                Text(styled, color = c.text, fontFamily = Oc.mono, fontSize = blockSp(0), lineHeight = blockLh(), softWrap = wrap || prose,
                    modifier = Modifier.padding(start = if (numbers) 0.dp else 16.dp, end = 16.dp))
            }
            if (wrap || prose) Box(Modifier.weight(1f)) { body() } else {
                val side = rememberScrollState()
                Box(Modifier.weight(1f).fadeSides(side, c.codeBg).horizontalScroll(side)) { body() }
            }
        }
        if (!all && !live) Row(
            Modifier.fillMaxWidth().tap(scale = 1f) { opened = true }.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Txt("Show all ${lines.size} lines", size = 13.sp, color = c.textDim)
            Spacer(Modifier.width(6.dp))
            Ico(Ic.ChevronDown, tint = c.textDim, size = 16.dp)
        }
    }
}

/** A line that goes on past the edge melts into it, so it reads as "there is more" and not as cut off. */
internal fun Modifier.fadeSides(s: androidx.compose.foundation.ScrollState, bg: Color): Modifier = drawWithContent {
    drawContent()
    val w = 28.dp.toPx()
    val right = ((s.maxValue - s.value) / w).coerceIn(0f, 1f); val left = (s.value / w).coerceIn(0f, 1f)
    if (s.maxValue != Int.MAX_VALUE && right > 0f) drawRect(Brush.horizontalGradient(listOf(bg.copy(alpha = 0f), bg.copy(alpha = right)), size.width - w, size.width), androidx.compose.ui.geometry.Offset(size.width - w, 0f), androidx.compose.ui.geometry.Size(w, size.height))
    if (left > 0f) drawRect(Brush.horizontalGradient(listOf(bg.copy(alpha = left), bg.copy(alpha = 0f)), 0f, w), size = androidx.compose.ui.geometry.Size(w, size.height))
}

/** The lines above the window go up into the block's own colour. */
internal fun Modifier.fadeTop(bg: Color): Modifier = drawWithContent {
    drawContent()
    val h = 34.dp.toPx()
    drawRect(Brush.verticalGradient(listOf(bg, bg.copy(alpha = 0f)), 0f, h), size = androidx.compose.ui.geometry.Size(size.width, h))
}

/** "⋯" on a code block: save it as a file, or open a web page in the preview. */
@Composable
private fun CodeMore(code: String, lang: String, file: String?) {
    val c = Oc.c
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var open by remember { mutableStateOf(false) }
    val ext = file?.substringAfterLast('.', "")?.ifBlank { null } ?: EXT[lang.lowercase()] ?: lang.lowercase().ifBlank { "txt" }
    val save = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(code.toByteArray()) } }
            .onSuccess { Graph.chats.toasts.tryEmit("Saved") }.onFailure { Graph.chats.toasts.tryEmit("Couldn't save the file") }
    }
    val web = ext in setOf("html", "htm", "svg")
    Box {
        Box(Modifier.size(40.dp).clip(Oc.pill).tap(scale = 0.9f) { open = true }, contentAlignment = Alignment.Center) {
            Ico(Ic.More, tint = c.textDim, size = 18.dp, contentDescription = app.ocmobile.data.I18n.t("More"))
        }
        if (open) androidx.compose.ui.window.Popup(alignment = Alignment.TopEnd, offset = androidx.compose.ui.unit.IntOffset(0, 110), onDismissRequest = { open = false },
            properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
            val shape = RoundedCornerShape(18.dp)
            Column(Modifier.width(220.dp).clip(shape).background(c.surface).border(1.dp, c.border, shape).padding(vertical = 6.dp)) {
                @Composable fun item(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, act: () -> Unit) = Row(
                    Modifier.fillMaxWidth().tap(scale = 1f) { open = false; act() }.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { Ico(icon, tint = c.text, size = 20.dp); Spacer(Modifier.width(16.dp)); Txt(label, size = 16.sp) }
                item(Ic.Download, "Save as file") { save.launch(file?.substringAfterLast('/') ?: "snippet.$ext") }
                if (web) item(Ic.Eye, "Open in preview") {
                    val b64 = android.util.Base64.encodeToString(code.toByteArray(), android.util.Base64.NO_WRAP)
                    Graph.chats.openRequest.value = "route:preview:data:" + (if (ext == "svg") "image/svg+xml" else "text/html") + ";base64," + b64
                }
                item(Ic.Diff, if (Graph.prefs.wrapLines) "Don't wrap lines" else "Wrap long lines") { Graph.prefs.wrapLines = !Graph.prefs.wrapLines }
                item(Ic.Share, "Share") {
                    val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, code)
                    ctx.openIn(android.content.Intent.createChooser(i, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
    }
}

private val EXT = mapOf(
    "kotlin" to "kt", "python" to "py", "javascript" to "js", "typescript" to "ts", "bash" to "sh", "shell" to "sh", "ruby" to "rb",
    "rust" to "rs", "markdown" to "md", "yaml" to "yml", "csharp" to "cs", "c++" to "cpp", "golang" to "go",
)

private const val FOLD_AT = 40
private const val FOLD_KEEP = 24
/** How much of a long block is seen while it is being typed. */
private const val LIVE_LINES = 16

/**
 * Copy that answers in place: the icon turns into a check with a short tick under the finger and turns
 * back after a moment. No toast on top of it (Android 13+ shows its own clipboard note already).
 */
@Composable
fun CopyButton(text: String, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 40.dp, iconSize: androidx.compose.ui.unit.Dp = 18.dp, tint: Color = Oc.c.textDim) {
    val clip = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(done) { if (done) { delay(1400); done = false } }
    Box(
        modifier.size(size).clip(Oc.pill).tap(scale = 0.9f) {
            clip.setText(AnnotatedString(text)); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); done = true
            copiedNote()
        },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(done, label = "copy", transitionSpec = {
            (fadeIn(tween(Mo.TAP, easing = Mo.Out)) + scaleIn(tween(Mo.SMALL, easing = Mo.Out), initialScale = 0.6f)) togetherWith (fadeOut(tween(Mo.TAP, easing = Mo.Out)) + scaleOut(tween(Mo.TAP, easing = Mo.Out), targetScale = 0.6f))
        }) { d -> Ico(if (d) Ic.Check else Ic.Copy, tint = if (d) Oc.c.ok else tint, size = iconSize, contentDescription = if (d) "Copied" else "Copy") }
    }
}

/** Asks a screen to open something it owns (the chat opens its model picker when [pickModel] grows). */
object UiRequests {
    var pickModel by mutableStateOf(0)
}

/** Android 13+ confirms a copy itself; before that a toast does, so the two never show at once. */
fun copiedNote() { if (android.os.Build.VERSION.SDK_INT < 33) Graph.chats.toasts.tryEmit("Copied") }

/**
 * A file edit as in a code review: the file and +added −removed on top, the old and new line numbers
 * down the side, added lines green and removed ones red, the code itself highlighted.
 */
@Composable
fun DiffView(diff: String, file: String? = null) {
    val c = Oc.c
    val rows = remember(diff) { parseDiff(diff) }
    val name = file ?: rows.firstNotNullOfOrNull { it.file }
    val lang = name?.substringAfterLast('.', "").orEmpty()
    val added = rows.count { it.kind == '+' }
    val removed = rows.count { it.kind == '-' }
    var all by remember(diff) { mutableStateOf(rows.size <= 80) }
    val shape = Oc.round(16.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(c.codeBg)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Txt(name?.substringAfterLast('/') ?: "changes", size = 14.sp, color = c.textDim, weight = androidx.compose.ui.text.font.FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f, fill = false).padding(vertical = 10.dp))
                Spacer(Modifier.width(10.dp))
                if (added > 0) Txt("+$added", size = 13.sp, color = c.ok, family = Oc.mono)
                if (added > 0 && removed > 0) Spacer(Modifier.width(6.dp))
                if (removed > 0) Txt("−$removed", size = 13.sp, color = c.danger, family = Oc.mono)
            }
            CopyButton(rows.filter { it.kind != '-' && it.kind != '@' }.joinToString("\n") { it.text })
        }
        val shown = if (all) rows else rows.take(60)
        val side = rememberScrollState()
        // a changed line is coloured across the whole block, not only as far as its text goes
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().fadeSides(side, c.codeBg)) {
            val full = maxWidth
            Box(Modifier.horizontalScroll(side)) { Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max).widthIn(min = full).padding(top = 2.dp, bottom = 10.dp)) {
                shown.forEach { r ->
                    if (r.kind == '@') {
                        Text("⋯", color = c.textDim.copy(alpha = 0.6f), fontFamily = Oc.mono, fontSize = codeSp(12), lineHeight = codeLh(), modifier = Modifier.padding(start = 14.dp, top = 2.dp, bottom = 2.dp))
                        return@forEach
                    }
                    val (bg, mark) = when (r.kind) {
                        '+' -> c.ok.copy(alpha = .13f) to c.ok
                        '-' -> c.danger.copy(alpha = .13f) to c.danger
                        else -> Color.Transparent to c.textDim
                    }
                    Row(Modifier.fillMaxWidth().background(bg)) {
                        Text(r.num?.toString().orEmpty(), color = c.textDim.copy(alpha = 0.45f), fontFamily = Oc.mono, fontSize = codeSp(12), lineHeight = codeLh(),
                            textAlign = TextAlign.End, softWrap = false, modifier = Modifier.width(36.dp).padding(end = 6.dp))
                        if (app.ocmobile.Graph.prefs.diffSigns) Text(if (r.kind == ' ') " " else r.kind.toString().replace('-', '−'), color = mark, fontFamily = Oc.mono, fontSize = codeSp(12), lineHeight = codeLh(), softWrap = false, modifier = Modifier.width(14.dp))
                        Text(remember(r.text, lang, c) { highlight(r.text, lang.ifBlank { "code" }, c) }, color = c.text, fontFamily = Oc.mono, fontSize = codeSp(12), lineHeight = codeLh(), softWrap = false, modifier = Modifier.padding(end = 14.dp))
                    }
                }
            } }
        }
        if (!all) Row(
            Modifier.fillMaxWidth().tap(scale = 1f) { all = true }.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Txt("Show all ${rows.size} lines", size = 13.sp, color = c.textDim)
            Spacer(Modifier.width(6.dp))
            Ico(Ic.ChevronDown, tint = c.textDim, size = 16.dp)
        }
    }
}

/** One line of a unified diff: '+', '-', ' ' or '@' (a gap between hunks), with the line number in the new file (old for removed). */
internal class DiffRow(val kind: Char, val text: String, val num: Int?, val file: String? = null)

internal fun parseDiff(diff: String): List<DiffRow> {
    val out = ArrayList<DiffRow>()
    var old = 0; var new = 0
    var file: String? = null
    val hunk = Regex("""^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@""")
    diff.lineSequence().take(2000).forEach { l ->
        when {
            l.startsWith("+++ ") -> file = l.removePrefix("+++ ").removePrefix("b/").trim().takeIf { it != "/dev/null" } ?: file
            l.startsWith("--- ") || l.startsWith("diff ") || l.startsWith("index ") || l.startsWith("Index:") || l.startsWith("====") -> {} // i18n-ignore
            l.startsWith("@@") -> {
                hunk.find(l)?.let { old = it.groupValues[1].toInt(); new = it.groupValues[2].toInt() }
                if (out.isNotEmpty()) out.add(DiffRow('@', "", null))
            }
            l.startsWith("+") -> out.add(DiffRow('+', l.drop(1), new++, file))
            l.startsWith("-") -> out.add(DiffRow('-', l.drop(1), old++, file))
            l.startsWith("\\") -> {}
            else -> { out.add(DiffRow(' ', l.removePrefix(" "), new++, file)); old++ }
        }
    }
    return out
}

/** Code and diff text follows Settings → Layout → Code text size: [base] is its size at "Normal". */
internal fun codeSp(base: Int) = (base + ((app.ocmobile.Graph.prefs.codeSize.toIntOrNull() ?: 12) - 12)).sp
/** Code in a reply reads from arm's length: 15 sp at the default size, airy lines; the diff view stays denser. */
private fun blockSp(delta: Int) = (15 + delta + ((app.ocmobile.Graph.prefs.codeSize.toIntOrNull() ?: 12) - 12)).sp
private fun blockLh() = ((15 + ((app.ocmobile.Graph.prefs.codeSize.toIntOrNull() ?: 12) - 12)) * 3 / 2).sp

/** Fences that hold words, not code. */
private val PROSE = setOf("", "text", "txt", "plain", "plaintext", "prompt")

/** Two or more kinds of Markdown marks (a heading, a table, bold, a quote, a list, inline code): a document, not code. */
internal fun looksLikeMarkdown(t: String): Boolean {
    val lines = t.lines()
    val kinds = listOf(
        lines.any { Regex("^#{1,6} \\S").containsMatchIn(it) },
        lines.any { Regex("^\\|?\\s*:?-{3,}:?\\s*\\|").containsMatchIn(it.trim()) },
        Regex("\\*\\*[^*\\n]+\\*\\*").containsMatchIn(t),
        lines.any { it.startsWith("> ") },
        lines.count { Regex("^\\s*([-*] |\\d+\\. )\\S").containsMatchIn(it) } >= 2,
        Regex("`[^`\\n]+`").containsMatchIn(t),
    )
    return kinds.count { it } >= 2
}

/** Fences that hold a Markdown document. */
private val DOC = setOf("md", "markdown", "mdx")

internal fun codeLh() = ((app.ocmobile.Graph.prefs.codeSize.toIntOrNull() ?: 12) * 19 / 12).sp
