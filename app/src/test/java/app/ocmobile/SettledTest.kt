package app.ocmobile

import app.ocmobile.data.ScheduledTask
import app.ocmobile.data.Scheduler
import app.ocmobile.data.settled
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class SettledTest {
    @Test fun whatEventsChangedWinsOverAnOlderAnswer() {
        val before = mapOf("a" to "busy", "b" to "busy")
        // while the server was asked: b finished, c started
        val now = mapOf("a" to "busy", "c" to "busy")
        assertEquals(mapOf("a" to "busy", "c" to "busy"), settled(before, now, mapOf("a" to "busy", "b" to "busy")))
        // the server knows a chat the app doesn't, and two it knew have ended unseen
        assertEquals(mapOf("d" to "busy"), settled(before, before, mapOf("d" to "busy")))
    }

    private fun at(day: Int, hour: Int) = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, day, hour, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    @Test fun aWeeklyTaskKeepsItsDay() {
        // Monday 21 December 2026, 10:00
        val t = ScheduledTask("x", "t", "p", "/", 10, 0, "weekly", day = Calendar.MONDAY)
        assertEquals(at(21, 10), Scheduler.nextTime(t, at(21, 9)))
        assertEquals(at(28, 10), Scheduler.nextTime(t, at(21, 10)))
        // the app started again on Tuesday morning: still next Monday, not today
        assertEquals(at(28, 10), Scheduler.nextTime(t, at(22, 9)))
        assertEquals(at(23, 10), Scheduler.nextTime(t.copy(repeat = "daily"), at(22, 11)))
    }
}
