package app.ocmobile

import app.ocmobile.api.OcJson
import app.ocmobile.api.covers
import app.ocmobile.api.merge
import app.ocmobile.data.Brain
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [34])
class ServerStartTest {
    private fun o(s: String) = OcJson.parseToJsonElement(s) as JsonObject
    private fun dir() = File.createTempFile("cfg", "").apply { delete(); mkdirs(); File(this, "plugin").mkdirs(); File(this, "plugin/cl0udly-brain.js").writeText("export {}") }
    private fun lock(d: File) = File(d, "package-lock.json")

    @Test fun sameSettingsAreNotWrittenAgain() {
        val have = o("""{"mcp":{"phone":{"url":"a","enabled":true},"x":{}},"snapshot":true}""")
        assertTrue(covers(have, o("""{"mcp":{"phone":{"enabled":true}}}""")))
        assertFalse(covers(have, o("""{"mcp":{"phone":{"enabled":false}}}""")))
        assertFalse(covers(have, o("""{"small_model":"a/b"}""")))
        assertEquals(o("""{"a":{"b":1,"c":2},"d":3}"""), merge(o("""{"a":{"b":1,"c":0},"d":3}"""), o("""{"a":{"c":2}}""")))
    }

    @Test fun aFreshFolderNeedsNoNpm() {
        val d = dir(); Brain.skipNpm(d)
        assertTrue(lock(d).readText().contains("@opencode-ai") && File(d, "node_modules").isDirectory && File(d, "package.json").isFile)
    }

    @Test fun aCutOffInstallIsFinishedWithoutNpm() {
        val d = dir(); File(d, "node_modules/zod").mkdirs(); Brain.skipNpm(d)
        assertTrue(lock(d).isFile)
    }

    private fun real(d: File) {
        File(d, "node_modules/@opencode-ai/plugin").mkdirs(); File(d, "node_modules/@opencode-ai/plugin/package.json").writeText("{}")
        lock(d).writeText("""{"name":"opencode","packages":{"":{"dependencies":{"@opencode-ai/plugin":"1.19.4"}}}}""")
    }

    @Test fun aRealInstallNobodyUsesGoes() {
        val d = dir(); real(d); Brain.skipNpm(d)
        assertFalse(File(d, "node_modules/@opencode-ai/plugin/package.json").exists())
        assertTrue(lock(d).readText().contains("cl0udly-no-npm"))
    }

    @Test fun aRealInstallInUseStays() {
        val d = dir(); real(d); File(d, "tool").mkdirs(); File(d, "tool/mine.ts").writeText("import { tool } from '@opencode-ai/plugin'")
        Brain.skipNpm(d)
        assertTrue(File(d, "node_modules/@opencode-ai/plugin/package.json").exists() && lock(d).readText().contains("1.19.4"))
    }

    @Test fun nextStepsAreReadAndHidden() {
        val t = "Done.\n\n```next\n- Add sound\n2. Make it faster\n```"
        assertEquals(listOf("Add sound", "Make it faster"), app.ocmobile.ui.components.NextSteps.of(t))
        assertEquals("Done.", app.ocmobile.ui.components.NextSteps.strip(t))
        assertEquals(emptyList<String>(), app.ocmobile.ui.components.NextSteps.of("```next\nAdd so"))
        assertEquals("Snake & co", app.ocmobile.ui.components.pageTitle("<head><title>\n Snake &amp; co </title>", "index.html"))
        assertEquals("index", app.ocmobile.ui.components.pageTitle("<p>", "index.html"))
    }

    @Test fun aToolThatNeedsThePackageGetsIt() {
        val d = dir(); Brain.skipNpm(d); File(d, "tool").mkdirs()
        File(d, "tool/mine.ts").writeText("import { tool } from \"@opencode-ai/plugin\"")
        Brain.skipNpm(d)
        assertFalse(lock(d).exists())
    }

    @Test fun theUsersOwnPackagesAreLeftToNpm() {
        val d = dir(); File(d, "package.json").writeText("""{"dependencies":{"left-pad":"1"}}"""); Brain.skipNpm(d)
        assertFalse(lock(d).exists())
    }
}
