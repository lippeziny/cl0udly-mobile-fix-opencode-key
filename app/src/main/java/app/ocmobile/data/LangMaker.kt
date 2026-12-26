package app.ocmobile.data

import app.ocmobile.Graph
import java.io.File

/**
 * "Didn't find your language? Make it yourself": a chat in [DIR] where the agent translates the app. The folder
 * gets the Russian files as an example and an AGENTS.md with the rules; the agent writes <code>.tsv and
 * <code>.patterns.tsv next to them. The app copies them out of the Ubuntu files (so a made language stays after
 * OpenCode is reinstalled), checks them, and the language shows in Settings, Language. Asking the same chat to
 * change a word rewrites the file, and the app picks that up too.
 */
object LangMaker {
    const val DIR = "/root/.config/cl0udly/i18n"
    private val store get() = File(Graph.app.filesDir, "i18n")

    /** The agent can write only into the Ubuntu files on this phone. */
    val available get() = Graph.paths.localSupported && !Graph.devices.isRemote

    /** A made language's file kept by the app, or null for the built-in ones. */
    fun file(name: String): File? {
        if (name.substringBefore('.') in I18n.builtin) return null
        return File(store, name).takeIf { it.isFile }
    }

    /** At start: the languages made before. */
    fun load() {
        I18n.custom = runCatching {
            store.listFiles { f -> f.name.endsWith(".tsv") && !f.name.endsWith(".patterns.tsv") }.orEmpty()
                .associate { f -> f.name.removeSuffix(".tsv") to name(f) }.toSortedMap()
        }.getOrDefault(emptyMap())
    }

    private fun name(f: File) = runCatching {
        f.useLines { ls -> ls.firstOrNull { it.startsWith("@name\t") }?.substringAfter('\t')?.trim() }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: f.name.substringBefore('.')

    /** The example files and the rules, before the chat opens. */
    fun prepare() {
        val dir = Graph.paths.host(DIR).apply { mkdirs() }
        for (n in listOf("ru.tsv", "ru.patterns.tsv"))
            Graph.app.assets.open("i18n/$n").use { i -> File(dir, "example-$n").outputStream().use { i.copyTo(it) } }
        File(dir, "AGENTS.md").writeText(RULES) // i18n-ignore
    }

    private val seen = HashMap<String, Long>()

    /**
     * Copies new or changed files from the chat's folder, dropping lines that would break the app: no tab,
     * an empty translation, a pattern that doesn't compile or uses a $n it doesn't have. Cheap when nothing changed.
     */
    fun pull() {
        if (!available) return
        val files = Graph.paths.host(DIR).listFiles { f -> f.isFile && f.name.endsWith(".tsv") && !f.name.startsWith("example-") }.orEmpty()
        var changed = false
        for (f in files) {
            val code = f.name.substringBefore('.')
            if (code in I18n.builtin || code == "en" || !Regex("[a-z]{2,3}(-[A-Za-z]{2,4})?").matches(code)) continue // i18n-ignore
            if (seen[f.name] == f.lastModified()) continue
            seen[f.name] = f.lastModified()
            val pattern = f.name.endsWith(".patterns.tsv")
            val good = runCatching { f.readLines() }.getOrDefault(emptyList()).filter { l ->
                val i = l.indexOf('\t')
                if (i <= 0 || l.substring(i + 1).isBlank()) return@filter false
                if (!pattern) return@filter true
                val re = runCatching { Regex("^" + l.substring(0, i) + "$") }.getOrNull() ?: return@filter false
                val groups = re.toPattern().matcher("").groupCount()
                Regex("""\$(\d)""").findAll(l.substring(i + 1)).all { it.groupValues[1].toInt() <= groups }
            }
            if (!pattern && good.count { !it.startsWith("@") } < 50) continue
            store.mkdirs()
            val out = File(store, f.name)
            val tmp = File(store, f.name + ".tmp"); tmp.writeText(good.joinToString("\n")); tmp.renameTo(out)
            changed = true
        }
        if (changed) { load(); I18n.reload() }
    }

    /** Opens a new chat in [DIR] with "Translate cl0udly into " typed. */
    suspend fun startChat(): String {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { prepare() }
        val id = Graph.chats.createSession(DIR).id
        Graph.chats.draft(id, I18n.t("Translate cl0udly into") + " ")
        return id
    }

    private val RULES = """
        # Translating the cl0udly app

        The user wants the cl0udly app (an Android client for OpenCode) in their language. The app is written in
        English. In this folder:

        - `example-ru.tsv`: every text of the app, one per line: the English, a TAB, the same in Russian.
          A line break inside a text is written as `\n`.
        - `example-ru.patterns.tsv`: texts with numbers or names in them: a regular expression, a TAB, the
          translation where `$1`, `$2` stand for the parts in brackets.

        ## Making a language

        1. Take the language's ISO 639-1 code (de, uk, es, fr, tr, ja…). Not en, ru, pt, id or zh: those come with the app.
        2. Write `<code>.tsv`. Its first line is `@name`, a TAB, and the language's name in itself (Deutsch, Українська).
           Then every line of `example-ru.tsv` with the English part exactly as it is and the Russian part replaced
           by the new language. Translate from the English; the Russian only shows the tone and length.
        3. Write `<code>.patterns.tsv` the same way from `example-ru.patterns.tsv`: the expression stays exactly as it
           is, only the part after the TAB is translated, with every `$1`, `$2` kept.
        4. Count the lines of both files and compare with the examples. Nothing may be left out.

        The files are long (over 2000 lines). Write them in several parts (append part by part, or a small script
        with the translations), and don't stop until the whole file is done. Don't ask the user to wait or confirm
        between parts.

        ## Rules

        - Short, like the English: buttons and menus are small.
        - Plain everyday words, as in a good phone app. Address the user the way phone apps in that language do.
        - Keep `\n`, `$1`, `%s`, `cl0udly`, `OpenCode`, `GitHub`, model and company names, file paths and code as they are.
        - Never a TAB inside a translation, never an empty translation.

        ## After

        The app picks the files up by itself within a few seconds. Tell the user, in their language, to choose the
        language in Settings, Language. If they want a word changed later, edit the same file in place; the app
        picks that up too.
    """.trimIndent()
}
