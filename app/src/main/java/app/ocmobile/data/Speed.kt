package app.ocmobile.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.ocmobile.Graph
import app.ocmobile.api.long
import app.ocmobile.api.obj
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * How fast a model answers, from what OpenCode already sends (Shottz's idea): the time to the first token
 * (TTFT) and tokens per second. Exact once a reply ends, from its token count and the times of its parts; while
 * it is typed, a guess from the text that came (about 4 characters a token), timed on the phone.
 * Each model keeps an average of its last replies, shown above the input.
 */
object Speed {
    class Result(val tps: Double, val ttftMs: Long?)

    /** The exact numbers of a finished reply, or null when it has no text of its own (only tools, an error). */
    fun of(m: ChatMessage): Result? {
        val info = m.info
        val done = info.time.completed ?: return null
        // the first text or thought the model wrote: a tool call does not count as an answer
        val first = m.parts.filter { it.type == "text" || it.type == "reasoning" }
            .mapNotNull { it.raw.obj("time")?.long("start") }.minOrNull() ?: return null
        val tokens = (info.tokens?.output ?: 0) + (info.tokens?.reasoning ?: 0)
        // the time tools ran (a command, a search) is not the model writing: it would drag tok/s down
        val ms = done - first - toolTime(m, first, done)
        if (tokens <= 0 || ms < 150) return null
        val ttft = (first - info.time.created).takeIf { info.time.created > 0 && it in 0..600_000 }
        return Result(tokens * 1000.0 / ms, ttft)
    }

    /** How long tools ran within [from, to], overlaps counted once. */
    private fun toolTime(m: ChatMessage, from: Long, to: Long): Long {
        val spans = m.parts.filter { it.type == "tool" }.mapNotNull { p ->
            val t = p.raw.obj("state")?.obj("time") ?: return@mapNotNull null
            val a = (t.long("start") ?: return@mapNotNull null).coerceAtLeast(from)
            val b = (t.long("end") ?: to).coerceAtMost(to)
            (a to b).takeIf { b > a }
        }.sortedBy { it.first }
        var sum = 0L; var end = from
        for ((a, b) in spans) { val s0 = maxOf(a, end); if (b > s0) { sum += b - s0; end = b } }
        return sum
    }

    /** While the reply is typed: tokens a second so far, guessed from the characters, over the time text came. */
    fun live(m: ChatMessage, now: Long): Double? {
        if (m.firstDelta == 0L) return null
        // a pause longer than a second is a tool running or the model waiting, not writing
        val sec = (m.activeMs + (now - m.lastDelta).coerceIn(0, 1000)) / 1000.0
        if (sec < 0.6) return null
        val chars = m.parts.filter { it.type == "text" || it.type == "reasoning" }.sumOf { it.text.length }
        return chars / 4.0 / sec
    }

    /** "provider/model" → [replies, tok/s, TTFT ms]; a running mean over about the last 30 replies. */
    var averages by mutableStateOf<Map<String, DoubleArray>>(emptyMap())
        private set

    private fun load() {
        if (averages.isNotEmpty()) return
        averages = runCatching {
            val o = kotlinx.serialization.json.Json.parseToJsonElement(Graph.prefs.speedStats) as JsonObject
            o.mapValues { (_, v) -> v.jsonArray.map { it.jsonPrimitive.doubleOrNull ?: 0.0 }.toDoubleArray() }
        }.getOrDefault(emptyMap())
    }

    fun average(model: String?): DoubleArray? { if (model == null) return null; load(); return averages[model]?.takeIf { it[0] >= 1 } }

    fun record(model: String, r: Result) {
        load()
        val a = averages[model]?.copyOf() ?: doubleArrayOf(0.0, 0.0, -1.0)
        val n = minOf(a[0] + 1, 30.0)
        a[1] += (r.tps - a[1]) / n
        r.ttftMs?.let { t -> a[2] = if (a[2] < 0) t.toDouble() else a[2] + (t - a[2]) / n }
        a[0] = a[0] + 1
        averages = averages + (model to a)
        Graph.prefs.speedStats = JsonObject(averages.mapValues { (_, v) -> JsonArray(v.map { JsonPrimitive(it) }) }).toString()
    }

    fun tps(v: Double) = if (v >= 100) "%.0f".format(v) else "%.1f".format(v)
    fun sec(ms: Double) = if (ms >= 10_000) "%.0f".format(ms / 1000) else "%.1f".format(ms / 1000)
}
