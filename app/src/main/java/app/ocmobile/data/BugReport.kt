package app.ocmobile.data

import app.ocmobile.ui.openIn
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import app.ocmobile.BuildConfig
import app.ocmobile.Graph
import kotlinx.coroutines.launch

/**
 * "Report a bug": collects the description, phone details and the tail of the server log, and opens
 * a new GitHub issue with the text filled in. The user sees everything on GitHub before sending.
 * The server password and tokens are cut out of the log.
 */
object BugReport {
    private const val REPO = "mistqkw/cl0udly-mobile"
    // GitHub cuts links that are too long; the log is shortened so everything fits
    private const val MAX_URL = 7000

    fun body(what: String, withLog: Boolean): String {
        val rt = Graph.runtime.state.value
        val info = listOf(
            "App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            "Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Interface: ${Graph.prefs.edition}",
            "Server: ${if (Graph.devices.isRemote) "remote" else stateName(rt)}",
        ).joinToString("\n")
        val sb = StringBuilder()
        sb.append("**What happened**\n\n").append(what.trim().ifBlank { "(describe what you did and what went wrong)" }).append("\n\n")
        sb.append("**Device**\n\n```\n").append(info).append("\n```\n")
        if (withLog) {
            lastCrash()?.let { sb.append("\n**Last crash**\n\n```\n").append(clean(it).joinToString("\n")).append("\n```\n") }
            val log = clean(Graph.runtime.log.value.takeLast(60))
            if (log.isNotEmpty()) sb.append("\n**Server log (last lines)**\n\n```\n").append(log.joinToString("\n")).append("\n```\n")
        }
        return sb.toString()
    }

    private fun crashFile() = java.io.File(Graph.app.filesDir, "last-crash.txt")

    /**
     * A crash closes the app before anyone can see why. Its first lines are kept in a file, and the next bug
     * report carries them (with the log, after the same cleaning), so "it crashed" comes with a cause.
     */
    fun recordCrashes(app: android.app.Application) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            // the phone's own system went down and took every app with it: nothing here to report (#38)
            val system = generateSequence(e) { it.cause }.any { it is android.os.DeadSystemException }
            val again = System.currentTimeMillis() - java.io.File(app.filesDir, "last-crash.txt").lastModified() < 60_000
            if (!system) runCatching {
                val trace = android.util.Log.getStackTraceString(e).lines().filter { it.isNotBlank() }.take(24)
                java.io.File(app.filesDir, "last-crash.txt").writeText(
                    "${java.time.LocalDateTime.now().withNano(0)}, ${BuildConfig.VERSION_NAME}, thread ${t.name}\n" + trace.joinToString("\n"),
                )
            }
            // open in front of the user: it comes back by itself, on the home screen. Twice within a minute means
            // that doesn't help, and Android's own message is better than a loop
            if (!system && !again && runCatching { Graph.chats.foreground }.getOrDefault(false)) {
                val back = runCatching {
                    app.startActivity(Intent().setClassName(app, "app.ocmobile.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                }.isSuccess
                if (back) { android.os.Process.killProcess(android.os.Process.myPid()); kotlin.system.exitProcess(10) }
            }
            prev?.uncaughtException(t, e)
        }
    }

    /** A crash of the past week not yet offered as a report: its error line, to ask once after the restart. */
    fun unseenCrash(): String? = runCatching {
        val f = crashFile()
        if (f.lastModified() <= (Graph.prefs.crashSeen.toLongOrNull() ?: 0L)) return null
        lastCrash()?.getOrNull(1)?.trim()
    }.getOrNull()

    fun crashOffered() { Graph.prefs.crashSeen = crashFile().lastModified().toString() }

    /** The last crash of the past week, if any. */
    private fun lastCrash(): List<String>? = runCatching {
        val f = crashFile()
        if (!f.exists() || System.currentTimeMillis() - f.lastModified() > 7 * 24 * 3600_000L) null else f.readLines()
    }.getOrNull()

    /** Removes the server password and anything that looks like keys and tokens from log lines. */
    private fun clean(lines: List<String>): List<String> {
        val pass = runCatching { Graph.prefs.serverPassword }.getOrDefault("")
        val secret = Regex("""(?i)(password|token|secret|api[_-]?key|authorization)(["'\s:=]+)\S+""")
        val keyLike = Regex("""\b(sk|ghp|gho|ghu|github_pat|xox[abp])[-_][A-Za-z0-9_\-]{8,}""")
        return lines.map { l ->
            var s = if (pass.isNotEmpty()) l.replace(pass, "***") else l
            s = secret.replace(s) { it.groupValues[1] + it.groupValues[2] + "***" }
            keyLike.replace(s, "***")
        }
    }

    fun open(ctx: Context, title: String, what: String, withLog: Boolean) = openIssue(ctx, title, body(what, withLog))

    /** A new issue on GitHub with [title] and [body] filled in; the user sees it there before sending. */
    fun openIssue(ctx: Context, title: String, body: String) {
        var b = body
        fun url() = "https://github.com/$REPO/issues/new?title=" + Uri.encode(title.ifBlank { "Bug: " }) + "&body=" + Uri.encode(b)
        // if it doesn't fit, trim the log from the top first, then drop it entirely, then cut the end
        while (url().length > MAX_URL && b.contains("**Server log")) {
            val lines = b.lines().toMutableList()
            val head = lines.indexOfFirst { it.startsWith("**Server log") }
            val start = head + 3
            if (start >= lines.size - 2) { b = lines.take(head).joinToString("\n").trimEnd(); break }
            lines.removeAt(start); b = lines.joinToString("\n")
        }
        while (url().length > MAX_URL && b.length > 200) b = b.dropLast(maxOf(100, b.length / 10))
        ctx.openIn(Intent(Intent.ACTION_VIEW, Uri.parse(url())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ---- telling the agent instead of filling a form ----

    /** The folder of the "report a bug" chat: the details for the agent, its rules, and the issue it writes. */
    const val CHAT_DIR = "/root/.config/cl0udly/report"

    /** The agent writes things into the Ubuntu files on this phone; a computer has its own. */
    val chatAvailable get() = Graph.paths.localSupported && !Graph.devices.isRemote

    /** Opens a new chat where the user just says what's wrong and the agent writes the issue. */
    suspend fun startChat(draft: String? = null): String {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val dir = Graph.paths.host(CHAT_DIR).apply { mkdirs() }
            java.io.File(dir, "issue.md").delete()
            java.io.File(dir, "context.md").writeText(body("", true).substringAfter("**Device**").let { "**Device**$it" })
            java.io.File(dir, "restart-server").delete()
            // the whole log the app keeps, for the agent to look into (cleaned the same way)
            java.io.File(dir, "server.log").writeText(clean(Graph.runtime.log.value).joinToString("\n"))
            java.io.File(dir, "AGENTS.md").writeText(RULES) // i18n-ignore
        }
        return Graph.chats.createSession(CHAT_DIR).id.also { id -> draft?.let { Graph.chats.draft(id, it) } }
    }

    /** The agent fixed something on the server that needs a restart: it can't restart the server it runs on itself. */
    fun restartAsked() = runCatching { Graph.paths.host("$CHAT_DIR/restart-server").isFile }.getOrDefault(false)

    fun restartServer() {
        runCatching { Graph.paths.host("$CHAT_DIR/restart-server").delete() }
        Graph.runtime.stopServer()
        Graph.scope.launch { kotlinx.coroutines.delay(1200); Graph.runtime.startServer() }
    }

    /** The issue the agent wrote in that chat: title and text, or null while there is none. */
    fun written(): Pair<String, String>? = runCatching {
        val f = Graph.paths.host("$CHAT_DIR/issue.md")
        if (!f.isFile) return null
        val lines = f.readLines()
        val i = lines.indexOfFirst { it.isNotBlank() }
        if (i < 0) return null
        val title = lines[i].trimStart('#', ' ').take(120)
        // what the agent copied from context.md is cleaned again: it could have pasted more of the log
        title to clean(lines.drop(i + 1)).joinToString("\n").trim()
    }.getOrNull()

    private val RULES = """
        # Problems and ideas for the cl0udly app

        The user tells you what went wrong in cl0udly (this Android app, a client for OpenCode) or what they'd like
        it to do. You run inside the same Ubuntu on the phone as the OpenCode server the app talks to. So:

        - a problem of the server or its setup you can often fix right here (below);
        - a problem of the app itself (its screens, buttons, crashes) you can't: its code is not here. For those
          you write a clear GitHub issue for its developer.

        First find out which one it is. If something important is missing, ask at most two short questions: what
        they did, what they expected, what happened instead, whether it happens again. Don't ask what is already
        said or in `context.md`.

        ## Fixing the server

        Signs it's the server: errors in a reply ("provider", "model not found", "config", "MCP", "fibers
        interrupted"), a connector or skill that doesn't load, a model or provider missing, the server not starting
        or restarting by itself, slow or stuck replies, a full disk.

        Where to look:
        - `server.log` here: the server's output as the app saw it (passwords and keys cut out);
        - `/root/.local/share/opencode/log/`: OpenCode's own logs, newest file last;
        - `/root/.config/opencode/opencode.jsonc`: the server's settings (providers, MCP connectors, agents, permissions);
        - `/root/.config/opencode/skills/`, `/root/.config/opencode/agent*/`: skills and helpers;
        - `/root/.cache/opencode/`: downloaded packages and plugins; `df -h` for space.

        What you may do:
        - fix a broken or wrong setting in opencode.jsonc (bad JSON, a removed model, a connector that can't start,
          a wrong path). Before any change copy the file to `<name>.bak-<date>`; after it check the JSON is valid;
        - remove or repair a skill or helper that breaks loading;
        - clear `/root/.cache/opencode` when a package or plugin is broken (it downloads again);
        - free space by removing caches and temporary files, never the user's files.

        Never: change or show what is in `/root/.local/share/opencode/auth.json` (keys and logins), delete chats,
        projects or the user's files, stop or kill the `opencode` process (it is the one running you), change
        entries named `phone` or starting with `team-`/`cl0udly` (the app manages them).

        Say in plain words what was wrong and what you changed. When the change needs the server to restart
        (most changes to opencode.jsonc do), create an empty file `restart-server` in this folder: a "Restart
        server" button appears above the input. Tell the user to tap it once your reply is done, and that this chat
        stays. If the fix didn't help, put the `.bak` file back and write the issue instead.

        ## Writing an issue

        If it's a wish you can do right now without the app changing (a skill, an instruction, a helper), say so
        and offer to do it. Still write the issue if they want one.

        Write `issue.md` in this folder, in English (translate their words):
        - first line: `# ` and a short title (under 70 characters);
        - **What happened**, **Steps**, **Expected** (for an idea: **Idea**, **Why**); if you fixed part of it on
          the server, **Fixed on the server** with what you changed;
        - then everything from `context.md` as it is: the phone, the crash, the log.
        Nothing private: no names, keys, passwords, the user's files or chats.

        Tell the user, in their language, that the "Send to GitHub" button above the input opens the issue, and
        they see it there before sending. If they want changes, rewrite `issue.md`.
    """.trimIndent()

    // simpleName is minified in the release build ("wj2"), so name the states here
    private fun stateName(s: app.ocmobile.runtime.RuntimeState) = when (s) {
        is app.ocmobile.runtime.RuntimeState.NotInstalled -> "not installed"
        is app.ocmobile.runtime.RuntimeState.Installing -> "installing"
        is app.ocmobile.runtime.RuntimeState.InstallFailed -> "install failed: ${s.message}"
        is app.ocmobile.runtime.RuntimeState.Stopped -> "stopped"
        is app.ocmobile.runtime.RuntimeState.Starting -> "starting"
        is app.ocmobile.runtime.RuntimeState.Running -> "running ${s.version}"
        is app.ocmobile.runtime.RuntimeState.Crashed -> "crashed: ${s.message}"
    }
}
