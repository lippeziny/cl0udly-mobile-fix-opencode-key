package app.ocmobile.data

import android.content.Context
import android.net.Uri
import app.ocmobile.Graph
import app.ocmobile.api.EventHub
import app.ocmobile.api.OcJson
import app.ocmobile.api.OpenCodeApi
import app.ocmobile.api.PermissionReq
import app.ocmobile.api.QuestionReq
import app.ocmobile.api.Session
import app.ocmobile.api.obj
import app.ocmobile.api.parsePermission
import app.ocmobile.api.parseQuestion
import app.ocmobile.api.str
import app.ocmobile.runtime.Egress
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Session list, statuses, permission requests and open chats: everything that comes over SSE. */
class ChatHub(private val api: OpenCodeApi, private val events: EventHub, private val prefs: Prefs) {
    private val all = MutableStateFlow<Map<String, Session>>(emptyMap())
    val sessions = MutableStateFlow<List<Session>>(emptyList())
    val statuses = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Text to put in the input when the chat opens (for example "/skill "). */
    val drafts = mutableMapOf<String, String>()
    fun draft(id: String, text: String) { drafts[id] = text }
    val permissions = MutableStateFlow<List<PermissionReq>>(emptyList())
    val questions = MutableStateFlow<List<QuestionReq>>(emptyList())
    private val QUESTION_WAIT = 10 * 60_000L
    val loaded = MutableStateFlow(false)
    /** Why sessions are retrying: free-tier limit, provider error and so on. */
    val retries = MutableStateFlow<Map<String, RetryInfo>>(emptyMap())

    /** A sent message the agent never started on: no work, no reply. What was typed comes back for "Send again". */
    class Stall(val text: String, val atts: List<Attachment>, val error: String?)
    val stalled = MutableStateFlow<Map<String, Stall>>(emptyMap())
    private val lastError = HashMap<String, String>()
    private val cutForSend = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** OpenCode's word for a turn that was cut off, not failed. */
    /** Replies sent on again after the provider cut them off, per chat, since the user's last message. */
    private val continued = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** The provider dropped the reply midway (a reseller's "stream interrupted"), not a failure of the request. */
    fun isCutOff(msg: String) = msg.lowercase().let { it.contains("stream_interrupted") || it.contains("stream interrupted") || it.contains("поток прерван") } // i18n-ignore

    /**
     * Picks the task up where the cut-off reply stopped, by sending "continue" the way a person would: the steps
     * already done stay (sending the message again would undo them). Three times at most per message, so a
     * provider that keeps cutting off doesn't burn the balance in a loop. Off in Settings.
     */
    private fun autoContinue(id: String): Boolean {
        val n = continued[id] ?: 0
        if (!prefs.autoContinue || n >= 3) return false
        continued[id] = n + 1
        Graph.scope.launch {
            kotlinx.coroutines.withTimeoutOrNull(15_000) { statuses.first { it[id] == null } }
            delay(2000)
            runCatching { send(Graph.app, id, I18n.t("Continue from where you stopped."), emptyList(), internal = true) }
                .onFailure { toasts.tryEmit(it.message ?: "Couldn't send again") }
        }
        return true
    }

    /**
     * The provider refused the request itself: too big, or cut on the way so its JSON no longer parses (a task that
     * looks at many pictures ends like that). OpenCode compacts by itself only when it knows the provider's words.
     */
    fun isTooBig(msg: String): Boolean {
        val m = msg.lowercase()
        if (m.contains("tool") || m.contains("function")) return false // i18n-ignore
        return m.contains("некорректный json") || m.contains("invalid json") || m.contains("json parse") || m.contains("unexpected end of json") || // i18n-ignore
            m.contains("too large") || m.contains("слишком больш") || m.contains("слишком длин") || m.contains("prompt is too long") || // i18n-ignore
            (m.contains("context") || m.contains("контекст")) && (m.contains("length") || m.contains("too long") || m.contains("maximum") || m.contains("window") || m.contains("exceed") || m.contains("превыш")) // i18n-ignore
    }

    /** Chats the app is compacting right now: the errors of that step are handled here, not shown one by one. */
    private val compacting = java.util.Collections.synchronizedSet(HashSet<String>())
    private val shrunk = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /**
     * Compacts a chat and says honestly whether it worked. A summary of a chat that no longer fits fails the same way
     * the chat did, so it is tried again (the server's plugin makes each next request smaller), and what a failed try
     * left behind is removed: OpenCode took it for an unfinished job and answered the next message with a summary.
     * [goOn]: then the task continues.
     */
    suspend fun compact(id: String, goOn: Boolean = false): Boolean {
        if (!compacting.add(id)) return false
        var done = false
        try {
            val dir = session(id)?.directory
            var why: String? = null
            for (attempt in 1..3) {
                val r = runCatching { api.summarize(id, dir, prefs.providerId, prefs.modelId) }
                if (r.isFailure) kotlinx.coroutines.withTimeoutOrNull(600_000) { delay(1500); statuses.first { it[id] == null } }
                if (stoppedByHand(id)) { dropFailedSummary(id); return false }
                val last = runCatching { api.messages(id, dir, 4) }.getOrNull()?.lastOrNull { !it.info.isUser }?.info
                if (last?.isSummary == true && last.error == null) { done = true; break }
                why = last?.errorMessage ?: r.exceptionOrNull()?.message
                dropFailedSummary(id)
                if (why == null || !isTooBig(why)) break
            }
            runCatching { chat(id).load() }
            if (!done) toasts.tryEmit(why?.let(::readable) ?: "Couldn't compact the chat")
        } finally { compacting.remove(id) }
        if (done && goOn) runCatching { send(Graph.app, id, I18n.t("Continue from where you stopped."), emptyList(), internal = true) }
            .onFailure { toasts.tryEmit(it.message ?: "Couldn't send again") }
        return done
    }

    /** Removes a compaction that failed or was stopped (the request for it and its empty answer). */
    private suspend fun dropFailedSummary(id: String) {
        val dir = session(id)?.directory
        val l = runCatching { api.messages(id, dir, 6) }.getOrNull() ?: return
        val i = l.indexOfLast { !it.info.isUser }
        if (i < 0 || !l[i].info.isSummary || l[i].info.error == null) return
        runCatching { api.deleteMessage(id, dir, l[i].info.id) }
        l.getOrNull(i - 1)?.takeIf { m -> m.info.isUser && m.parts.any { it.type == "compaction" } }?.let { runCatching { api.deleteMessage(id, dir, it.info.id) } }
        runCatching { chat(id).load() }
    }

    /** The request got too big: compact the chat and go on, twice at most per message of yours. */
    private fun shrinkAndGoOn(id: String): Boolean {
        val n = shrunk[id] ?: 0
        if (!prefs.autoContinue || n >= 2 || id in compacting) return false
        shrunk[id] = n + 1
        Graph.scope.launch {
            kotlinx.coroutines.withTimeoutOrNull(15_000) { statuses.first { it[id] == null } }
            delay(500)
            compact(id, goOn = true)
        }
        return true
    }

    private fun isInterrupt(msg: String) = msg.contains("interrupted", ignoreCase = true) || msg.contains("aborted", ignoreCase = true)

    /** A server error as one line a person can read: no stack trace, and the cut-off case in plain words. */
    private fun readable(msg: String): String =
        if (msg.contains("All fibers interrupted")) "The server cut the reply off. Send the message again." // i18n-ignore
        else msg.removePrefix("Error: ").lineSequence().first().trim().take(240) // i18n-ignore
    val toasts = MutableSharedFlow<String>(extraBufferCapacity = 8)

    private val chats = LinkedHashMap<String, Chat>()

    /** Tasks cut off when the server stopped: the chat offers to continue or cancel. */
    val interrupted = MutableStateFlow(prefs.interruptedIds.split(',').filter { it.isNotBlank() }.toSet())

    private fun saveBusy() { prefs.busyIds = statuses.value.filterValues { it != "idle" }.keys.joinToString(",") }

    fun dismissInterrupted(id: String) {
        interrupted.update { it - id }
        prefs.interruptedIds = interrupted.value.joinToString(",")
    }

    private val resumed = java.util.concurrent.ConcurrentHashMap<String, Int>()

    suspend fun resumeInterrupted(ctx: android.content.Context, id: String) {
        dismissInterrupted(id)
        send(ctx, id, I18n.t("The server was stopped in the middle of your last task. Check what is already done and continue from where you stopped."), emptyList())
    }

    /** [was] busy before the stop and is idle now: if the last reply is unfinished or cut off, it was interrupted. */
    private suspend fun findInterrupted(was: Set<String>, nowBusy: Set<String>) {
        val found = was.filter { it !in nowBusy && it in all.value && !isIncognito(it) }.filter { id ->
            val last = runCatching { api.messages(id, session(id)?.directory, 4) }.getOrNull()?.lastOrNull { !it.info.isUser }?.info
            last == null || last.time.completed == null || last.error != null
        }
        if (found.isNotEmpty()) {
            interrupted.update { it + found }
            prefs.interruptedIds = interrupted.value.joinToString(",")
            // long tasks (#19): picked up again by themselves when the server is back, if you allowed it
            // but not over and over: a task that brings the server down every time would never end
            if (prefs.autoResume) found.forEach { id ->
                val n = resumed[id] ?: 0
                if (n < 2) { runCatching { resumeInterrupted(Graph.app, id) }; resumed[id] = n + 1 }
            }
        }
    }

    fun start() {
        // Incognito sessions don't survive a restart: leftovers are deleted on start. Only the ones from before:
        // read after the pause, the list took an anonymous chat started in those seconds too ("Session not found")
        val leftovers = incognitoSet()
        Graph.scope.launch {
            delay(4000)
            leftovers.forEach { id -> runCatching { dropIncognito(id) } }
        }
        // Device switch (Remote control): everything tied to the previous server is reset.
        Graph.scope.launch {
            Graph.devices.activeId.drop(1).collect {
                chats.clear(); all.value = emptyMap(); sessions.value = emptyList(); statuses.value = emptyMap()
                permissions.value = emptyList(); questions.value = emptyList(); retries.value = emptyMap(); loaded.value = false
            }
        }
        // the chats of the last time are there at once, before the server is up
        Graph.scope.launch {
            val l = StartCache.sessions() ?: return@launch
            if (all.value.isEmpty() && !loaded.value && !Graph.devices.isRemote) { all.value = l.associateBy { it.id }; publish(); loaded.value = true }
        }
        Graph.scope.launch { events.events.collect(::handle) }
        Graph.scope.launch {
            events.generation.collect { g ->
                if (g > 0) {
                    refreshSessions()
                    // only what is looked at or working: every chat opened since the start was read again after each
                    // reconnect, which kept a slow phone's server busy, so the stream dropped again (#50)
                    val (live, idle) = chats.keys.toList().partition { inUse(it) }
                    idle.forEach { chats.remove(it) }
                    live.forEach { id -> chats[id]?.let { c -> launch { c.load() } } }
                }
            }
        }
    }

    fun session(id: String): Session? = all.value[id]

    /** All known sessions, including child ones (team helpers). */
    val allSessions: kotlinx.coroutines.flow.StateFlow<Map<String, Session>> get() = all

    /** Child sessions of [id]: helpers the main agent started with the task tool. */
    fun children(id: String): List<Session> = all.value.values.filter { it.parentID == id }.sortedBy { it.time.created }

    fun chat(id: String): Chat {
        chats[id]?.let { return it }
        // chats left behind go, the longest-open first: each keeps its pictures, and a day of them ran the app out of
        // memory (#51). Opening one again reads it from the server, as the first time
        val extra = chats.keys.filter { !inUse(it) }
        extra.take((extra.size - KEEP_CHATS + 1).coerceAtLeast(0)).forEach { chats.remove(it) }
        return Chat(id, api).also { it.directory = session(id)?.directory; chats[id] = it }
    }

    /** On a screen, answering, waiting for you, or being put right by the app: such a chat must keep its messages. */
    private fun inUse(id: String): Boolean = (viewers[id] ?: 0) > 0 || viewing == id || session(id)?.parentID?.let { p -> p.isNotBlank() && ((viewers[p] ?: 0) > 0 || viewing == p) } == true || statuses.value.containsKey(id) || id in compacting ||
        stopping.containsKey(id) || stalled.value.containsKey(id) || permissions.value.any { it.sessionID == id } || questions.value.any { it.sessionID == id } ||
        chats[id]?.messages?.any { it.id.startsWith("zzzz-local-") } == true

    fun forget(id: String) { chats.remove(id) }

    /**
     * A regular chat's own folder, /root/chats/<id>: its uploads and the files the agent makes for it, so chats
     * no longer share one uploads and one outbox folder (asked in issue #30). Null for code sessions, which work in
     * their project, and for a remote computer, whose disk the phone can't arrange.
     */
    fun workspace(id: String): String? {
        if (Graph.devices.isRemote) return null
        val s = session(id) ?: return null
        if (!isChat(s)) return null
        return "$CHAT_DIR/$id".also { Graph.paths.host("$it/outbox").mkdirs() }
    }

    /** The chat's folder goes with the chat. */
    private fun dropWorkspace(id: String, dir: String?) {
        if (Graph.devices.isRemote || dir?.trimEnd('/') != CHAT_DIR || id.isBlank() || '/' in id) return
        // without following links: an agent may have linked a project folder in there
        runCatching { app.ocmobile.runtime.Storage.deleteTree(Graph.paths.host("$CHAT_DIR/$id")) }
    }

    suspend fun refreshSessions() {
        val device = Graph.devices.activeId.value
        // read before anything is asked: a message sent while the list loads writes its own chat over this
        val wasBusy = prefs.busyIds.split(',').filter { it.isNotBlank() }.toSet()
        try {
            // OpenCode answers per project: without a folder it leaves out the sessions of git repositories
            // (each repo is a project of its own), so every project is also asked by its folder
            val repos = runCatching { api.projects() }.getOrNull().orEmpty()
                .mapNotNull { (it as? JsonObject)?.str("worktree") }.filter { it != "/" }.distinct().take(24)
            // the chats by themselves: asked together with the helpers, a busy agent's helpers filled the 500 and
            // older chats dropped off the list as if deleted. The recent ones with helpers are for showing those.
            val list = (api.listSessions(limit = 500, roots = true) + api.listSessions(limit = 300) +
                repos.flatMap { d -> runCatching { api.listSessions(directory = d, limit = 500, roots = true) + api.listSessions(directory = d, limit = 100) }.getOrDefault(emptyList()) })
                .distinctBy { it.id }
            // switched to another computer meanwhile: this is the old one's list
            if (Graph.devices.activeId.value != device) return
            all.value = list.associateBy { it.id }
            publish()
            loaded.value = true
            if (!Graph.devices.isRemote) StartCache.keep(list.filterNot { isIncognito(it.id) || it.id in leaving })
            // fetch what's waiting for an answer in every project that has sessions
            val dirs = list.map { it.directory }.distinct().take(12)
            val perms = ArrayList<PermissionReq>()
            val qs = ArrayList<QuestionReq>()
            val st = HashMap<String, String>()
            val permsBefore = permissions.value.associateBy { it.id }; val qsBefore = questions.value.associateBy { it.id }; val stBefore = statuses.value
            for (d in dirs) {
                // a folder that didn't answer keeps what was known about it: an agent waiting for an OK must not lose its card
                fun mine(sid: String) = session(sid)?.directory == d
                runCatching { api.permissions(d) }.onSuccess { perms += it }.onFailure { perms += permsBefore.values.filter { p -> mine(p.sessionID) } }
                runCatching { api.questions(d) }.onSuccess { qs += it }.onFailure { qs += qsBefore.values.filter { q -> mine(q.sessionID) } }
                runCatching { api.statuses(d) }.onSuccess { r -> r.forEach { (k, v) -> v.str("type")?.takeIf { it != "idle" }?.let { t -> st[k] = t } } }
                    .onFailure { st += stBefore.filterKeys(::mine) }
            }
            if (Graph.devices.activeId.value != device) return
            val (auto, manual) = perms.partition { autoAllows(it.permission) }
            permissions.value = settled(permsBefore, permissions.value.associateBy { it.id }, manual.associateBy { it.id }).values.toList()
            auto.forEach { r -> Graph.scope.launch { runCatching { api.replyPermission(r.id, session(r.sessionID)?.directory, "once") } } }
            questions.value = settled(qsBefore, questions.value.associateBy { it.id }, qs.associateBy { it.id }).values.toList()
            // before the cut-off tasks go on: they become busy, and the list from before that would say they aren't
            statuses.value = settled(stBefore, statuses.value, st)
            saveBusy()
            findInterrupted(wasBusy, statuses.value.keys)
        } catch (_: Exception) { }
    }

    fun incognitoSet(): Set<String> = prefs.incognitoIds.split(',').filter { it.isNotBlank() }.toSet()
    fun markIncognito(id: String) { prefs.incognitoIds = (incognitoSet() + id).joinToString(",") }
    fun isIncognito(id: String) = id in incognitoSet()

    /** How many chat screens show each session: a screen can be shown twice for a moment (a swipe back, a transition). */
    val viewers = HashMap<String, Int>()

    /**
     * The chat is on the screen now. Counted by its open screens, not by [viewing]: with two copies of a chat
     * composed at once (the back gesture shows the screen underneath) one leaving cleared [viewing] while you
     * still looked at it, and the reply then came with a banner and an unread dot.
     */
    fun onScreen(id: String) = foreground && ((viewers[id] ?: 0) > 0 || viewing == id)

    /** The last screen of an incognito chat closed: delete it, unless a screen shows it again by then. */
    fun leaveIncognito(id: String) {
        Graph.scope.launch {
            delay(1500)
            if ((viewers[id] ?: 0) == 0 && isIncognito(id)) dropIncognito(id)
        }
    }

    /** Deletes an incognito session and forgets it. */
    suspend fun dropIncognito(id: String) {
        val dir = session(id)?.directory
        runCatching { api.deleteSession(id, dir) }
        dropWorkspace(id, dir)
        prefs.incognitoIds = (incognitoSet() - id).joinToString(",")
        chats.remove(id)
        all.update { it - id }
        publish()
    }

    /** Something that can be taken back for a few seconds: the bar at the bottom shows [text] and "Undo". */
    class Undo(val text: String, val undo: () -> Unit, val id: Long = System.nanoTime())
    val undo = MutableStateFlow<Undo?>(null)
    private val leaving = java.util.Collections.synchronizedSet(HashSet<String>())

    /**
     * Deletes chats the way a phone app should: they disappear at once, and for four seconds "Undo" brings
     * them back. Only after that are they removed on the server, so nothing is lost by a slip of the finger.
     */
    fun deleteWithUndo(ids: List<String>) {
        if (ids.isEmpty()) return
        val dirs = ids.associateWith { session(it)?.directory }
        leaving += ids; publish()
        var undone = false
        val u = Undo(if (ids.size == 1) "Chat deleted" else "${ids.size} chats deleted", { undone = true; leaving -= ids.toSet(); publish() })
        undo.value = u
        Graph.scope.launch {
            delay(4200)
            if (undo.value === u) undo.value = null
            if (undone) return@launch
            ids.forEach { id -> runCatching { api.deleteSession(id, dirs[id]) }; dropWorkspace(id, dirs[id]); forget(id) }
            leaving -= ids.toSet()
            refreshSessions()
        }
    }

    private fun publish() {
        val hidden = incognitoSet() + leaving
        sessions.value = all.value.values
            .filter { it.parentID == null && it.time.archived == null && it.id !in hidden }
            .sortedByDescending { it.time.updated }
    }

    private fun upsert(s: Session) {
        all.update { it + (s.id to s) }
        chats[s.id]?.directory = s.directory
        publish()
    }

    private fun handle(e: EventHub.Event) {
        val p = e.props
        // the app's own sessions (a chess move, a level test) stay out of the chats and the notification
        if ((e.type == "session.created" || e.type == "session.updated") && HiddenSessions.claim(p.obj("info"), "/tmp")) return
        if (HiddenSessions.has(p.str("sessionID") ?: p.obj("info")?.str("sessionID") ?: p.obj("part")?.str("sessionID") ?: p.obj("info")?.str("id"))) return
        when (e.type) {
            "session.created", "session.updated" -> p.obj("info")?.let {
                runCatching { OcJson.decodeFromJsonElement(Session.serializer(), it) }.getOrNull()?.let(::upsert)
            }
            "session.deleted" -> p.obj("info")?.str("id")?.let { id -> all.update { it - id }; publish() }
            "session.status" -> {
                val id = p.str("sessionID") ?: return
                val t = p.obj("status")?.str("type") ?: return
                if (t != "idle" && stopping.containsKey(id)) return
                val was = statuses.value[id]
                statuses.update { if (t == "idle") it - id else it + (id to t) }
                saveBusy()
                if (t != "idle" && id in interrupted.value) dismissInterrupted(id)
                if (t == "idle" && was != null) finished(id)
                val st = p.obj("status")
                if (t == "retry" && st != null) {
                    val a = st.obj("action")
                    retries.update { it + (id to RetryInfo(st.str("message") ?: "Retrying…", a?.str("label"), a?.str("link"), a?.str("title"), st.str("next")?.toLongOrNull())) }
                    if (Limits.leave(st.str("message").orEmpty(), st.str("attempt")?.toIntOrNull() ?: 1)) {
                        if (!rotateAndRetry(id)) hop(id)
                    }
                    // a 429 from Copilot is retried by OpenCode rather than failed
                    if (st.str("message")?.contains(ToolCallFix.COPILOT_CAPPED) == true && prefs.providerId == FreeModels.COPILOT_ID)
                        fallToFree(id, FreeModels.COPILOT_ID, "Copilot") // i18n-ignore
                } else retries.update { it - id }
            }
            "session.idle" -> p.str("sessionID")?.let { id -> val was = statuses.value[id]; statuses.update { it - id }; saveBusy(); if (was != null) finished(id) }
            "permission.asked" -> {
                val r = parsePermission(p)
                // the mode already allows this: answer ourselves, don't bother the user (old sessions, agent rules)
                if (autoAllows(r.permission)) {
                    val dir = e.directory ?: session(r.sessionID)?.directory
                    Graph.scope.launch { runCatching { api.replyPermission(r.id, dir, "once") }.onFailure { permissions.update { l -> l.filterNot { it.id == r.id } + r } } }
                } else permissions.update { l -> l.filterNot { it.id == r.id } + r }
            }
            "permission.replied" -> p.str("requestID")?.let { rid -> permissions.update { l -> l.filterNot { it.id == rid } } }
            "question.asked" -> {
                val q = parseQuestion(p)
                questions.update { l -> l.filterNot { it.id == q.id } + q }
                autoAnswer(q, e.directory)
            }
            "question.replied", "question.rejected" -> p.str("requestID")?.let { rid -> questions.update { l -> l.filterNot { it.id == rid } } }
            "session.error" -> {
                if (p.obj("error")?.str("name") == "MessageAbortedError" || p.str("sessionID")?.let(::stoppedByHand) == true) return
                val msg = p.obj("error")?.obj("data")?.str("message") ?: p.obj("error")?.str("name")
                if (msg != null) p.str("sessionID")?.let { lastError[it] = msg }
                // the app itself cut the old turn to send a new message: the interruption is ours, not a failure
                // (if it took the new message with it, the "reply didn't start" card says so)
                if (p.str("sessionID")?.let { cutForSend[it]?.let { t -> System.currentTimeMillis() - t < 10_000 } } == true && msg?.let(::isInterrupt) != false) return
                val cut = p.str("sessionID")
                if (cut != null && msg != null && isCutOff(msg) && autoContinue(cut)) { toasts.tryEmit(I18n.t("The provider cut the reply off, continuing")); return }
                if (cut != null && cut in compacting) return
                if (cut != null && msg != null && all.value[cut]?.parentID.isNullOrBlank() && isTooBig(msg) && shrinkAndGoOn(cut)) { toasts.tryEmit(I18n.t("The request got too big. Shortening the chat and going on")); return }
                // Copilot's month is used up: carry on with the model that needs no account
                val sid = p.str("sessionID")
                // a free model's limit: with egress rotation on, the message goes again over a new exit IP
                val rotated = if (sid != null && msg != null && Limits.isLimit(p.obj("error")?.str("name"), msg)) rotateAndRetry(sid) else false
                if (msg != null && !rotated) toasts.tryEmit(readable(msg))
                if (!rotated && sid != null && msg?.contains(ToolCallFix.COPILOT_CAPPED) == true && prefs.providerId == FreeModels.COPILOT_ID)
                    fallToFree(sid, FreeModels.COPILOT_ID, "Copilot")
                if (foreground) {
                    // a double knock for a failed reply, unlike the single tick of a finished one
                    Haptics.error()
                }
                app.ocmobile.ui.components.MascotSignals.outcome = app.ocmobile.ui.components.Outcome(ok = false, sessionId = p.str("sessionID"))
            }
            else -> {
                val sid = p.str("sessionID") ?: p.obj("info")?.str("sessionID") ?: p.obj("part")?.str("sessionID")
                if (sid != null && !(e.type.startsWith("message.part") && stopping.containsKey(sid))) chats[sid]?.onEvent(e.type, p)
            }
        }
    }

    // ---------- sending ----------

    /** What the current mode allows without asking. */
    fun autoAllows(permission: String, mode: String = prefs.permissionMode) = when (mode) {
        "auto" -> true
        "edits" -> permission in setOf("edit", "write", "patch", "multiedit", "read", "list", "glob", "grep", "todowrite", "todoread") || permission in APP_TOOLS
        // the plan over the input changes nothing on the phone: never worth a question
        else -> permission == "todowrite" || permission == "todoread" || permission in APP_TOOLS
    }

    /** Permission rules for a session by the selected mode. "Auto" is an explicit "allow all": without it OpenCode asks about bash. */
    fun permissionRules(mode: String = prefs.permissionMode, sessionId: String? = null): JsonArray? {
        val base = when (mode) {
            "ask" -> listOf(rule("*", "ask"))
            "edits" -> listOf(rule("*", "allow"), rule("bash", "ask"), rule("webfetch", "ask"))
            else -> listOf(rule("*", "allow"))
        }
        // memory lives outside the project: the agent reaches it without asking (rules at the end win)
        // memory turned off for this chat: the agent can't open or change it here at all
        val access = if (prefs.memoryOn(sessionId)) "allow" else if (prefs.memoryEnabled) "deny" else null
        val mem = if (access != null) listOf("external_directory", "read", "edit").flatMap { perm ->
            listOf("$MEMORY_DIR/*", "$MEMORY_DIR/**").map { rule(perm, access, it) }
        } else emptyList()
        // a helper model is the user's call in every mode, except the ones they always allow
        val team = if (Team.on) listOf(rule("task", "ask")) + Team.always.mapNotNull { ref ->
            Team.helperFor(ref)?.let { rule("task", "allow", it) }
        } else emptyList()
        // the agent's plan (the Progress card) and its questions are never asked about, whatever the mode
        val plan = listOf(rule("todowrite", "allow"), rule("todoread", "allow"), rule("question", "allow")) +
            // the app's own settings: seen in the chat with their switch, and the ones that matter ask by themselves
            APP_TOOLS.map { rule(it, "allow") }
        val all = base + plan + mem + team
        return if (all.isEmpty()) null else buildJsonArray { all.forEach { add(it) } }
    }

    fun isChat(s: Session) = s.directory.trimEnd('/') == CHAT_DIR
    /** Regular chats go to the menu and "Recents"; project ones to the Code tab. A remote device has no such split. */
    fun chatsOnly(l: List<Session>) = if (Graph.devices.isRemote) l else l.filter { isChat(it) || isService(it) }
    /** "Report a bug" and "make your language" work in folders of their own, but to people they are ordinary chats. */
    private fun isService(s: Session) = s.directory.trimEnd('/').let { it == BugReport.CHAT_DIR || it == LangMaker.DIR }
    /**
     * Sessions for "Remote devices": on a computer, all of them; on this phone, projects and the chats
     * that are really about code (the same <> icon in the drawer, see ChatKind). Team helpers
     * and anonymous chats are left out.
     */
    fun codeOnly(l: List<Session>) = if (Graph.devices.isRemote) l
        else l.filter { s -> s.parentID.isNullOrBlank() && !isIncognito(s.id) && !isService(s) && (!isChat(s) || ChatKind.of(s) == ChatKind.Code) }

    private fun rule(permission: String, action: String, pattern: String = "*") = buildJsonObject {
        put("permission", permission); put("pattern", pattern); put("action", action)
    }

    /** Sessions whose rules are already set for the current mode (when the mode changes, we set them again). */
    private val ruled = HashMap<String, String>()

    /** Memory on or off for one chat; its rules are set again before the next message. */
    /** Session rules are sent again with the next message (after the team or its OKs changed). */
    fun forgetRules() = ruled.clear()

    fun setChatMemory(sessionId: String, on: Boolean) { prefs.setChatMemory(sessionId, on); ruled.remove(sessionId) }

    /** [internal]: a message the app sends itself during a Mega search (a hint from a card, "write the report"). */
    suspend fun send(ctx: Context, sessionId: String, text: String, atts: List<Attachment>, keepParts: List<JsonObject> = emptyList(), internal: Boolean = false) {
        // a new message makes an undo final (OpenCode drops the reverted messages then)
        Rewind.undone.remove(sessionId)
        if (!internal) { resent.remove(sessionId); ChatModels.sent(sessionId); continued.remove(sessionId); shrunk.remove(sessionId); resumed.remove(sessionId); hopped.remove(sessionId); rotateTried.remove(sessionId) }
        val typed = text
        stalled.update { it - sessionId }
        lastError.remove(sessionId)
        // a Mega search: the risk notice on the first one, its instructions and web rules on every message
        val mega = MegaSearch.prepare(sessionId, text, internal)
        // the bubble first, in the same frame the input empties: the rules below may wait on the network
        val localId = if (keepParts.isEmpty()) chat(sessionId).addLocalUser(mega?.text ?: text, atts) else null
        val dir = session(sessionId)?.directory
        // a limit or an overloaded provider keeps OpenCode retrying the old model for hours, and a new message
        // would wait behind it: stop the retries so the message goes out now, with the model picked for it
        if (statuses.value[sessionId] == "retry") {
            cutForSend[sessionId] = System.currentTimeMillis()
            runCatching { api.abort(sessionId, dir) }
            retries.update { it - sessionId }
            // the new message must not go in before the old turn is really gone, or the abort takes it too
            kotlinx.coroutines.withTimeoutOrNull(8000) { statuses.first { it[sessionId] == null } }
        }
        // stopped a moment ago: the old turn must be gone on the server first, or the stop takes this message too
        if (sessionId in stopping.keys) kotlinx.coroutines.withTimeoutOrNull(10_000) { while (sessionId in stopping.keys) delay(100) }
        stopping.remove(sessionId)
        if (chat(sessionId).messages.lastOrNull { !it.info.isUser }?.info?.let { it.isSummary && it.error != null } == true) dropFailedSummary(sessionId)
        val ruleKey = prefs.permissionMode + "/" + prefs.memoryOn(sessionId) + "/" + prefs.memoryEnabled + "/" + Team.mode + Team.always.sorted() + Team.pool + prefs.teamMembers.hashCode() +
            (if (mega != null) "/mega/" + MegaSearch.ruleKey(sessionId) else "")
        if (ruled[sessionId] != ruleKey) runCatching {
            val rules = (permissionRules(sessionId = sessionId) ?: JsonArray(emptyList())) + mega?.rules.orEmpty()
            api.setSessionPermission(sessionId, dir, JsonArray(rules))
            ruled[sessionId] = ruleKey
        }
        val text = expandSlash(mega?.text ?: text)
        // fresh memory goes into the instructions before the request (the agent may have changed it in the last reply)
        if (prefs.memoryEnabled && !Graph.devices.isRemote) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Memory.sync() }
        try {
            // a regular chat keeps its files in a folder of its own: what was sent in, what the agent made
            val space = workspace(sessionId)
            val attParts = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { atts.map { Attachments.toPart(ctx, it, space?.let { "$it/uploads" } ?: Attachments.UPLOADS) } }
            val parts = buildJsonArray {
                if (text.isNotBlank() || (keepParts.isEmpty() && attParts.isEmpty())) add(buildJsonObject { put("type", "text"); put("text", text) })
                keepParts.forEach { add(it) }
                // the date and time, as a hidden part of the message (in the system text it would break the prompt cache every minute)
                add(Attachments.synthetic(nowLine()))
                // several files: number them in the order the user arranged, so "photo 2" means the second one
                if (attParts.size > 1) {
                    add(Attachments.synthetic("The user attached ${atts.size} files, numbered in the order they put them: " + // i18n-ignore
                        atts.mapIndexed { i, a -> "${i + 1} = ${a.name}" }.joinToString(", ") + ". When they say \"the first photo\", \"image 2\" and so on, they mean this numbering."))
                    attParts.forEachIndexed { i, p -> add(Attachments.synthetic("Attachment ${i + 1}: ${atts[i].name}")); add(p) } // i18n-ignore
                } else attParts.forEach { add(it) }
            }
            // agent team: helpers in the config and a note to the main agent on how to use them
            val team = run { Team.sync(); Team.instruction() }
            // in the cl0udly look the agent is the cl0udly cloud (Persona), unless turned off
            // anonymous chat: tell the agent not to remember anything from it
            val anon = if (isIncognito(sessionId)) "This is an anonymous chat. Do not save anything from it to memory, notes or files outside the task." else null // i18n-ignore
            val memory = if (prefs.memoryOn(sessionId) && !Graph.devices.isRemote) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Memory.systemBlock() } else null
            api.promptAsync(
                sessionId, dir, parts, mega?.provider ?: prefs.providerId, mega?.model ?: prefs.modelId, prefs.agent, if (mega?.model != null) "" else prefs.variant,
                listOfNotNull(Persona.instruction().takeUnless { Instructions.replacesPersona() }, Instructions.block(), app.ocmobile.runtime.Toolbox.instruction(), AppControl.INSTRUCTION.takeIf { PhoneBridge.appTools() }, team, anon, memory, mega?.system, space?.let(::workspaceInstruction), PLAN_INSTRUCTION, NARRATE_INSTRUCTION, SECTIONS_INSTRUCTION.takeIf { prefs.replyCards }, app.ocmobile.ui.components.NextSteps.INSTRUCTION.takeIf { prefs.nextSteps && !internal }, ASK_INSTRUCTION, Plot.INSTRUCTION, app.ocmobile.ui.components.Charts.INSTRUCTION).joinToString("\n\n").ifBlank { null },
            )
            if (!internal || sessionId in resent || hopped.containsKey(sessionId)) {
                val replies = chat(sessionId).messages.count { !it.info.isUser }
                Graph.scope.launch { watchStart(sessionId, dir, replies, typed, atts) }
                Graph.scope.launch { watchSilence(sessionId, replies) }
            }
        } catch (e: Exception) {
            localId?.let { chat(sessionId).dropLocal(it) }
            throw e
        }
    }

    /**
     * The server takes the message at once and works on it after, so a reply that never starts (a lost event,
     * a model that fails before it answers) used to leave an empty black chat. Twice it asks the server itself,
     * and if there is still nothing, the chat says so and offers to send the message again.
     */
    private suspend fun watchStart(id: String, dir: String?, repliesBefore: Int, typed: String, atts: List<Attachment>) {
        fun started() = statuses.value.containsKey(id) || chat(id).messages.count { !it.info.isUser } > repliesBefore
        for (wait in listOf(8_000L, 17_000L)) {
            // an error before any reply ends the wait at once: the card instead of a blank chat and a toast
            kotlinx.coroutines.withTimeoutOrNull(wait) { while (!(lastError.containsKey(id) && !statuses.value.containsKey(id))) kotlinx.coroutines.delay(500) }
            if (stoppedByHand(id)) return
            if (lastError.containsKey(id) && chat(id).messages.count { !it.info.isUser } <= repliesBefore) break
            if (started()) return
            runCatching { api.statuses(dir)[id]?.str("type")?.takeIf { it != "idle" }?.let { t -> statuses.update { it + (id to t) } } }
            runCatching { chat(id).load() }
            if (started()) return
        }
        if (resend(id, dir, typed, atts)) return
        stalled.update { it + (id to Stall(typed, atts, lastError[id])) }
    }

    /** Chats whose last message was already sent a second time by the app. */
    private val resent = java.util.Collections.synchronizedSet(HashSet<String>())

    /**
     * The server was reloading or its first load was cut off, and the message died in it: that is nobody's fault but
     * ours, so it is loaded again and the message goes out once more by itself. Only a second failure is shown.
     */
    private suspend fun resend(id: String, dir: String?, typed: String, atts: List<Attachment>): Boolean {
        if (lastError[id]?.contains("fibers interrupted", ignoreCase = true) != true || Graph.devices.isRemote || !resent.add(id)) return false // i18n-ignore
        return runCatching {
            // a reload ends the replies of the other chats in this folder: with one running, only ask again
            if (statuses.value.keys.none { it != id && session(it)?.directory == dir }) api.disposeInstance(dir)
            api.messages(id, dir, 2).lastOrNull()?.takeIf { it.info.isUser }?.let { api.deleteMessage(id, dir, it.info.id) }
            chat(id).load()
            send(Graph.app, id, typed, atts, internal = true)
        }.isSuccess
    }

    /**
     * "/name args": for a skill, ask the agent to load it (the skill tool); for a command, use its template.
     * An unknown "/…" is sent as is.
     */
    fun expandSlash(text: String): String {
        // skills in the middle of the text: ask the agent to load each one, the text stays as is
        if (!text.startsWith("/")) {
            val cmds = Graph.catalog.commands.value
            val skills = app.ocmobile.ui.components.SLASH_TOKEN.findAll(text).map { it.groupValues[2] }
                .filter { n -> cmds.any { it.name == n && it.source == "skill" } }.distinct().toList()
            return if (skills.isEmpty()) text else skills.joinToString("\n") { "Use the \"$it\" skill." } + "\n\n" + text // i18n-ignore
        }
        val name = text.drop(1).substringBefore(' ').substringBefore('\n')
        val args = text.drop(1 + name.length).trim()
        val c = Graph.catalog.commands.value.firstOrNull { it.name == name } ?: return text
        return if (c.source == "skill") "Use the \"$name\" skill." + (if (args.isNotBlank()) "\n\n$args" else "") // i18n-ignore
        else c.template?.replace("\$ARGUMENTS", args)?.takeIf { it.isNotBlank() } ?: text
    }

    /**
     * Editing a message (and "retry"): revert the session to that message, together with the agent's
     * file changes, and send the new text; the original's attachments are kept.
     */
    /** Undoes the agent's work from [m] on: those messages go and the files it changed come back as they were. */
    suspend fun undoFrom(sessionId: String, m: ChatMessage) {
        val dir = session(sessionId)?.directory
        abortAndWait(sessionId, dir)
        api.revert(sessionId, dir, m.id)
        chats[sessionId]?.truncateFrom(m.id)
        Rewind.undone[sessionId] = true
    }

    /** The server refuses to go back while the turn still runs, and it ends a moment after the stop. */
    private suspend fun abortAndWait(id: String, dir: String?) {
        // our own stop: neither a failure nor a finished task
        val now = System.currentTimeMillis()
        cutForSend[id] = now; stoppedAt[id] = now
        // the server is asked, not the app's own list: that one may have missed the start of the turn, and going back
        // while the turn runs deletes the message it is writing to; it then dies on a database error (#48)
        val quiet = try { stopTurn({ api.abort(id, dir) }, { api.statuses(dir)[id]?.str("type")?.let { it != "idle" } == true }) } finally { stoppedAt.remove(id, now) }
        if (!quiet) error(I18n.t("The last reply is still stopping. Try again in a moment."))
        kotlinx.coroutines.withTimeoutOrNull(3_000) { statuses.first { it[id] == null } }
    }

    /** Brings back what undoFrom took away; possible until the next message is sent. */
    suspend fun restoreUndone(sessionId: String) {
        api.unrevert(sessionId, session(sessionId)?.directory)
        Rewind.undone.remove(sessionId)
        chats[sessionId]?.load()
    }

    /** [drop]: ids of the message's files the user took off while editing; the rest go with the new text. */
    suspend fun edit(ctx: Context, sessionId: String, m: ChatMessage, text: String, atts: List<Attachment>, drop: Set<String> = emptySet(), internal: Boolean = false) {
        val dir = session(sessionId)?.directory
        abortAndWait(sessionId, dir)
        api.revert(sessionId, dir, m.id)
        chats[sessionId]?.truncateFrom(m.id)
        // only files the server has: a draft's stand-in points at content:// on the phone, which the server refuses
        val keep = m.parts.filter { it.type == "file" && it.id !in drop && it.raw.str("url")?.let { u -> u.startsWith("data:") || u.startsWith("http") } == true }.map { p ->
            buildJsonObject {
                put("type", "file")
                p.raw.str("mime")?.let { put("mime", it) }
                p.raw.str("filename")?.let { put("filename", it) }
                p.raw.str("url")?.let { put("url", it) }
            }
        } + m.parts.filter { it.type == "text" && it.id !in drop && Attachments.parseAttached(it.text) != null }.map { p ->
            buildJsonObject { put("type", "text"); put("text", p.text); put("synthetic", true) }
        }
        send(ctx, sessionId, text, atts, keep, internal)
    }

    /**
     * A question left unanswered for [QUESTION_WAIT] (you walked away): the agent is told to pick what it thinks
     * best and go on, so a long task doesn't stand still all night. Off in Settings → Permissions.
     */
    private fun autoAnswer(q: app.ocmobile.api.QuestionReq, dir: String?) {
        if (!Graph.prefs.questionAuto) return
        Graph.scope.launch {
            kotlinx.coroutines.delay(QUESTION_WAIT)
            if (questions.value.none { it.id == q.id } || !Graph.prefs.questionAuto) return@launch
            val answers = q.questions.map { item ->
                if (item.custom) listOf("No answer from me for 10 minutes. Pick the option you think is best and carry on.") // i18n-ignore
                else listOfNotNull(item.options.firstOrNull()?.label)
            }
            runCatching { api.replyQuestion(q.id, dir ?: session(q.sessionID)?.directory, answers) }
                .onSuccess { questions.update { l -> l.filterNot { it.id == q.id } } }
        }
    }

    /** A chat finished while the app was open on another screen: Root shows a banner for it. */
    val replied = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** The app is on screen: set by MainActivity. */
    @Volatile var foreground = false
    /** The chat open on the screen right now, if any. */
    @Volatile var viewing: String? = null
    /** Chats whose task finished while you weren't looking at them: a bright dot until you open them. */
    val doneUnseen = MutableStateFlow<Set<String>>(emptySet())
    fun seen(id: String) { if (id in doneUnseen.value) doneUnseen.update { it - id } }
    /** Open a chat from a notification tap. */
    val openRequest = MutableStateFlow<String?>(null)

    /** The agent finished: a light vibration in the app, a notification with the start of the reply in the background. */
    /** Chats the user stopped by hand, and when: the stop is neither a failure nor a finished task. */
    private val stoppedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun stoppedByHand(id: String) = stoppedAt[id]?.let { System.currentTimeMillis() - it < 8000 } == true

    /** The stop button: quietly, with no error sound, no double knock, no sad or happy cloud. */
    suspend fun stop(id: String) {
        val now = System.currentTimeMillis()
        stoppedAt[id] = now
        stopping[id] = now
        try { stopOnServer(id, now) } finally { stopping.remove(id, now) }
    }

    private suspend fun stopOnServer(id: String, now: Long) {
        // the chat stops on the screen at once; a busy server on a slow phone can take seconds to get to it
        statuses.update { it - id }
        retries.update { it - id }
        saveBusy()
        val dir = session(id)?.directory
        var ok = false
        for (attempt in 1..3) { if (runCatching { api.abort(id, dir) }.isSuccess) { ok = true; break }; delay(700) }
        if (stopping[id] != now) return // a new message is on its way
        stopping.remove(id)
        if (!ok) toasts.tryEmit("The server didn't answer, the reply may still be running")
        // what was held back meanwhile, as the server has it
        runCatching { api.statuses(dir)[id]?.str("type")?.takeIf { it != "idle" }?.let { t -> statuses.update { it + (id to t) } } }
        runCatching { chats[id]?.load() }
    }

    /** Chats whose stop is on its way to the server: what still arrives for them is not shown. */
    private val stopping = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun finished(id: String) {
        if (!Graph.devices.isRemote) Graph.scope.launch { Widgets.catchUp() }
        if (stoppedByHand(id)) { stoppedAt.remove(id); return }
        // a failed reply also ends with "idle": don't let it turn the sad reaction into a happy one
        val was = app.ocmobile.ui.components.MascotSignals.outcome
        if (!(was != null && !was.ok && was.sessionId == id && System.currentTimeMillis() - was.at < 3000))
            app.ocmobile.ui.components.MascotSignals.outcome = app.ocmobile.ui.components.Outcome(ok = true, sessionId = id)
        if (isIncognito(id)) return
        // a helper of the open chat counts as the open chat; its own end is never worth a dot or a banner
        if (all.value[id]?.parentID?.isNotBlank() == true) return
        val looking = onScreen(id)
        if (!looking) doneUnseen.update { it + id }
        // a Mega search pauses between steps (a hint, the report): only its end is worth a notification
        if (MegaSearch.isMega(id) && (MegaSearch.quiet(id) || !prefs.megaNotify)) return
        Limits.checkSpending()
        val ctx = Graph.app
        if (foreground) {
            // on another screen of the app: a banner from the top, a tap opens the chat
            if (!looking) replied.tryEmit(id)
            Haptics.done()
            return
        }
        Graph.scope.launch {
            delay(400)
            val msg = chats[id]?.messages?.lastOrNull { !it.info.isUser }
            val text = msg?.parts?.filter { it.type == "text" }?.joinToString(" ") { it.text }?.replace(Regex("[`*#>_]"), "")?.trim()
                ?.takeIf { it.isNotBlank() } ?: msg?.info?.errorMessage ?: I18n.t("The task is done")
            val title = session(id)?.displayTitle?.ifBlank { null } ?: "OpenCode"
            runCatching {
                val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
                // high importance: the reply drops down from the top of the screen, not only into the shade
                if (nm.getNotificationChannel("replies-top") == null) nm.createNotificationChannel(android.app.NotificationChannel("replies-top", I18n.t("Replies"), android.app.NotificationManager.IMPORTANCE_HIGH))
                runCatching { nm.deleteNotificationChannel("replies") }
                val open = android.app.PendingIntent.getActivity(
                    ctx, id.hashCode(), android.content.Intent(ctx, app.ocmobile.MainActivity::class.java).putExtra("session", id).addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
                )
                nm.notify(id.hashCode(), android.app.Notification.Builder(ctx, "replies-top")
                    .setSmallIcon(app.ocmobile.R.drawable.ic_stat).setContentTitle(title).setContentText(text.take(160))
                    .setStyle(android.app.Notification.BigTextStyle().bigText(text.take(600)))
                    .setContentIntent(open).setAutoCancel(true).build())
            }
        }
    }

    private var switching = false
    /** Free models already tried for the last message of a chat ("provider/model"). */
    private val hopped = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()

    /**
     * The model took the message and says nothing at all: no error, no retry, only the dots. A minute and a half
     * without a single word, thought or step from a free one, and the next gets its turn.
     */
    private suspend fun watchSilence(id: String, repliesBefore: Int) {
        val sent = chat(id).messages.lastOrNull { it.info.isUser }?.info?.time?.created
        delay(SILENCE)
        val c = chats[id] ?: return
        if (statuses.value[id] != "busy" || stoppedByHand(id) || permissions.value.any { it.sessionID == id } || questions.value.any { it.sessionID == id }) return
        // another message went out since: that one has a watch of its own
        if (sent != null && (c.messages.lastOrNull { it.info.isUser }?.info?.time?.created ?: 0) > sent + 5_000) return
        val said = c.messages.filter { !it.info.isUser }.drop(repliesBefore).any { m -> m.parts.any { it.type == "tool" || it.text.isNotBlank() } }
        if (!said) hop(id)
    }

    /** Exit-IP rotation from opencode-infinite: one rotation at a time, three per chat message, a burst cap. */
    private val rotating = java.util.concurrent.atomic.AtomicBoolean(false)
    private val rotateTried = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val rotateTimes = java.util.concurrent.ConcurrentLinkedDeque<Long>()

    /**
     * A free model hit its limit: when the exit route is on (Settings → New IP) the route is swapped for a fresh
     * exit IP and the message is sent again on the same model, so a used-up daily allowance does not end the work.
     * False when rotation is off, spent for this message, or the model choice is not a free OpenCode one: the
     * caller then hops to another free model as before.
     */
    private fun rotateAndRetry(id: String): Boolean {
        if (prefs.egressPreset == "off" || !prefs.egressAuto) return false
        val cur = prefs.providerId + "/" + prefs.modelId
        if (prefs.providerId != "opencode" || Team.cost(cur) != "free") return false
        if (all.value[id]?.parentID?.isNotBlank() == true || MegaSearch.isMega(id)) return false
        if (!rotating.compareAndSet(false, true)) return true
        val n = rotateTried[id] ?: 0
        if (n >= 3) { rotating.set(false); return false }
        val now = System.currentTimeMillis()
        while (true) {
            val t = rotateTimes.peekFirst() ?: break
            if (now - t > 10 * 60_000L) rotateTimes.pollFirst() else break
        }
        if (rotateTimes.size >= 12) { rotating.set(false); return false }
        rotateTried[id] = n + 1
        switching = true
        Graph.scope.launch {
            var fellBack = false
            try {
                val ok = Egress.rotate()
                if (!ok) {
                    toasts.tryEmit("Could not get a new IP, trying another model")
                    fellBack = true
                    return@launch
                }
                rotateTimes.addLast(System.currentTimeMillis())
                val ip = Egress.state.value.ip
                toasts.tryEmit(if (ip.isNotBlank()) "New IP $ip — trying again" else "New IP — trying again")
                val list = chats[id]?.messages ?: return@launch
                val at = list.indexOfLast { it.info.isUser }
                val last = list.getOrNull(at) ?: return@launch
                // the chat still runs on a model you have already switched away from: your choice wins
                last.info.modelName?.let { if (it != prefs.modelId) return@launch }
                val text = last.parts.filter { it.type == "text" && it.raw.str("synthetic") != "true" }.joinToString("\n") { it.text }
                val worked = list.drop(at + 1).any { m -> m.parts.any { it.type == "tool" || it.type == "text" && it.text.isNotBlank() } }
                if (worked || text.isBlank()) {
                    abortAndWait(id, session(id)?.directory)
                    send(Graph.app, id, I18n.t("Continue from where you stopped."), emptyList(), internal = true)
                } else edit(Graph.app, id, last, text, emptyList(), internal = true)
            } catch (e: Exception) {
                toasts.tryEmit(e.message ?: "Could not rotate the IP")
            } finally {
                switching = false
                rotating.set(false)
                if (fellBack) hop(id)
            }
        }
        return true
    }

    /**
     * A free OpenCode model hit its limit or doesn't answer: the task goes on with another free one, four at most
     * per message of yours. What the agent has already done stays: then it is told to continue, and only a message
     * nothing was done for is sent again. A model you pay for is never swapped, that is your choice to make.
     */
    private fun hop(id: String) {
        val cur = prefs.providerId + "/" + prefs.modelId
        if (switching || prefs.providerId != "opencode" || Team.cost(cur) != "free") return
        if (all.value[id]?.parentID?.isNotBlank() == true || MegaSearch.isMega(id)) return
        val tried = hopped[id].orEmpty() + cur
        if (tried.size > 4) return
        switching = true
        Graph.scope.launch {
            try {
                val list = chats[id]?.messages ?: return@launch
                val at = list.indexOfLast { it.info.isUser }
                val last = list.getOrNull(at) ?: return@launch
                // the chat still runs on a model you have already switched away from: your choice wins
                last.info.modelName?.let { if (it != prefs.modelId) return@launch }
                val text = last.parts.filter { it.type == "text" && it.raw.str("synthetic") != "true" }.joinToString("\n") { it.text }
                val worked = list.drop(at + 1).any { m -> m.parts.any { it.type == "tool" || it.type == "text" && it.text.isNotBlank() } }
                val next = Limits.nextFree(tried = tried)
                if (next == null) {
                    if (!(FreeModels.copilotAvailable() && FreeModels.enableCopilot())) return@launch
                    toasts.tryEmit("The model isn't answering, switched to GitHub Copilot")
                } else {
                    prefs.providerId = next.first; prefs.modelId = next.second; prefs.variant = ""
                    toasts.tryEmit("The model isn't answering, switched to ${next.third}")
                }
                hopped[id] = tried
                if (worked || text.isBlank()) {
                    abortAndWait(id, session(id)?.directory)
                    send(Graph.app, id, I18n.t("Continue from where you stopped."), emptyList(), internal = true)
                } else edit(Graph.app, id, last, text, emptyList(), internal = true)
            } catch (e: Exception) {
                toasts.tryEmit(e.message ?: "Could not switch the model")
            } finally { switching = false }
        }
    }

    /**
     * Copilot answered with a limit: go on with a free model of another provider (Copilot when signed in)
     * and resend the last message. With none, the retry card stays and offers the free options.
     */
    private fun fallToFree(id: String, capped: String, name: String) {
        if (switching) return
        switching = true
        Graph.scope.launch {
            try {
                val last = chats[id]?.messages?.lastOrNull { it.info.isUser } ?: return@launch
                val text = last.parts.filter { it.type == "text" && it.raw.str("synthetic") != "true" }.joinToString("\n") { it.text }
                if (text.isBlank()) return@launch
                val next = app.ocmobile.data.Limits.nextFree(avoid = capped)
                when {
                    next != null -> { prefs.providerId = next.first; prefs.modelId = next.second; prefs.variant = ""; toasts.tryEmit("$name's free limit is used up, switched to ${next.third}") }
                    capped != FreeModels.COPILOT_ID && FreeModels.copilotAvailable() && FreeModels.enableCopilot() -> toasts.tryEmit("$name's free limit is used up, switched to GitHub Copilot")
                    else -> return@launch
                }
                edit(Graph.app, id, last, text, emptyList())
            } catch (e: Exception) {
                toasts.tryEmit(e.message ?: "Could not switch the model")
            } finally { switching = false }
        }
    }

    suspend fun createSession(directory: String): Session {
        val s = api.createSession(directory, permission = permissionRules())
        upsert(s)
        return s
    }
}

data class RetryInfo(val message: String, val label: String?, val link: String?, val title: String?, val nextAt: Long? = null)

data class Attachment(val uri: Uri, val mime: String, val name: String) {
    val isImage get() = mime.startsWith("image/")
}

/** Choices the agent would otherwise make quietly come to the user as a question card: up to three options or their own answer. */
internal const val ASK_INSTRUCTION = "When the request leaves a real choice open (which approach, what it should look like, how much to do) " + // i18n-ignore
    "or something is unclear, don't pick silently: ask with the question tool before doing that part. Give two or three short " + // i18n-ignore
    "options in the user's language, the one you'd pick first with \"(Recommended)\" after its label; the user can also type " + // i18n-ignore
    "their own answer. Ask everything you need in one go, then carry on. Don't ask about what you can find out yourself, " + // i18n-ignore
    "about small details, or for permission to continue." // i18n-ignore

/**
 * Stops a turn and waits until the server itself says it is over; false when it still runs after [limit] ms.
 * Asked for once more midway: a stop that comes before the turn got going can pass it by.
 */
internal suspend fun stopTurn(abort: suspend () -> Unit, running: suspend () -> Boolean, limit: Long = 20_000, step: Long = 300): Boolean {
    runCatching { abort() }
    var waited = 0L
    while (true) {
        // no answer is not "over"
        if (runCatching { running() }.getOrDefault(true).not()) return true
        if (waited >= limit) return false
        delay(step); waited += step
        if (waited % (step * 10) == 0L) runCatching { abort() }
    }
}

/** Chats kept ready besides the ones in use. */
private const val KEEP_CHATS = 4

/** How long a free model may stay silent before the next one is asked. */
private const val SILENCE = 90_000L

private val APP_TOOLS = AppControl.TOOLS.map { "${PhoneBridge.NAME}_$it" }

private fun workspaceInstruction(dir: String) = "This chat has its own folder, $dir: files the user sent are in $dir/uploads. " + // i18n-ignore
    "Work there (cd $dir first) and save files you make for the user in $dir/outbox, then put their absolute paths in your reply. " + // i18n-ignore
    "Don't use the shared /root/outbox for this chat." // i18n-ignore

// the tool steps stay folded until the user opens them, so the agent says in a line what it is about to do,
// the way Claude Code and Codex narrate their work, and the chat reads as a story instead of a closed box
private const val NARRATE_INSTRUCTION = "Before each group of tool calls, write one short sentence in the user's language saying what you are about to do and why, for example \"Let me check how the tests run.\" or \"The error comes from the parser, fixing it now.\" Keep it to one line and don't repeat it after the tools." // i18n-ignore

// "Replies with sections" on: the app frames each part that starts with a heading as a card of its own, so
// the agent has to write those headings; without them the reply stayed one plain block (reported in the chat)
private const val SECTIONS_INSTRUCTION = "Replies are shown with sections: every part that starts with a Markdown heading (## Heading) becomes its own card. When a reply has more than one part (steps, options, a summary and details), start each part with a short ## heading in the user's language. A short answer of a few sentences needs no heading." // i18n-ignore
/** The user sees the todo list as a "Progress" card over their input, so the agent keeps one for real work. */
internal const val PLAN_INSTRUCTION = "For a task with three or more steps, keep a plan with the todowrite tool: write the steps " + // i18n-ignore
    "(short, in the user's language), then start on the first one right away in the same reply and work through all of them " + // i18n-ignore
    "without stopping to ask for permission, unless you truly need something from the user. Keep exactly one step in_progress " + // i18n-ignore
    "and mark each completed with todowrite as soon as it is done, before moving to the next. Don't talk about the list or " + // i18n-ignore
    "where it is shown. Skip the plan for questions, chat and one-step work." // i18n-ignore

/** "Now: Sunday, 15 November 2026, 15:42 (Europe/Warsaw)", for the agent. */
internal fun nowLine(): String {
    val z = java.time.ZonedDateTime.now()
    return "Now: " + z.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy, HH:mm", java.util.Locale.ENGLISH)) + " (" + z.zone.id + ")" // i18n-ignore
}

/**
 * The server's list, asked for a while ago, together with what the events changed since: what came or went after
 * [before] was taken wins over [server], which may not know of it yet.
 */
internal fun <V> settled(before: Map<String, V>, now: Map<String, V>, server: Map<String, V>): Map<String, V> =
    server.filterKeys { it in now || it !in before } + now.filter { (k, v) -> before[k] != v }
