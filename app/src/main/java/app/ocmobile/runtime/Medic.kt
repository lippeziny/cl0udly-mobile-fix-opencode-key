package app.ocmobile.runtime

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/**
 * Repairs what stops OpenCode, so nobody has to. One wrong value in its settings (written by an agent, a person or
 * an older version) and the server dies on every start, with the app starting it again forever; one wrong helper
 * file and it runs but no model answers. OpenCode names the file and the value, so only that piece is taken out.
 * Nothing is deleted: what was there stays beside it as `<name>.broken-<time>`.
 *
 * [host] turns a path as the server sees it into a file here (on the phone the server lives inside Ubuntu).
 * The computer has the same class.
 */
class Medic(
    private val config: File,
    private val data: File,
    private val keep: File,
    private val host: (String) -> File,
    private val note: (String) -> Unit,
) {
    enum class Cure { None, Settings, Helper, Database, Space }

    /** What is wrong, as OpenCode says it: the file, and the values in it (empty when the file can't be read at all). */
    class Complaint(val path: String, val values: List<List<String>>)

    private val names = listOf("opencode.jsonc", "opencode.json", "config.json")
    private val tries = HashMap<String, Int>()
    private var loaded: Map<String, String> = emptyMap()

    /** Before a start: the settings the server is about to read. */
    @Synchronized fun starting() { loaded = names.mapNotNull { n -> read(File(config, n))?.let { n to it } }.toMap() }

    /**
     * The server read its settings without a complaint: they are kept to go back to. [now]: the file as it is, for
     * settings the server has just written itself; otherwise the ones it started with, since a file changed after
     * the start was never tried.
     */
    @Synchronized fun works(now: Boolean = false) {
        if (now) starting()
        loaded.forEach { (n, t) -> runCatching { val f = File(keep, n); if (read(f) != t) { keep.mkdirs(); f.writeText(t) } } }
        tries.clear()
    }

    /** The server didn't come up and [output] is what it said: repairs what it names. */
    @Synchronized fun treat(output: List<String>): Cure {
        val text = output.joinToString("\n").replace(ANSI, "")
        complaint(text)?.let { return settings(it) }
        val low = text.lowercase()
        return when {
            FULL.any { it in low } -> if (once("space", 2)) Cure.Space else Cure.None
            BAD_DB.any { it in low } && once("db", 1) -> database()
            else -> Cure.None
        }
    }

    /** The server runs but answered [body] instead of doing its work. */
    @Synchronized fun answer(body: String): Cure {
        val o = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return Cure.None
        val d = o["data"] as? JsonObject ?: return Cure.None
        val path = (d["path"] as? JsonPrimitive)?.content ?: return Cure.None
        val values = (d["issues"] as? JsonArray).orEmpty().mapNotNull { i -> ((i as? JsonObject)?.get("path") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } }
        return settings(Complaint(path, values))
    }

    private fun once(what: String, limit: Int): Boolean { val n = tries[what] ?: 0; tries[what] = n + 1; return n < limit }

    private fun settings(c: Complaint): Cure {
        val f = host(c.path)
        // a project's own settings are the user's work, and break only that project
        val root = runCatching { config.canonicalPath + File.separator }.getOrNull() ?: return Cure.None
        if (runCatching { f.canonicalPath }.getOrNull()?.startsWith(root) != true || !f.isFile) return Cure.None
        if (f.name !in names) {
            // a helper or a command of one file: out of the way, the rest works on
            if (!f.renameTo(aside(f))) return Cure.None
            note("Medic: ${f.name} set aside, OpenCode couldn't read it") // i18n-ignore
            return Cure.Helper
        }
        val n = tries[f.path] ?: 0
        tries[f.path] = n + 1
        val before = read(f) ?: return Cure.None
        val good = read(File(keep, f.name))?.takeIf { it != before }
        val without = if (n < 4 && c.values.isNotEmpty()) without(before, c.values) else null
        val (text, how) = when {
            without != null -> without to "took out " + c.values.joinToString { it.joinToString(".") }
            good != null && n < 6 -> good to "went back to the last ones that worked"
            n < 8 -> "{}\n" to "started over"
            else -> return Cure.None
        }
        return runCatching {
            f.copyTo(aside(f), overwrite = true)
            f.writeText(text)
            note("Medic: ${f.name} was wrong, $how") // i18n-ignore
            Cure.Settings
        }.getOrDefault(Cure.None)
    }

    /** OpenCode can't open its database: it goes aside whole, and the server starts with a new one. */
    private fun database(): Cure {
        val files = data.listFiles()?.filter { it.isFile && it.name.startsWith("opencode.db") }.orEmpty()
        if (files.isEmpty()) return Cure.None
        val to = File(data, "broken-" + System.currentTimeMillis()).apply { mkdirs() }
        files.forEach { it.renameTo(File(to, it.name)) }
        note("Medic: the chat database was damaged, moved to ${to.name}") // i18n-ignore
        return Cure.Database
    }

    private fun aside(f: File) = File(f.parentFile, f.name + ".broken-" + System.currentTimeMillis())
    private fun read(f: File) = runCatching { f.takeIf { it.isFile }?.readText() }.getOrNull()

    companion object {
        private val ANSI = Regex("\u001B\\[[0-9;]*m")
        private val FULL = listOf("enospc", "no space left", "disk is full", "sqlite_full")
        private val BAD_DB = listOf("file is not a database", "disk image is malformed")
        /** Parts of the settings whose entries stand alone: one of them can go without touching the others. */
        private val NAMED = setOf("mcp", "provider", "agent", "command", "mode", "formatter", "lsp")

        /** Finds what OpenCode complains about in its output. */
        fun complaint(text: String): Complaint? {
            val lines = text.lines()
            Regex("Config(?:uration)? file at (.+?) is not valid JSON").find(text)?.let { return Complaint(it.groupValues[1].trim(), emptyList()) }
            val i = lines.indexOfLast { "Configuration is invalid at " in it }
            if (i < 0) return null
            val values = lines.drop(i + 1).takeWhile { it.trimStart().startsWith("↳") }.map { it.trim().substringAfterLast(' ').split('.').filter(String::isNotEmpty) }
            return Complaint(lines[i].substringAfter("Configuration is invalid at ").trim(), values)
        }

        /** The settings [text] without the wrong [values], or null when that can't be done. */
        fun without(text: String, values: List<List<String>>): String? {
            var o = runCatching { Json.parseToJsonElement(plain(text)) as? JsonObject }.getOrNull() ?: return null
            val before = o
            for (v in values) {
                val top = v.firstOrNull() ?: continue
                val inner = o[top]
                o = when {
                    // never loosened by a repair: a rule nobody can read becomes "ask first"
                    top == "permission" -> JsonObject(o + ("permission" to JsonPrimitive("ask")))
                    top in NAMED && v.size > 1 && inner is JsonObject -> JsonObject(o + (top to JsonObject(inner - v[1])))
                    else -> JsonObject(o - top)
                }
            }
            return if (o == before) null else PRETTY.encodeToString(JsonElement.serializer(), o) + "\n"
        }

        private val PRETTY = Json { prettyPrint = true }

        /** JSON with comments and trailing commas as plain JSON. */
        fun plain(s: String): String {
            val out = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val c = s[i]
                when {
                    c == '"' -> {
                        val from = i++
                        while (i < s.length && s[i] != '"') i += if (s[i] == '\\') 2 else 1
                        i = minOf(i + 1, s.length); out.append(s, from, i)
                    }
                    c == '/' && s.getOrNull(i + 1) == '/' -> while (i < s.length && s[i] != '\n') i++
                    c == '/' && s.getOrNull(i + 1) == '*' -> i = s.indexOf("*/", i + 2).let { if (it < 0) s.length else it + 2 }
                    c == '}' || c == ']' -> {
                        val last = out.indexOfLast { !it.isWhitespace() }
                        if (last >= 0 && out[last] == ',') out.deleteCharAt(last)
                        out.append(c); i++
                    }
                    else -> { out.append(c); i++ }
                }
            }
            return out.toString()
        }
    }
}
