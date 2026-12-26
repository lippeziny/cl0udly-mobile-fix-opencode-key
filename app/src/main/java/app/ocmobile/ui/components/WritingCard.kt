package app.ocmobile.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.api.Part
import app.ocmobile.api.arr
import app.ocmobile.api.obj
import app.ocmobile.api.str
import app.ocmobile.data.I18n
import app.ocmobile.ui.theme.Mo
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.rememberMotionEnabled
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

private const val ROWS = 9

private val WRITES = setOf("write", "edit", "multiedit", "patch", "apply_patch") // i18n-ignore

/**
 * The file to show as it is written: the latest one, until its card has folded. Not one that was finished before the
 * chat was opened ([before]), and not one a stopped or killed task left half-way: nobody is writing it any more.
 */
internal fun fileInWork(parts: List<Part>, running: Boolean, before: Set<String>, folded: Set<String>): Part? =
    parts.lastOrNull { it.raw.str("tool") in WRITES }?.takeIf { p ->
        val s = p.raw.obj("state")?.str("status")
        p.id !in before && p.id !in folded && (s == "completed" || running && s != "error")
    }

/**
 * The agent writing a file, seen while it happens. OpenCode sends nothing of a file until the model has finished it,
 * so at first there is only the fact of it: the lines to come as grey bars and the seconds, instead of a screen that
 * looks stuck. Then the text itself runs through a small window, quickly and line by line, with the count going up,
 * and the card folds into its line ("Created menu.html +60"), which [onDone] asks for.
 */
@Composable
fun WritingCard(p: Part, file: String?, onDone: () -> Unit) {
    val c = Oc.c
    val st = p.raw.obj("state")
    val status = st?.str("status")
    val motion = rememberMotionEnabled()
    val write = p.raw.str("tool") == "write"
    // the diff when it is there (its line numbers are the file's), else what the call itself says
    val rows = remember(p.id, st?.obj("input")?.size ?: 0) { rowsOf(st, write) }
    var at by remember(p.id) { mutableIntStateOf(0) }
    // it failed, or it is done and there is nothing to show of it
    val over = status == "error" || status == "completed" && rows.isEmpty()
    LaunchedEffect(p.id, rows.isEmpty(), over) {
        if (over) { onDone(); return@LaunchedEffect }
        if (rows.isEmpty()) return@LaunchedEffect
        if (motion) {
            val took = (rows.size * 45L).coerceIn(450L, 1_700L)
            val t0 = withFrameNanos { it }
            while (at < rows.size) { val t = withFrameNanos { it }; at = (rows.size * (t - t0) / 1e6 / took).toInt().coerceIn(1, rows.size) }
        } else at = rows.size
        delay(if (motion) 900 else 1_500)
        onDone()
    }
    var sec by remember(p.id) { mutableIntStateOf(0) }
    LaunchedEffect(p.id, rows.isEmpty()) { while (rows.isEmpty()) { delay(1_000); sec++ } }

    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp).clip(Oc.round(16.dp)).background(c.codeBg).animateContentSize(tween(Mo.SMALL, easing = Mo.Out))) {
        Row(Modifier.fillMaxWidth().height(42.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(file ?: if (write) "Writing a file" else "Editing a file", size = 14.sp, color = if (file != null) c.text else c.textDim, weight = FontWeight.Medium, maxLines = 1, raw = file != null, modifier = Modifier.weight(1f).padding(end = 12.dp))
            if (rows.isEmpty()) { if (sec >= 3) Txt(I18n.t("$sec s"), size = 13.sp, color = c.textDim, raw = true) }
            else {
                val seen = rows.take(at)
                val plus = seen.count { it.kind == '+' }; val minus = seen.count { it.kind == '-' }
                if (plus > 0) Txt("+$plus", size = 13.sp, color = c.ok, family = Oc.mono, raw = true)
                if (minus > 0) { Spacer(Modifier.width(6.dp)); Txt("−$minus", size = 13.sp, color = c.danger, family = Oc.mono, raw = true) }
            }
        }
        if (rows.isEmpty()) Coming(motion)
        else {
            val lang = file?.substringAfterLast('.', "").orEmpty()
            val from = (at - ROWS).coerceAtLeast(0)
            Column(Modifier.fillMaxWidth().then(if (from > 0) Modifier.fadeTop(c.codeBg) else Modifier).fadeSides(rememberScrollState(), c.codeBg).padding(bottom = 12.dp)) {
                rows.subList(from, at).forEach { r ->
                    Row(Modifier.fillMaxWidth().background(if (write) Color.Transparent else when (r.kind) { '+' -> c.ok.copy(alpha = .13f); '-' -> c.danger.copy(alpha = .13f); else -> Color.Transparent })) {
                        Text(r.num?.toString().orEmpty(), color = c.textDim.copy(alpha = 0.45f), fontFamily = Oc.mono, fontSize = codeSp(12), lineHeight = codeLh(), textAlign = TextAlign.End, softWrap = false, modifier = Modifier.width(40.dp).padding(end = 12.dp))
                        Text(remember(r, lang, c) { highlight(r.text.take(200), lang.ifBlank { "code" }, c) }, color = c.text, fontFamily = Oc.mono, fontSize = codeSp(12), lineHeight = codeLh(), softWrap = false, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Clip)
                    }
                }
            }
        }
    }
}

/** The lines to come: grey bars that breathe one after another. */
@Composable
private fun Coming(motion: Boolean) {
    val c = Oc.c
    val t = rememberInfiniteTransition(label = "coming")
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        listOf(0.42f to 0, 0.74f to 18, 0.58f to 18, 0.30f to 0).forEachIndexed { i, (w, indent) ->
            val a by t.animateFloat(0.07f, 0.17f, infiniteRepeatable(tween(700, delayMillis = 0), RepeatMode.Reverse, androidx.compose.animation.core.StartOffset(i * 160)), label = "bar$i")
            Box(Modifier.padding(start = indent.dp).fillMaxWidth(w).height(9.dp).graphicsLayer { alpha = if (motion) a else 0.12f }.clip(Oc.pill).background(c.text))
        }
    }
}

private fun rowsOf(st: JsonObject?, write: Boolean): List<DiffRow> {
    val input = st?.obj("input") ?: return emptyList()
    if (write) return input.str("content")?.takeIf { it.isNotEmpty() }?.trimEnd('\n')?.lines()?.mapIndexed { i, l -> DiffRow('+', l, i + 1) }.orEmpty()
    st.obj("metadata")?.str("diff")?.takeIf { it.isNotBlank() }?.let { d -> return parseDiff(d).filter { it.kind != '@' } }
    val pairs = input.arr("edits")?.mapNotNull { it as? JsonObject } ?: listOf(input)
    val rows = pairs.flatMap { e ->
        e.str("oldString").orEmpty().lines().filter { it.isNotBlank() }.map { DiffRow('-', it, null) } + e.str("newString").orEmpty().lines().filter { it.isNotBlank() }.map { DiffRow('+', it, null) }
    }
    return rows.ifEmpty { input.str("patchText")?.lines()?.filter { it.startsWith("+") || it.startsWith("-") }?.map { DiffRow(it[0], it.drop(1), null) }.orEmpty() }
}
