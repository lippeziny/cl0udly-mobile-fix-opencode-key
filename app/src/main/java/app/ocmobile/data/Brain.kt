package app.ocmobile.data

import app.ocmobile.Graph
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * cl0udly's working rules for OpenCode, the same plugin as in cl0udly for desktop
 * (assets/brain/cl0udly-brain.js): brief replies and a check of every step, long tool output cut
 * to its head and tail with the whole text in a file, and a nudge when the same call repeats.
 * The plugin re-reads cl0udly-brain.json on every request; the helpers' list goes with
 * the team note ([Team.instruction]), so the json leaves it empty.
 */
object Brain {
    private const val PLUGIN = "cl0udly-brain.js"
    private val configDir: File get() = Graph.paths.host("/root/.config/opencode")

    /** Copies the plugin into the environment; the server loads it when it starts. */
    fun install() {
        runCatching {
            val bytes = Graph.app.assets.open("brain/$PLUGIN").use { it.readBytes() }
            val f = File(configDir, "plugin/$PLUGIN")
            f.parentFile?.mkdirs()
            if (!f.exists() || !f.readBytes().contentEquals(bytes)) f.writeBytes(bytes)
        }
        writeSettings()
    }

    /**
     * What the server would otherwise fetch from npm before it loads any plugin: OpenCode puts "@opencode-ai/plugin"
     * (30 MB) into its config folder and every first request waits for it, minutes on a weak phone and for good
     * where npm is closed. Our plugin doesn't use that package, so the folder is marked as already set up. A plugin or
     * tool of the user's own that does import it gets the real one. Runs before each start of the server.
     */
    fun skipNpm(dir: File = configDir) {
        runCatching {
            val real = File(dir, "node_modules/$NPM/package.json").isFile
            val lock = File(dir, "package-lock.json")
            val needed = listOf("plugin", "plugins", "tool", "tools").flatMap { File(dir, it).listFiles().orEmpty().toList() }
                .any { it.isFile && it.name != PLUGIN && it.length() < 2_000_000 && it.readText().contains(NPM) }
            if (needed) {
                // our mark goes, so the server installs the package
                if (!real && lock.isFile && lock.readText().contains(MARK)) { lock.delete(); File(dir, "node_modules/$NPM").delete() }
                return
            }
            fun deps(f: File, at: (org.json.JSONObject) -> org.json.JSONObject?) = runCatching { at(org.json.JSONObject(f.readText()))?.optJSONObject("dependencies") }.getOrNull()
            // packages of the user's own not installed yet: that is npm's job
            val want = deps(File(dir, "package.json")) { it }?.keys()?.asSequence()?.toSet().orEmpty() - NPM
            val have = deps(lock) { it.optJSONObject("packages")?.optJSONObject("") }?.keys()?.asSequence()?.toSet().orEmpty()
            if (want.isNotEmpty()) return
            // the package itself, fetched by an earlier version for nothing: 30 MB in two thousand files
            if (real) app.ocmobile.runtime.Storage.deleteTree(File(dir, "node_modules"))
            else if (NPM in have && File(dir, "node_modules").isDirectory) return
            val dep = org.json.JSONObject().put(NPM, "*")
            File(dir, "node_modules/$NPM").mkdirs()
            File(dir, "package.json").let { if (!it.isFile) it.writeText(org.json.JSONObject().put("dependencies", dep).toString()) }
            lock.writeText(org.json.JSONObject().put("name", MARK).put("lockfileVersion", 3).put("requires", true)
                .put("packages", org.json.JSONObject().put("", org.json.JSONObject().put("dependencies", dep))).toString())
        }
    }

    private const val NPM = "@opencode-ai/plugin"
    private const val MARK = "cl0udly-no-npm"

    fun writeSettings() {
        runCatching {
            val p = Graph.prefs
            configDir.mkdirs()
            File(configDir, "cl0udly-brain.json").writeText(buildJsonObject {
                put("style", p.brainStyle)
                put("pruneChars", p.brainPrune.toIntOrNull() ?: 8000)
                put("commandMinutes", p.commandMinutes.toIntOrNull() ?: 10)
                put("helpers", buildJsonArray { })
            }.toString())
        }
    }
}
