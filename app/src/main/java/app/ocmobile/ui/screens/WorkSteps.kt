package app.ocmobile.ui.screens

import app.ocmobile.ui.theme.Mo

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.api.Part
import app.ocmobile.api.arr
import app.ocmobile.api.long
import app.ocmobile.api.obj
import app.ocmobile.api.str
import app.ocmobile.ui.components.CodeBlock
import app.ocmobile.ui.components.fadeSides
import app.ocmobile.ui.components.fadeTop
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.Spinner
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import kotlinx.serialization.json.JsonObject

/*
 * The agent's work like in Claude Code: one summary line ("Ran 2 commands, edited count.sh +3 −1 ›"),
 * tap for the steps themselves, one under another on a thin line: an icon and plain words for each, and a tap
 * opens what is behind it: the command with its output, the file, the change, the thought. A running command shows right away, as a live terminal under the summary.
 */

@Composable
internal fun StepsTimeline(parts: List<Part>, running: Boolean, onImage: (String) -> Unit) {
    val c = Oc.c
    var open by remember { mutableStateOf(false) }
    // the steps are done and the answer starts (or the reply ends): whatever was opened while they ran folds
    // back, so the text is what's on screen; a tap opens them again, and then they stay open
    var wasRunning by remember { mutableStateOf(running) }
    LaunchedEffect(running) {
        if (wasRunning && !running) open = false
        wasRunning = running
    }
    val now = if (running) parts.lastOrNull { it.statusOf().let { s -> s == "running" || s == "pending" } } else null
    // a file being written is shown as it goes (WritingCard); one that was finished before the chat was opened isn't replayed
    val folded = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    val seen = remember { HashSet<String>().apply { parts.forEach { p -> if (p.statusOf() == "completed" || p.statusOf() == "error") add(p.id) } } }
    val writing = app.ocmobile.ui.components.fileInWork(parts, running, seen, folded.keys)
    // the chevron turns with a little spring; quick, like the rest of the app
    val rot by androidx.compose.animation.core.animateFloatAsState(if (open) 90f else 0f, androidx.compose.animation.core.tween(Mo.MEDIUM, easing = Mo.Out), label = "steps")
    Column {
        // told as done only when it is: the step under way speaks for itself when there is nothing before it,
        // and a file being written needs no line over its own card
        val done = parts.filter { it !== now && (it !== writing || it.statusOf() == "completed") }
        // the main way to open the steps: a full 48 dp row, brighter than a caption
        AnimatedVisibility(open || writing == null || done.any { it !== writing }, enter = fadeIn(tween(Mo.SMALL, easing = Mo.Out)) + expandVertically(tween(Mo.SMALL, easing = Mo.Out)), exit = fadeOut(tween(Mo.TAP)) + shrinkVertically(tween(Mo.TAP))) { Row(
            Modifier.heightIn(min = 48.dp).clip(Oc.round(10.dp)).clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = if (open) "Hide steps" else "Show steps") { open = !open }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedContent(if (done.isEmpty() && now != null) stepLabel(now, true) else richSummary(done.ifEmpty { parts }), label = "sum", modifier = Modifier.weight(1f, fill = false), transitionSpec = {
                (fadeIn(tween(Mo.TAP, easing = Mo.Out)) + androidx.compose.animation.slideInVertically(tween(Mo.SMALL, easing = Mo.Out)) { it / 2 }) togetherWith
                    (fadeOut(tween(Mo.TAP, easing = Mo.Out)) + androidx.compose.animation.slideOutVertically(tween(Mo.TAP, easing = Mo.Out)) { -it / 2 })
            }) { t -> Text(t, color = c.text.copy(alpha = 0.72f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Spacer(Modifier.width(6.dp))
            Ico(Ic.ChevronRight, tint = c.text.copy(alpha = 0.72f), size = 18.dp, modifier = Modifier.graphicsLayer { rotationZ = rot })
            // a file being written has its own card under this line: one sign of work is enough
            if (running && writing == null) { Spacer(Modifier.width(8.dp)); Spinner(12.dp, color = c.textDim, stroke = 1.5.dp) }
        } }
        // folded, the steps stay folded: nothing opens and shuts by itself any more (asked in the chat). While it
        // works, one quiet line under the summary says what it is doing right now; a tap on the summary opens it all
        AnimatedVisibility(now != null && !open && now !== writing && parts.size > 1, enter = expandVertically(tween(Mo.SMALL, easing = Mo.Out)) + fadeIn(tween(Mo.TAP, easing = Mo.Out)), exit = shrinkVertically(tween(Mo.SMALL, easing = Mo.Out)) + fadeOut(tween(Mo.TAP, easing = Mo.Out))) {
            now?.let { p ->
                AnimatedContent(p.id, label = "now", transitionSpec = {
                    (fadeIn(tween(Mo.TAP, easing = Mo.Out)) + androidx.compose.animation.slideInVertically(tween(Mo.SMALL, easing = Mo.Out)) { it / 2 }) togetherWith fadeOut(tween(Mo.TAP, easing = Mo.Out))
                }) { _ ->
                    Text(stepLabel(p, true), color = c.textDim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = if (p.raw.str("tool") == "bash") Oc.mono else null, modifier = Modifier.padding(start = 2.dp, bottom = 4.dp))
                }
            }
        }
        AnimatedVisibility(
            writing != null && !open,
            enter = fadeIn(tween(Mo.SMALL, easing = Mo.Out)) + expandVertically(tween(Mo.SMALL, easing = Mo.Out)),
            exit = fadeOut(tween(Mo.SMALL, easing = Mo.Out)) + shrinkVertically(tween(Mo.MEDIUM, easing = Mo.Out)),
        ) {
            // the last one stays drawn while the card folds
            var last by remember { mutableStateOf(writing) }
            if (writing != null) last = writing
            last?.let { w -> key(w.id) { app.ocmobile.ui.components.WritingCard(w, fileOf(w)) { folded[w.id] = true } } }
        }
        AnimatedVisibility(
            open,
            enter = fadeIn(tween(Mo.TAP, easing = Mo.Out)) + expandVertically(androidx.compose.animation.core.tween(Mo.MEDIUM, easing = Mo.Out)),
            exit = fadeOut(tween(Mo.TAP, easing = Mo.Out)) + shrinkVertically(androidx.compose.animation.core.tween(Mo.MEDIUM, easing = Mo.Out)),
        ) {
            Column(Modifier.padding(bottom = 6.dp).fillMaxWidth()) {
                parts.forEachIndexed { i, p ->
                    key(p.id.ifEmpty { "i$i" }) { StepIn(running) { StepRow(p, i == 0, i == parts.lastIndex, running, onImage) } }
                }
            }
        }
    }
}

internal fun Part.statusOf(): String =
    if (type == "reasoning") (if (raw.obj("time")?.long("end") != null) "completed" else "running")
    else raw.obj("state")?.str("status") ?: "pending"

private val EDITS = setOf("edit", "multiedit", "patch", "apply_patch")

/** Group summary: verbs in grey, file name bright, +/− in green and red. */
@Composable
private fun richSummary(parts: List<Part>): androidx.compose.ui.text.AnnotatedString {
    val c = Oc.c
    val base = stepsSummary(parts)
    val touched = parts.filter { it.raw.str("tool") in EDITS || it.raw.str("tool") == "write" }
    val files = touched.mapNotNull { fileOf(it) }.distinct()
    val reads = parts.filter { it.raw.str("tool") == "read" }.mapNotNull { fileOf(it) }.distinct()
    return androidx.compose.ui.text.buildAnnotatedString {
        var text = base
        fun named(phrase: String, file: String, a: Int?, d: Int?) {
            // the phrase as the summary has it: translated, and capitalized when it opens the line
            val said = app.ocmobile.data.I18n.t(phrase)
            val at = text.indexOf(said).takeIf { it >= 0 } ?: text.indexOf(said.replaceFirstChar { it.uppercase() })
            if (at < 0) return
            append(text.substring(0, at))
            append(text.substring(at, at + said.length).substringBeforeLast(" ") + " ")
            withStyle(androidx.compose.ui.text.SpanStyle(color = c.text)) { append(file) }
            if (a != null && a > 0) withStyle(androidx.compose.ui.text.SpanStyle(color = c.ok)) { append(" +$a") }
            if (d != null && d > 0) withStyle(androidx.compose.ui.text.SpanStyle(color = c.danger)) { append(" −$d") }
            text = text.substring(at + said.length)
        }
        if (files.size == 1) {
            var a = 0; var d = 0
            touched.forEach { p -> if (p.raw.str("tool") == "write") a += p.raw.obj("state")?.obj("input")?.str("content")?.lines()?.size ?: 0 else diffCounts(p).let { (x, y) -> a += x; d += y } }
            named(if (app.ocmobile.data.I18n.t("created a file").let { base.contains(it, ignoreCase = true) }) "created a file" else "edited a file", files[0], a, d)
        }
        if (reads.size == 1) named("read a file", reads[0], null, null)
        append(text)
    }
}

private fun fileOf(p: Part): String? = p.raw.obj("state")?.obj("input")?.firstStr("filePath", "path")?.substringAfterLast('/')

/** A new step slides in from below and fades in; steps from history are in place at once. */
@Composable
private fun StepIn(animate: Boolean, content: @Composable () -> Unit) {
    val p = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(Unit) { if (animate) p.animateTo(1f, tween(Mo.TAP, easing = Mo.Out)) }
    Box(Modifier.graphicsLayer { alpha = p.value; translationY = (1f - p.value) * 14f }) { content() }
}

private fun diffCounts(p: Part): Pair<Int, Int> {
    val md = p.raw.obj("state")?.obj("metadata")
    md?.obj("filediff")?.let { f -> return (f.long("additions") ?: 0).toInt() to (f.long("deletions") ?: 0).toInt() }
    val diff = md?.str("diff") ?: return 0 to 0
    var a = 0; var d = 0
    diff.lineSequence().forEach { l -> if (l.startsWith("+") && !l.startsWith("+++")) a++ else if (l.startsWith("-") && !l.startsWith("---")) d++ }
    return a to d
}

/** What a step did, or is doing: "Edited count.sh +3 −1", "Read build.gradle", the command's own description. */
@Composable
private fun stepLabel(p: Part, live: Boolean): androidx.compose.ui.text.AnnotatedString {
    val c = Oc.c
    val name = p.raw.str("tool").orEmpty()
    val st = p.raw.obj("state")
    val input = st?.obj("input")
    return androidx.compose.ui.text.buildAnnotatedString {
        fun file(f: String) = withStyle(androidx.compose.ui.text.SpanStyle(color = c.text)) { append(f) }
        when {
            p.type == "reasoning" -> append(app.ocmobile.data.I18n.t(if (live) "Thinking" else took(p)?.takeIf { it >= 1 }?.let { "Thought for ${it.toInt()} s" } ?: "Thought"))
            name == "skill" -> { append(app.ocmobile.data.I18n.t(if (live) "Loading the skill" else "Loaded the skill") + " "); file(input?.firstStr("name").orEmpty()) }
            name == "bash" -> append(input?.firstStr("description") ?: input?.firstStr("command")?.lineSequence()?.first().orEmpty())
            name in EDITS && live && fileOf(p) == null -> append(app.ocmobile.data.I18n.t("Editing a file"))
            name in EDITS -> { append(app.ocmobile.data.I18n.t(if (live) "Editing " else "Edited ")); file(fileOf(p) ?: toolSummary(input))
                val (a, d) = diffCounts(p)
                if (a > 0) withStyle(androidx.compose.ui.text.SpanStyle(color = c.ok)) { append(" +$a") }
                if (d > 0) withStyle(androidx.compose.ui.text.SpanStyle(color = c.danger)) { append(" −$d") } }
            name == "write" && live && fileOf(p) == null -> append(app.ocmobile.data.I18n.t("Writing a file"))
            name == "write" -> { append(app.ocmobile.data.I18n.t(if (live) "Writing " else if (st?.obj("metadata")?.str("exists") == "true") "Rewrote " else "Created ")); file(fileOf(p).orEmpty())
                input?.str("content")?.lines()?.size?.let { withStyle(androidx.compose.ui.text.SpanStyle(color = c.ok)) { append(" +$it") } } }
            name == "todowrite" -> planOf(p).let { l -> append(app.ocmobile.data.I18n.t("Plan ${l.count { it.second == "completed" }}/${l.size}")) }
            name == "read" -> { append(app.ocmobile.data.I18n.t("Read ")); file(fileOf(p).orEmpty()) }
            name in setOf("grep", "glob", "list", "codesearch") -> { append(app.ocmobile.data.I18n.t("Searched ")); file(toolSummary(input)) }
            name.startsWith("web") -> { append(app.ocmobile.data.I18n.t("Opened ")); file(input?.firstStr("url")?.substringAfter("://")?.substringBefore('/') ?: toolSummary(input)) }
            app.ocmobile.ui.components.appTool(name) != null -> append(app.ocmobile.data.I18n.t("Looked at the app's settings"))
            name == "task" -> append(app.ocmobile.data.I18n.t("Helper: ") + input?.firstStr("description").orEmpty())
            // the phone's own tools by the names they have in Settings, the rest by theirs without the underscores
            else -> {
                val own = app.ocmobile.data.PhoneBridge.all.firstOrNull { "${app.ocmobile.data.PhoneBridge.NAME}_${it.name}" == name }?.title
                append(own?.let { app.ocmobile.data.I18n.t(it) } ?: name.replace('_', ' ').replaceFirstChar { it.uppercase() })
                toolSummary(input).takeIf { it.isNotBlank() }?.let { append(" "); file(it) }
            }
        }
    }
}

/** The plan a call wrote: each step and where it stands. */
private fun planOf(p: Part): List<Pair<String, String>> = p.raw.obj("state")?.obj("input")?.arr("todos").orEmpty().mapNotNull { t ->
    (t as? JsonObject)?.let { (it.str("content") ?: "") to (it.str("status") ?: "pending") }?.takeIf { it.second != "cancelled" }
}

/** How long a step took, in seconds. */
private fun took(p: Part): Double? {
    val t = p.raw.obj("time") ?: p.raw.obj("state")?.obj("time") ?: return null
    val a = t.long("start") ?: return null; val b = t.long("end") ?: return null
    return (b - a) / 1000.0
}

/** One step on the line: its icon (turning while it runs), what was done, a chevron; a tap opens what is behind it. */
@Composable
private fun StepRow(p: Part, first: Boolean, last: Boolean, running: Boolean, onImage: (String) -> Unit) {
    val c = Oc.c
    val name = p.raw.str("tool").orEmpty()
    val st = p.raw.obj("state")
    val input = st?.obj("input")
    val status = p.statusOf()
    // a task that was killed leaves its last step "running" for good
    val live = running && (status == "running" || status == "pending")
    var open by remember { mutableStateOf(false) }
    val rot by androidx.compose.animation.core.animateFloatAsState(if (open) 90f else 0f, tween(Mo.TAP, easing = Mo.Out), label = "row")
    val line = c.border
    Column(
        Modifier.fillMaxWidth().drawBehind {
            val x = 10.dp.toPx(); val mid = 22.dp.toPx(); val gap = 15.dp.toPx(); val w = 1.dp.toPx()
            if (!first) drawLine(line, Offset(x, 0f), Offset(x, mid - gap), w)
            if (!last) drawLine(line, Offset(x, mid + gap), Offset(x, size.height), w)
        }.animateContentSize(tween(Mo.SMALL, easing = Mo.Out)),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(Oc.round(10.dp))
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = if (open) "Hide" else "Show") { open = !open },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                if (live) Spinner(15.dp, color = c.textDim, stroke = 1.5.dp)
                else Ico(if (p.type == "reasoning") Ic.Cloud else if (name == "skill") Ic.Puzzle else toolIcon(name), tint = if (status == "error") c.danger else c.textDim, size = 18.dp)
            }
            Spacer(Modifier.width(14.dp))
            Text(stepLabel(p, live), color = c.textDim, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (!live && p.type != "reasoning") took(p)?.takeIf { it >= 1 }?.let { Txt("${it.toInt()} s", size = 13.sp, color = c.textDim, modifier = Modifier.padding(start = 10.dp)) }
            Spacer(Modifier.width(8.dp))
            Ico(Ic.ChevronRight, tint = c.textDim, size = 16.dp, modifier = Modifier.rotate(rot))
        }
        // a running command opens by itself: you can see what's happening
        AnimatedVisibility(open || (name == "bash" && live), enter = fadeIn(tween(Mo.TAP, easing = Mo.Out)) + expandVertically(tween(Mo.SMALL, easing = Mo.Out)), exit = fadeOut(tween(Mo.TAP, easing = Mo.Out)) + shrinkVertically(tween(Mo.TAP, easing = Mo.Out))) {
            // the words of a thought stand under its name; code takes the whole width, the line goes on behind it
            Box(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 10.dp)) {
                when {
                    p.type == "reasoning" -> Thoughts(p.text.trim(), live)
                    name == "todowrite" -> Column(Modifier.padding(start = 34.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        planOf(p).forEach { (what, how) ->
                            Row {
                                Box(Modifier.padding(top = 1.dp)) { app.ocmobile.ui.components.StepMark(how) }; Spacer(Modifier.width(10.dp))
                                Txt(what, size = 14.sp, lineHeight = 20.sp, color = if (how == "completed") c.textDim else c.text, raw = true)
                            }
                        }
                    }
                    name == "bash" -> CommandView(p, live)
                    status == "error" -> OutputBox(st?.str("error").orEmpty(), bad = true)
                    name in EDITS -> st?.obj("metadata")?.str("diff")?.takeIf { it.isNotBlank() }?.let { app.ocmobile.ui.components.DiffView(it, fileOf(p)) } ?: OutputBox(st?.str("output").orEmpty())
                    name == "write" -> CodeBlock(input?.str("content").orEmpty().take(20000), fileOf(p)?.substringAfterLast('.', "").orEmpty(), file = input?.str("filePath"))
                    name == "read" -> remember(p.id, status) { readLines(st?.str("output").orEmpty().take(40_000)) }
                        ?.let { (from, text) -> CodeBlock(text, fileOf(p)?.substringAfterLast('.', "").orEmpty(), file = fileOf(p), start = from) } ?: OutputBox(st?.str("output").orEmpty())
                    else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutputBox(st?.str("output").orEmpty())
                        st?.arr("attachments")?.forEach { a ->
                            val o = a as? JsonObject ?: return@forEach
                            if (o.str("mime")?.startsWith("image/") == true) o.str("url")?.let { u -> app.ocmobile.ui.components.ChatImage(u, { onImage(u) }) }
                        }
                    }
                }
            }
        }
    }
}

private val NUMBERED = Regex("""\s*(\d+)[:|] ?(.*)""")

/** What the read tool gave back without the server's wrapping: the number of the first line, and the lines. */
internal fun readLines(out: String): Pair<Int, String>? {
    val rows = out.lineSequence().mapNotNull { NUMBERED.matchEntire(it) }.toList()
    if (rows.isEmpty()) return null
    return (rows[0].groupValues[1].toIntOrNull() ?: 1) to rows.joinToString("\n") { it.groupValues[2] }
}

/** A thought: while it goes on, a small window on its last lines; afterwards the beginning, and the rest on a tap. */
@Composable
private fun Thoughts(text: String, live: Boolean) {
    val c = Oc.c
    val at = Modifier.fillMaxWidth().padding(start = 34.dp)
    if (live) {
        val v = rememberScrollState()
        LaunchedEffect(v.maxValue) { v.animateScrollTo(v.maxValue, tween(Mo.SMALL, easing = Mo.Out)) }
        Box(at.heightIn(max = 132.dp).then(if (v.maxValue in 1 until Int.MAX_VALUE) Modifier.fadeTop(c.bg) else Modifier).verticalScroll(v, enabled = false)) {
            Txt(text, size = 14.sp, color = c.textDim, lineHeight = 22.sp, raw = true)
        }
        return
    }
    var all by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    Column(at) {
        androidx.compose.foundation.text.selection.SelectionContainer {
            Text(text, color = c.textDim, fontSize = 14.sp, lineHeight = 22.sp, maxLines = if (all) Int.MAX_VALUE else 12, overflow = TextOverflow.Ellipsis, onTextLayout = { if (it.hasVisualOverflow) more = true })
        }
        if (more) Txt(if (all) "Show less" else "Show all", size = 14.sp, color = c.text, modifier = Modifier.clip(Oc.round(8.dp)).clickable { all = !all }.padding(vertical = 8.dp))
    }
}

/** A command as in a terminal, in one block: the command in its colours, what it printed under it, and why it failed. */
@Composable
private fun CommandView(p: Part, live: Boolean) {
    val c = Oc.c
    val st = p.raw.obj("state")
    val command = st?.obj("input")?.firstStr("command").orEmpty()
    val out = (st?.obj("metadata")?.str("output") ?: st?.str("output") ?: st?.str("error")).orEmpty().trimEnd().takeUnless { it == "(no output)" }.orEmpty()
    val exit = st?.obj("metadata")?.str("exit")?.toIntOrNull()
    val bad = exit != null && exit != 0 || p.statusOf() == "error"
    Column(Modifier.fillMaxWidth().clip(Oc.round(16.dp)).background(c.codeBg)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)) {
            Text("$", color = c.textDim, fontFamily = Oc.mono, fontSize = 13.sp, lineHeight = 20.sp)
            Spacer(Modifier.width(10.dp))
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(remember(command, c) { app.ocmobile.ui.components.highlight(command.take(4000), "bash", c) }, color = c.text, fontFamily = Oc.mono, fontSize = 13.sp, lineHeight = 20.sp)
            }
        }
        if (out.isNotEmpty() || live) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.border.copy(alpha = 0.6f)))
            OutputBox(out, live = live, inset = false)
        }
        if (bad && exit != null) Txt("Exit code $exit", size = 13.sp, color = c.danger, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
    }
}

/**
 * What a tool printed: scrolls on its own (up to ~14 lines tall). While the command runs it stays on
 * the last lines and the cursor blinks. [inset] false: it stands inside the command's block, not on its own.
 */
@Composable
private fun OutputBox(text: String, live: Boolean = false, bad: Boolean = false, inset: Boolean = true) {
    val c = Oc.c
    val v = rememberScrollState(); val side = rememberScrollState()
    val shown = remember(text) { text.trim('\n').take(20_000).let { if (text.length > 20_000) "$it\n… (${text.length - 20_000} more chars)" else it } } // i18n-ignore
    LaunchedEffect(v.maxValue, live) { if (live && v.maxValue < Int.MAX_VALUE) v.animateScrollTo(v.maxValue) }
    Box(
        Modifier.fillMaxWidth().then(if (inset) Modifier.clip(Oc.round(16.dp)).background(c.codeBg) else Modifier).heightIn(max = 260.dp).fadeSides(side, c.codeBg)
            .verticalScroll(v).horizontalScroll(side).padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column {
            if (shown.isNotEmpty()) Text(shown, color = if (bad) c.danger else c.textDim, fontFamily = Oc.mono, fontSize = 12.sp, lineHeight = 18.sp, softWrap = false)
            else if (!live) Txt("Nothing printed", size = 13.sp, color = c.textDim)
            if (live) Cursor()
        }
    }
}

@Composable
private fun Cursor() {
    val c = Oc.c
    val t = rememberInfiniteTransition(label = "cursor")
    val blink by t.animateFloat(1f, 0f, infiniteRepeatable(tween(530, easing = LinearEasing), RepeatMode.Reverse), label = "blink")
    Box(Modifier.padding(top = 2.dp).size(width = 7.dp, height = 13.dp).background(c.text.copy(alpha = if (blink > 0.5f) 0.85f else 0f)))
}
