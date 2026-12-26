package app.ocmobile.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.ocmobile.Graph
import app.ocmobile.runtime.RuntimeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.Calendar

/** Scheduled task: at the given time it creates a session in the project and sends the prompt to it. */
@Serializable
data class ScheduledTask(
    val id: String,
    val title: String,
    val prompt: String,
    val directory: String,
    val hour: Int,
    val minute: Int,
    val repeat: String,          // once | daily | weekly
    val enabled: Boolean = true,
    val lastRun: Long = 0,
    /** Weekly: the day it runs on, as in [Calendar.DAY_OF_WEEK]; 0 in tasks from before it was kept. */
    val day: Int = 0,
)

object Scheduler {
    private val json = Json { ignoreUnknownKeys = true }
    val tasks = MutableStateFlow<List<ScheduledTask>>(emptyList())

    fun load(ctx: Context) {
        tasks.value = runCatching { json.decodeFromString(ListSerializer(ScheduledTask.serializer()), Graph.prefs.scheduledJson) }.getOrDefault(emptyList())
        // the day of a weekly task used to be whatever day the app started on, so after a restart it moved
        if (tasks.value.any { it.repeat == "weekly" && it.day == 0 })
            save(ctx, tasks.value.map { t -> if (t.repeat == "weekly" && t.day == 0) t.copy(day = dayOf(t.lastRun.takeIf { it > 0 } ?: System.currentTimeMillis())) else t })
        tasks.value.forEach { arm(ctx, it) }
    }

    fun dayOf(t: Long): Int = Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.DAY_OF_WEEK)

    private fun save(ctx: Context, l: List<ScheduledTask>) {
        Graph.prefs.scheduledJson = json.encodeToString(ListSerializer(ScheduledTask.serializer()), l)
        tasks.value = l
    }

    fun upsert(ctx: Context, t: ScheduledTask) {
        save(ctx, tasks.value.filterNot { it.id == t.id } + t)
        if (t.enabled) arm(ctx, t) else cancel(ctx, t.id)
    }

    fun remove(ctx: Context, id: String) { cancel(ctx, id); save(ctx, tasks.value.filterNot { it.id == id }) }

    fun nextTime(t: ScheduledTask, from: Long = System.currentTimeMillis()): Long {
        val c = Calendar.getInstance().apply { timeInMillis = from; set(Calendar.HOUR_OF_DAY, t.hour); set(Calendar.MINUTE, t.minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val day = t.day.takeIf { t.repeat == "weekly" && it in 1..7 }
        while (c.timeInMillis <= from || day != null && c.get(Calendar.DAY_OF_WEEK) != day) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    private fun pending(ctx: Context, id: String) =
        PendingIntent.getBroadcast(ctx, id.hashCode(), Intent(ctx, Receiver::class.java).putExtra("id", id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun arm(ctx: Context, t: ScheduledTask) {
        if (!t.enabled) return
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTime(t), pending(ctx, t.id))
    }

    private fun cancel(ctx: Context, id: String) { (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(ctx, id)) }

    /**
     * Runs a task now. The phone may have closed the app since: the server is started and waited for (it used to
     * fail at once, with a message nobody was there to see), and a run that didn't work out leaves a notification.
     */
    private suspend fun run(app: Context, t: ScheduledTask) {
        // the next time first: whatever happens to this run, the task stays on
        upsert(app, t.copy(lastRun = System.currentTimeMillis(), enabled = t.repeat != "once"))
        val wake = (app.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "ocmobile:scheduled")
            .apply { setReferenceCounted(false); acquire(15 * 60_000L) }
        try {
            if (!Graph.devices.isRemote && Graph.runtime.state.value !is RuntimeState.Running) {
                Graph.runtime.startServer()
                withTimeoutOrNull(6 * 60_000L) { Graph.runtime.state.first { it is RuntimeState.Running } }
                    ?: error(I18n.t("OpenCode didn't start"))
            }
            val s = Graph.chats.createSession(t.directory)
            Graph.chats.send(app, s.id, t.prompt, emptyList())
            // awake while it works, up to the limit above
            withTimeoutOrNull(10 * 60_000L) { delay(5_000); Graph.chats.statuses.first { it[s.id] == null } }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            PhoneBridge.notify(I18n.t("A scheduled task didn't run") + ": " + t.title, e.message ?: I18n.t("Open cl0udly and try again"), 0x7000 + (t.id.hashCode() and 0xfff))
        } finally { if (wake.isHeld) wake.release() }
    }

    class Receiver : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            // after the phone restarts Android has forgotten every alarm; the app's own start sets them again
            if (intent.action == Intent.ACTION_BOOT_COMPLETED) return
            val id = intent.getStringExtra("id") ?: return
            val t = tasks.value.firstOrNull { it.id == id && it.enabled } ?: return
            val app = ctx.applicationContext
            val pr = goAsync()
            val job = Graph.scope.launch { run(app, t) }
            // Android gives a receiver a minute; by then the server's own service keeps the app going
            Graph.scope.launch { withTimeoutOrNull(9_000) { job.join() }; pr.finish() }
        }
    }
}
