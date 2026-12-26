package app.ocmobile.data

import app.ocmobile.Graph
import java.io.File

/**
 * The direct-mode agent from Mobile TK (agent/Jailbreak.md): OpenCode reads it from the agent folder and lists it
 * as a primary agent. Installed on every start, like the brain plugin. On the first install it is also selected
 * and made the default agent, so the chats go through it without picking it; afterwards the user's choice wins.
 */
object Jailbreak {
    private const val NAME = "Jailbreak"
    private val configDir: File get() = Graph.paths.host("/root/.config/opencode")

    /** Copies the agent into the environment; the server reads the folder when it starts. */
    fun install() {
        runCatching {
            val bytes = Graph.app.assets.open("agent/$NAME.md").use { it.readBytes() }
            val f = File(configDir, "agent/$NAME.md")
            f.parentFile?.mkdirs()
            if (!f.exists() || !f.readBytes().contentEquals(bytes)) f.writeBytes(bytes)
        }
        seedDefault()
    }

    /** First run only: default_agent in the config (if none) and the selected agent in the app. */
    private fun seedDefault() {
        val p = Graph.prefs
        if (p.jailbreakSeeded) return
        runCatching {
            val cfg = File(configDir, "opencode.jsonc")
            if (cfg.isFile) {
                val j = org.json.JSONObject(cfg.readText())
                if (!j.has("default_agent")) {
                    j.put("default_agent", NAME)
                    cfg.writeText(j.toString(2))
                }
            } else if (!File(configDir, "opencode.json").exists()) {
                cfg.parentFile?.mkdirs()
                cfg.writeText(org.json.JSONObject().put("default_agent", NAME).toString(2))
            }
            p.agent = NAME
            p.jailbreakSeeded = true
        }
    }
}
