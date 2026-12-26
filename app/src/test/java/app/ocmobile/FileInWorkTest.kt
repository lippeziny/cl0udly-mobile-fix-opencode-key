package app.ocmobile

import app.ocmobile.api.OcJson
import app.ocmobile.api.Part
import app.ocmobile.ui.components.fileInWork
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which file the chat shows being written. */
class FileInWorkTest {
    private fun part(id: String, tool: String, status: String) = Part(OcJson.parseToJsonElement("""{"id":"$id","type":"tool","tool":"$tool","state":{"status":"$status","input":{}}}""") as JsonObject)
    private val none = emptySet<String>()

    @Test fun theOneBeingWritten() {
        val parts = listOf(part("a", "bash", "completed"), part("b", "write", "pending"))
        assertEquals("b", fileInWork(parts, true, none, none)?.id)
        assertNull("read is no writing", fileInWork(listOf(part("a", "read", "running")), true, none, none))
    }

    /** A task killed half-way: its step says "pending" for good, and the card counted seconds in an old chat. */
    @Test fun notOneLeftHalfWay() = assertNull(fileInWork(listOf(part("a", "write", "pending")), false, none, none))

    @Test fun notOneFromHistory() = assertNull(fileInWork(listOf(part("a", "write", "completed")), false, setOf("a"), none))

    /** Done, but its card is still showing the text: the reply may already be going on. */
    @Test fun finishesItsCard() = assertEquals("a", fileInWork(listOf(part("a", "edit", "completed")), false, none, none)?.id)

    /** Two files one after another: once the second has folded, the first isn't played again. */
    @Test fun neverGoesBack() {
        val parts = listOf(part("a", "write", "completed"), part("b", "write", "completed"))
        assertEquals("b", fileInWork(parts, true, none, none)?.id)
        assertNull(fileInWork(parts, true, none, setOf("b")))
    }
}
