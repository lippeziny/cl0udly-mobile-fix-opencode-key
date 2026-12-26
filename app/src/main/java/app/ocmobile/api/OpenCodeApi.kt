package app.ocmobile.api

import app.ocmobile.Graph
import app.ocmobile.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** [broken]: the whole answer, when OpenCode says its settings are wrong. */
class ApiException(val code: Int, message: String, val broken: String? = null) : IOException(message)

/** [have] already says everything [want] does. */
internal fun covers(have: JsonObject, want: JsonObject): Boolean = want.all { (k, v) ->
    val h = have[k]
    if (v is JsonObject && h is JsonObject) covers(h, v) else h == v
}

/** [patch] laid over [base], objects merged key by key, the way OpenCode merges its config. */
internal fun merge(base: JsonObject, patch: JsonObject): JsonObject = JsonObject(base + patch.mapValues { (k, v) ->
    val b = base[k]
    if (v is JsonObject && b is JsonObject) merge(b, v) else v
})

/** REST API client for the local `opencode serve` (OpenCode 1.x). */
class OpenCodeApi(private val prefs: Prefs) {
    val baseUrl get() = Graph.devices.active()?.url ?: "http://127.0.0.1:${prefs.serverPort}"
    private val password get() = Graph.devices.active()?.password ?: prefs.serverPassword
    private val jsonType = "application/json".toMediaType()

    val http: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 64; maxRequestsPerHost = 32 })
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * For everything asked of the server itself. A slow phone may load its providers and plugins for minutes, and
     * a connection closed meanwhile is worse than a wait: see [await]. Compacting takes minutes on any phone.
     */
    private val patientHttp by lazy { http.newBuilder().readTimeout(15, TimeUnit.MINUTES).build() }

    /** SSE client: the server sends a heartbeat every 10 s, so 30 s of silence means a dropped connection and we reconnect. */
    val streamHttp: OkHttpClient = http.newBuilder().readTimeout(30, TimeUnit.SECONDS).pingInterval(20, TimeUnit.SECONDS).build()

    fun request(path: String, query: Map<String, String?> = emptyMap()): Request.Builder {
        val url = (baseUrl + path).toHttpUrl().newBuilder().apply {
            query.forEach { (k, v) -> if (v != null) addQueryParameter(k, v) }
        }.build()
        return Request.Builder().url(url).header("Authorization", Credentials.basic("opencode", password))
    }

    /**
     * Waits for the answer, [limit] ms at most. Giving up (a closed screen, the limit) does not hang up on the
     * server: OpenCode 1.x loads providers, config and plugins inside the first request that needs them, and when
     * that request is dropped it remembers "interrupted" as the result. Every model then failed with "All fibers
     * interrupted without error" until a restart, which slow phones hit on their first start. So the server
     * finishes, and the late answer is closed unread. [hangUp]: only for a sign-in you gave up on, nothing loads there.
     */
    private suspend fun Call.await(limit: Long = 90_000, hangUp: Boolean = false): Response =
        kotlinx.coroutines.withTimeoutOrNull(limit) { answer(hangUp) } ?: throw IOException("The server is taking too long to answer")

    /** Waits for the answer and hands it to [block], both off the main thread, then closes it there too. */
    private suspend fun <T> Call.read(limit: Long = 90_000, hangUp: Boolean = false, block: suspend (Response) -> T): T =
        withContext(Dispatchers.IO) { await(limit, hangUp).use { block(it) } }

    private suspend fun Call.answer(hangUp: Boolean): Response = suspendCancellableCoroutine { c ->
        if (hangUp) c.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (c.isActive) c.resumeWithException(e) }
            // closing may read what is left from the network, and whoever gave up is often the main thread: Android
            // closes the app for that (#46)
            override fun onResponse(call: Call, response: Response) { c.resume(response) { _, r, _ -> http.dispatcher.executorService.execute { runCatching { r.close() } } } }
        })
    }

    private suspend fun call(
        method: String,
        path: String,
        query: Map<String, String?> = emptyMap(),
        body: JsonElement? = null,
        limit: Long = 90_000,
    ): JsonElement? {
        val asked = System.currentTimeMillis()
        return try { once(method, path, query, body, limit) } catch (e: ApiException) {
            when {
                // a mistake in OpenCode's settings, and it answers nothing else: repaired, restarted and asked again
                e.broken != null -> if (Graph.devices.isRemote || !Graph.runtime.heal(e.broken, asked)) throw e
                // 499: loading this folder was cut off earlier (another program hung up, a reload) and the failure stuck
                // to it. Only a reload of that folder clears it, so do that and ask again.
                e.code == 499 && method == "GET" -> runCatching { once("POST", "/instance/dispose", query.filterKeys { it == "directory" }, null, 60_000) }
                else -> throw e
            }
            once(method, path, query, body, limit)
        }
    }

    private suspend fun once(method: String, path: String, query: Map<String, String?>, body: JsonElement?, limit: Long): JsonElement? {
        val rb = body?.let { OcJson.encodeToString(JsonElement.serializer(), it).toRequestBody(jsonType) }
            ?: if (method == "GET" || method == "DELETE" && body == null) null else "{}".toRequestBody(jsonType)
        if (!Graph.devices.isRemote) Graph.runtime.whenUp()
        val req = request(path, query).method(method, rb).build()
        return patientHttp.newCall(req).read(limit) { r ->
            if (!r.isSuccessful) {
                val text = r.body.string()
                throw ApiException(r.code, errorText(text, r.code), text.takeIf { "ConfigInvalidError" in it || "ConfigJsonError" in it })
            }
            // straight from the stream, huge strings cut: an old chat with photos was 200 MB and crashed the app
            withContext(Dispatchers.IO) { runCatching { r.body.charStream().use { SlimJson(it).parse() } }.getOrNull() }
        }
    }

    private fun errorText(body: String, code: Int): String {
        val o = runCatching { OcJson.parseToJsonElement(body) as? JsonObject }.getOrNull()
        val msg = o?.str("message") ?: (o?.obj("data"))?.str("message") ?: (o?.arr("error")?.firstOrNull() as? JsonObject)?.str("message")
        return msg ?: "HTTP $code" + body.take(200).let { if (it.isBlank()) "" else ": $it" }
    }

    private fun dir(d: String?) = mapOf("directory" to d)

    // ---------- server ----------

    /** For readiness polling: a short timeout so a stuck request doesn't delay the next try. */
    private val healthHttp by lazy { http.newBuilder().callTimeout(2, TimeUnit.SECONDS).build() }

    /** A server that is busy (or a slow phone) answers in seconds, not in two: the watchdogs wait that long before calling it hung. */
    private val patientHealthHttp by lazy { http.newBuilder().callTimeout(10, TimeUnit.SECONDS).build() }

    suspend fun healthVersionOrThrow(patient: Boolean = false): String? = (if (patient) patientHealthHttp else healthHttp).newCall(request("/global/health").build()).read { r ->
        val text = withContext(Dispatchers.IO) { r.body.string() }
        if (!r.isSuccessful) throw ApiException(r.code, "health ${r.code}")
        (runCatching { OcJson.parseToJsonElement(text) as? JsonObject }.getOrNull())?.takeIf { it.bool("healthy") == true }?.str("version")
    }

    /** Checks another server before switching to it: does it answer and does the password fit. null means fine, otherwise the reason. */
    suspend fun reachable(url: String, password: String): String? = try {
        val req = Request.Builder().url("$url/global/health").header("Authorization", Credentials.basic("opencode", password)).build()
        healthHttp.newBuilder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).build().newCall(req).read { r ->
            when {
                r.code == 401 -> "Wrong password"
                !r.isSuccessful -> "Server answered ${r.code}"
                else -> null
            }
        }
    } catch (e: Exception) { "Not reachable. Is it on, on the same network, and is `opencode serve` running?" }

    suspend fun healthVersion(): String? = try {
        (call("GET", "/global/health") as? JsonObject)?.takeIf { it.bool("healthy") == true }?.str("version")
    } catch (_: Exception) { null }

    /** Checks a remote server's address and password before saving; returns the OpenCode version or throws with the reason. */
    suspend fun probe(url: String, password: String): String {
        val req = Request.Builder().url(url.trimEnd('/') + "/global/health").header("Authorization", Credentials.basic("opencode", password)).build()
        return http.newCall(req).read { r ->
            val text = withContext(Dispatchers.IO) { r.body.string() }
            when {
                r.code == 401 -> throw ApiException(401, "Wrong password")
                !r.isSuccessful -> throw ApiException(r.code, "Server answered ${r.code}")
                else -> (runCatching { OcJson.parseToJsonElement(text) as? JsonObject }.getOrNull())?.str("version") ?: "unknown"
            }
        }
    }

    // ---------- sessions ----------

    /** [roots]: chats only, without the helper sessions their agents started (those count toward [limit] otherwise). */
    suspend fun listSessions(directory: String? = null, limit: Int = 300, search: String? = null, roots: Boolean = false): List<Session> =
        OcJson.decodeFromJsonElement(
            ListSerializer(Session.serializer()),
            call("GET", "/session", dir(directory) + mapOf("limit" to limit.toString(), "search" to search, "roots" to if (roots) "true" else null)) ?: JsonArray(emptyList()),
        )

    suspend fun createSession(directory: String, title: String? = null, permission: JsonArray? = null): Session {
        val body = buildJsonObject {
            title?.let { put("title", it) }
            permission?.let { put("permission", it) }
        }
        return OcJson.decodeFromJsonElement(Session.serializer(), call("POST", "/session", dir(directory), body)!!)
    }

    suspend fun getSession(id: String, directory: String?): Session =
        OcJson.decodeFromJsonElement(Session.serializer(), call("GET", "/session/$id", dir(directory))!!)

    suspend fun renameSession(id: String, directory: String?, title: String) {
        call("PATCH", "/session/$id", dir(directory), buildJsonObject { put("title", title) })
    }

    suspend fun archiveSession(id: String, directory: String?) {
        call("PATCH", "/session/$id", dir(directory), buildJsonObject { putJsonObject("time") { put("archived", System.currentTimeMillis()) } })
    }

    suspend fun setSessionPermission(id: String, directory: String?, rules: JsonArray) {
        call("PATCH", "/session/$id", dir(directory), buildJsonObject { put("permission", rules) })
    }

    suspend fun deleteSession(id: String, directory: String?) { call("DELETE", "/session/$id", dir(directory)) }

    suspend fun forkSession(id: String, directory: String?, messageID: String?): Session =
        OcJson.decodeFromJsonElement(
            Session.serializer(),
            call("POST", "/session/$id/fork", dir(directory), buildJsonObject { messageID?.let { put("messageID", it) } })!!,
        )

    suspend fun summarize(id: String, directory: String?, providerID: String, modelID: String) {
        call("POST", "/session/$id/summarize", dir(directory), buildJsonObject { put("providerID", providerID); put("modelID", modelID) }, limit = 15 * 60_000L)
    }

    suspend fun deleteMessage(id: String, directory: String?, messageID: String) { call("DELETE", "/session/$id/message/$messageID", dir(directory)) }

    suspend fun abort(id: String, directory: String?) { call("POST", "/session/$id/abort", dir(directory)) }

    suspend fun revert(id: String, directory: String?, messageID: String) {
        call("POST", "/session/$id/revert", dir(directory), buildJsonObject { put("messageID", messageID) })
    }

    suspend fun unrevert(id: String, directory: String?) { call("POST", "/session/$id/unrevert", dir(directory)) }

    suspend fun statuses(directory: String?): Map<String, JsonObject> =
        (call("GET", "/session/status", dir(directory)) as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonObject)?.let { k to it } }?.toMap().orEmpty()

    suspend fun messages(id: String, directory: String?, limit: Int = 300): List<MessageWithParts> =
        parseMessages(call("GET", "/session/$id/message", dir(directory) + mapOf("limit" to limit.toString())) ?: JsonArray(emptyList()))

    suspend fun todos(id: String, directory: String?): JsonArray =
        call("GET", "/session/$id/todo", dir(directory)) as? JsonArray ?: JsonArray(emptyList())

    suspend fun diff(id: String, directory: String?): JsonArray =
        call("GET", "/session/$id/diff", dir(directory)) as? JsonArray ?: JsonArray(emptyList())

    /** [parts] are ready-made parts: text and files (images as data: URLs). */
    suspend fun promptAsync(
        id: String,
        directory: String?,
        parts: JsonArray,
        providerID: String?,
        modelID: String?,
        agent: String?,
        variant: String?,
        system: String? = null,
    ) {
        val body = buildJsonObject {
            if (!providerID.isNullOrBlank() && !modelID.isNullOrBlank()) {
                putJsonObject("model") { put("providerID", providerID); put("modelID", modelID) }
            }
            if (!agent.isNullOrBlank()) put("agent", agent)
            if (!variant.isNullOrBlank()) put("variant", variant)
            if (!system.isNullOrBlank()) put("system", system)
            put("parts", parts)
        }
        // the server answers "taken" and only then loads what the message needs; when that fails nobody hears of it.
        // So the folder is loaded first, and no reload of the settings gets between the two.
        reload.withLock {
            if (!Graph.devices.isRemote) connectedProviders(directory)
            lastPrompt = System.currentTimeMillis()
            call("POST", "/session/$id/prompt_async", dir(directory), body)
        }
    }

    /** Held while the server rereads its settings and while a message is being handed over: a reload in between ends the reply. */
    private val reload = kotlinx.coroutines.sync.Mutex()
    @Volatile private var lastPrompt = 0L

    /** A reply is running (or was asked for a moment ago, before its status arrived): a reload would cut it off. */
    val busy get() = System.currentTimeMillis() - lastPrompt < 3_000 || Graph.chats.statuses.value.isNotEmpty()

    /** Forgets what the server loaded for [directory], for a reply that failed because loading was cut off. */
    suspend fun disposeInstance(directory: String?) = reload.withLock { call("POST", "/instance/dispose", dir(directory)); Unit }

    // ---------- permissions and questions ----------

    suspend fun permissions(directory: String?): List<PermissionReq> =
        (call("GET", "/permission", dir(directory)) as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::parsePermission) }

    suspend fun replyPermission(requestId: String, directory: String?, reply: String) {
        call("POST", "/permission/$requestId/reply", dir(directory), buildJsonObject { put("reply", reply) })
    }

    suspend fun questions(directory: String?): List<QuestionReq> =
        (call("GET", "/question", dir(directory)) as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::parseQuestion) }

    suspend fun replyQuestion(requestId: String, directory: String?, answers: List<List<String>>) {
        call("POST", "/question/$requestId/reply", dir(directory), buildJsonObject {
            putJsonArray("answers") { answers.forEach { a -> add(buildJsonArray { a.forEach { add(JsonPrimitive(it)) } }) } }
        })
    }

    suspend fun rejectQuestion(requestId: String, directory: String?) { call("POST", "/question/$requestId/reject", dir(directory)) }

    // ---------- providers and models ----------

    /** The first call after a start loads the providers, minutes on a weak phone, hence the long limit. */
    suspend fun connectedProviders(directory: String? = null): ProvidersResponse =
        OcJson.decodeFromJsonElement(ProvidersResponse.serializer(), call("GET", "/config/providers", dir(directory), limit = 5 * 60_000L) ?: throw IOException("Empty answer from the server"))

    suspend fun allProviders(): AllProvidersResponse =
        OcJson.decodeFromJsonElement(AllProvidersResponse.serializer(), call("GET", "/provider", limit = 5 * 60_000L) ?: throw IOException("Empty answer from the server"))

    suspend fun providerAuthMethods(): Map<String, List<AuthMethod>> =
        OcJson.decodeFromJsonElement(
            MapSerializer(String.serializer(), ListSerializer(AuthMethod.serializer())),
            call("GET", "/provider/auth") ?: JsonObject(emptyMap()),
        )

    suspend fun setApiKey(providerId: String, key: String) {
        call("PUT", "/auth/$providerId", body = buildJsonObject { put("type", "api"); put("key", key) })
        runCatching { app.ocmobile.data.KeyHistory.remember(providerId, key) }
    }

    suspend fun removeAuth(providerId: String) { call("DELETE", "/auth/$providerId") }

    /** Returns the sign-in link and a hint; method is an index from [providerAuthMethods]. */
    suspend fun oauthAuthorize(providerId: String, method: Int, inputs: Map<String, String> = emptyMap()): JsonObject =
        call("POST", "/provider/$providerId/oauth/authorize", body = buildJsonObject {
            put("method", method)
            if (inputs.isNotEmpty()) putJsonObject("inputs") { inputs.forEach { (k, v) -> put(k, v) } }
        }) as? JsonObject ?: JsonObject(emptyMap())

    /** Device-code sign-in waits for the user to confirm in the browser, hence the long timeout. */
    private val longHttp by lazy { http.newBuilder().readTimeout(10, TimeUnit.MINUTES).callTimeout(0, TimeUnit.MILLISECONDS).build() }

    suspend fun oauthCallback(providerId: String, method: Int, code: String?) {
        val body = OcJson.encodeToString(JsonElement.serializer(), buildJsonObject { put("method", method); code?.let { put("code", it) } }).toRequestBody(jsonType)
        val req = request("/provider/$providerId/oauth/callback").post(body).build()
        longHttp.newCall(req).read(10 * 60_000L, hangUp = true) { r ->
            val text = withContext(Dispatchers.IO) { r.body.string() }
            if (!r.isSuccessful) throw ApiException(r.code, errorText(text, r.code))
        }
    }

    /** After keys change, instances must be recreated to see the new providers. */
    suspend fun disposeAll() = reload.withLock { call("POST", "/global/dispose"); Unit }

    // ---------- config, agents, MCP ----------

    suspend fun config(): JsonObject = call("GET", "/config") as? JsonObject ?: JsonObject(emptyMap())

    /** Global config (~/.config/opencode): the server writes the file itself and applies changes without a restart. */
    suspend fun patchGlobalConfig(patch: JsonObject): JsonObject = reload.withLock {
        val now = runCatching { call("GET", "/global/config") as? JsonObject }.getOrNull()
        // already so: writing it again would only make the server reload
        if (now != null && covers(now, patch)) return now
        val r = call("PATCH", "/global/config", body = patch) as? JsonObject ?: JsonObject(emptyMap())
        // the server answers first and reloads in the background, and a message sent right after died in it:
        // this waits until the reload is over
        runCatching { call("POST", "/global/dispose") }
        // the server wrote these itself and reads them: the copy to go back to when something breaks them later
        runCatching { call("GET", "/config"); Graph.runtime.settingsWork() }
        r
    }

    /** The same, but not under a running reply: waits until the chats are quiet (ten minutes at most, then it is left out). */
    suspend fun patchWhenQuiet(patch: JsonObject): Boolean {
        kotlinx.coroutines.withTimeoutOrNull(600_000) { while (busy) kotlinx.coroutines.delay(1_000) } ?: return false
        return runCatching { patchGlobalConfig(patch) }.isSuccess
    }

    /**
     * A setting for all chats. It used to go to PATCH /config, which writes a config.json into the server's own
     * folder that OpenCode 1.x never reads back, so the default agent, the small model and permissions chosen here
     * were lost. While a reply runs it is written after it.
     */
    suspend fun patchConfig(patch: JsonObject): JsonObject {
        if (!busy) { patchGlobalConfig(patch); return config() }
        Graph.scope.launch { patchWhenQuiet(patch) }
        return merge(config(), patch)
    }

    suspend fun agents(): List<AgentInfo> =
        OcJson.decodeFromJsonElement(ListSerializer(AgentInfo.serializer()), call("GET", "/agent") ?: JsonArray(emptyList()))

    suspend fun commands(): List<NamedItem> =
        OcJson.decodeFromJsonElement(ListSerializer(NamedItem.serializer()), call("GET", "/command") ?: JsonArray(emptyList()))

    suspend fun skills(): List<NamedItem> =
        OcJson.decodeFromJsonElement(ListSerializer(NamedItem.serializer()), call("GET", "/skill") ?: JsonArray(emptyList()))

    /** Tools the server gives the model (built-in and MCP), with descriptions and parameter schemas. */
    suspend fun tools(providerId: String, modelId: String, directory: String?): JsonArray =
        call("GET", "/experimental/tool", mapOf("provider" to providerId, "model" to modelId, "directory" to directory)) as? JsonArray ?: JsonArray(emptyList())

    suspend fun mcpStatus(): JsonObject = call("GET", "/mcp") as? JsonObject ?: JsonObject(emptyMap())

    suspend fun mcpConnect(name: String) { call("POST", "/mcp/$name/connect") }
    suspend fun mcpDisconnect(name: String) { call("POST", "/mcp/$name/disconnect") }

    suspend fun mcpAdd(name: String, config: JsonObject) {
        call("POST", "/mcp", body = buildJsonObject { put("name", name); put("config", config) })
    }

    /** The server's default working directory (for a remote device, where the app has no projects of its own). */
    suspend fun serverDirectory(): String? = (call("GET", "/path") as? JsonObject)?.str("directory")

    suspend fun projects(): JsonArray = call("GET", "/project") as? JsonArray ?: JsonArray(emptyList())

    suspend fun findFiles(query: String, directory: String?): List<String> =
        (call("GET", "/find/file", dir(directory) + mapOf("query" to query, "limit" to "20")) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }

    /**
     * A file's contents from the server's computer (inside the project): text as is, anything else as
     * base64 with its type. For Remote Control, where the files are not on this phone.
     */
    suspend fun fileContent(path: String, directory: String?): JsonObject? =
        call("GET", "/file/content", dir(directory) + mapOf("path" to path)) as? JsonObject

    private fun JsonArray?.orEmpty() = this ?: JsonArray(emptyList())
}
