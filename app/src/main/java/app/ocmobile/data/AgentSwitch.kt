package app.ocmobile.data

import app.ocmobile.Graph

/**
 * Picking the agent from the composer chip and the plan-mode switch. The list is every primary agent the server
 * knows — build, plan and the ones installed in the agent folder (Jailbreak): the chip goes round all of them, so
 * leaving plan or Jailbreak never strands you on build only. Plan mode remembers who was on before it, and
 * turning it off comes back to that agent.
 */
object AgentSwitch {
    /** What every agent picker lists: primary agents, or build and plan until the server's list arrives. */
    fun listed(agents: List<app.ocmobile.api.AgentInfo>): List<app.ocmobile.api.AgentInfo> =
        agents.filter { it.mode != "subagent" && !it.hidden }.ifEmpty {
            listOf(
                app.ocmobile.api.AgentInfo("build", "Makes changes and runs commands"),
                app.ocmobile.api.AgentInfo("plan", "Reads and plans, doesn't change files"),
            )
        }

    fun all(): List<String> {
        val known = Graph.catalog.agents.value.filter { it.mode != "subagent" && !it.hidden }.map { it.name }
        return (listOf("build", "plan") + known).distinct()
    }

    /** The next primary agent in the cycle, for a tap on the composer chip. */
    fun next(): String {
        val list = all()
        val i = list.indexOf(Graph.prefs.agent)
        return list[(i + 1) % list.size]
    }

    /** Selects [name] from a list; leaves the agent plan mode returns to alone when it is plan itself. */
    fun pick(name: String) {
        val p = Graph.prefs
        if (p.agent != "plan" && p.agent.isNotBlank()) p.agentBeforePlan = p.agent
        p.agent = name
    }

    fun setPlan(on: Boolean) {
        val p = Graph.prefs
        if (on) {
            if (p.agent != "plan") p.agentBeforePlan = p.agent.ifBlank { "build" }
            p.agent = "plan"
        } else {
            val back = p.agentBeforePlan.ifBlank { "build" }
            p.agent = if (back == "plan") "build" else back
        }
    }
}
