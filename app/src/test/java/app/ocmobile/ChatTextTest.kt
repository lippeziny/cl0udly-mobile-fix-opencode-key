package app.ocmobile

import app.ocmobile.api.MessageInfo
import app.ocmobile.api.MessageWithParts
import app.ocmobile.api.OcJson
import app.ocmobile.api.Part
import app.ocmobile.data.ChatExport
import app.ocmobile.ui.screens.findIn
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatTextTest {
    private fun part(json: String) = Part(OcJson.parseToJsonElement(json) as JsonObject)
    private fun msg(role: String, vararg parts: String) = MessageWithParts(MessageInfo(id = "m", role = role), parts.map(::part))

    @Test fun findsEveryPlaceOldestFirst() {
        val f = findIn(listOf("a" to "Ёлка и ещё ёлка", "b" to "nothing", "c" to "в конце елка"), "ёлка")
        assertEquals(listOf("a", "a", "c"), f.map { it.messageId })
        assertTrue(f[0].at < f[1].at)
        assertTrue(findIn(listOf("a" to "abc"), "a").isEmpty()) // one letter is everywhere
        assertEquals(3, findIn(listOf("a" to "aaaa"), "aa").size)
        assertEquals("with too many places the newest stay", "z", findIn(listOf("a" to "xx", "z" to "xx"), "xx", limit = 1).single().messageId)
    }

    @Test fun aChatAsMarkdown() {
        val md = ChatExport.markdown("Fix the build", listOf(
            msg("user", """{"type":"text","text":"It fails"}""", """{"type":"text","synthetic":true,"text":"Now: Monday"}""", """{"type":"file","filename":"log.png","url":"data:x"}"""),
            msg("assistant", """{"type":"reasoning","text":"secret thoughts"}""", """{"type":"tool","tool":"bash","state":{"input":{"command":"./gradlew build\nsecond"}}}""", """{"type":"tool","tool":"edit","state":{"input":{"filePath":"/root/a.kt"}}}"""),
            msg("assistant", """{"type":"text","text":"Done."}"""),
        ))
        assertEquals("""
            # Fix the build

            ## You

            It fails

            > Attached: log.png

            ## cl0udly

            > `./gradlew build`
            > Edited: /root/a.kt

            Done.

        """.trimIndent(), md)
        assertFalse("Monday" in md || "secret" in md)
    }
}
