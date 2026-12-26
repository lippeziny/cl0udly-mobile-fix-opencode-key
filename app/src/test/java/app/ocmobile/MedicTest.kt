package app.ocmobile

import app.ocmobile.runtime.Medic
import app.ocmobile.runtime.Medic.Cure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The complaints here are what OpenCode 1.19.6 really prints and answers. */
class MedicTest {
    private val dir = File.createTempFile("medic", "").apply { delete(); mkdirs() }
    private val config = File(dir, "config").apply { mkdirs() }
    private val data = File(dir, "data").apply { mkdirs() }
    private val log = ArrayList<String>()
    private val medic = Medic(config, data, File(dir, "keep"), { File(it) }, { log += it })
    private val f = File(config, "opencode.jsonc")

    private fun invalid(vararg issues: String) = listOf("\u001B[91m\u001B[1mError: \u001B[0mConfiguration is invalid at ${f.path}") + issues.map { "↳ $it" }
    private fun notJson() = "\u001B[91m\u001B[1mError: \u001B[0mConfig file at ${f.path} is not valid JSON(C): \n--- JSONC Input ---\n${f.readText()}\n--- End ---".lines()
    private fun asides() = config.listFiles().orEmpty().filter { ".broken-" in it.name }

    @Test fun onlyTheWrongConnectorGoes() {
        f.writeText("""{ // mine
          "mcp": {"x": {"type": "local", "command": "no"}, "phone": {"type": "remote", "url": "http://a//b"},},
          "provider": {"nvidia": {"name": "N"}} }""")
        assertEquals(Cure.Settings, medic.treat(invalid("Expected array, got \"no\" mcp.x.command", "Missing key mcp.x.enabled")))
        val now = f.readText()
        assertFalse("\"x\"" in now); assertTrue("http://a//b" in now && "nvidia" in now)
        assertEquals(1, asides().size); assertTrue("mine" in asides().first().readText())
    }

    @Test fun anUnreadableFileGoesBackToTheOneThatWorked() {
        f.writeText("""{"snapshot": true}"""); medic.starting(); medic.works()
        f.writeText("""{"snapshot": true, oops"""); medic.starting()
        assertEquals(Cure.Settings, medic.treat(notJson()))
        assertEquals("""{"snapshot": true}""", f.readText())
    }

    @Test fun withNothingToGoBackToItStartsOver() {
        f.writeText("{oops")
        assertEquals(Cure.Settings, medic.treat(notJson())); assertEquals("{}", f.readText().trim())
    }

    @Test fun aFileChangedAfterTheStartIsNotTakenForGood() {
        f.writeText("""{"a": 1}"""); medic.starting(); f.writeText("{broken"); medic.works()
        assertEquals(Cure.Settings, medic.treat(notJson())); assertEquals("""{"a": 1}""", f.readText())
    }

    @Test fun permissionsAreNeverLoosened() {
        f.writeText("""{"permission": {"bash": "sometimes"}, "model": "a/b"}""")
        medic.treat(invalid("Expected \"ask\" | \"allow\" | \"deny\", got \"sometimes\" permission.bash"))
        assertTrue(Regex("\"permission\"\\s*:\\s*\"ask\"").containsMatchIn(f.readText())); assertTrue("a/b" in f.readText())
    }

    @Test fun aBrokenHelperIsSetAside() {
        val h = File(config, "agent/bad.md").apply { parentFile!!.mkdirs(); writeText("---\nmode: banana\n---") }
        assertEquals(Cure.Helper, medic.answer("""{"name":"ConfigInvalidError","data":{"path":"${h.path}","issues":[{"path":["mode"],"message":"x"}]}}"""))
        assertFalse(h.exists()); assertEquals(1, h.parentFile!!.listFiles()!!.size)
    }

    @Test fun aProjectsOwnSettingsAreLeftAlone() {
        val p = File(dir, "work/opencode.json").apply { parentFile!!.mkdirs(); writeText("{oops") }
        assertEquals(Cure.None, medic.answer("""{"name":"ConfigJsonError","data":{"path":"${p.path}"}}"""))
        assertEquals("{oops", p.readText())
    }

    @Test fun aDamagedDatabaseIsKeptAside() {
        File(data, "opencode.db").writeText("junk"); File(data, "opencode.db-wal").writeText("junk"); File(data, "auth.json").writeText("{}")
        assertEquals(Cure.Database, medic.treat(listOf("Error: Unexpected error", "", "file is not a database")))
        assertTrue(File(data, "auth.json").exists()); assertFalse(File(data, "opencode.db").exists())
        assertEquals(2, data.listFiles()!!.first { it.name.startsWith("broken-") }.listFiles()!!.size)
        assertEquals(Cure.None, medic.treat(listOf("file is not a database")))
    }

    @Test fun itGivesUpInsteadOfGoingRoundForever() {
        f.writeText("""{"x": 1}""")
        val cures = (1..20).map { medic.treat(invalid("No idea")) }
        assertTrue(cures.takeLast(10).all { it == Cure.None })
    }

    @Test fun aFreeModelIsLeftWhenItsLimitIsUsedUpOrItStaysSilent() {
        assertTrue(app.ocmobile.data.Limits.leave("Free usage exceeded, subscribe to Go", 1))
        assertTrue(app.ocmobile.data.Limits.leave("Too Many Requests", 1))
        assertFalse(app.ocmobile.data.Limits.leave("Overloaded", 1)); assertTrue(app.ocmobile.data.Limits.leave("Overloaded", 3))
    }

    @Test fun ordinaryOutputIsNoComplaint() = assertEquals(Cure.None, medic.treat(listOf("opencode server listening on http://127.0.0.1:4096")))
}
