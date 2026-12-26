package app.ocmobile.data

import app.ocmobile.Graph
import app.ocmobile.api.OcJson
import app.ocmobile.api.ProvidersResponse
import app.ocmobile.api.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/**
 * The chat list and the models as they were the last time, so the app opens with everything in place instead of
 * waiting for the server. Only what the menus show, never messages or keys; the server's own answer replaces it.
 */
object StartCache {
    private val dir get() = File(Graph.app.noBackupFilesDir, "start")

    suspend fun sessions(): List<Session>? = read("sessions", ListSerializer(Session.serializer()))?.ifEmpty { null }
    suspend fun providers(): ProvidersResponse? = read("models", ProvidersResponse.serializer())?.takeIf { it.providers.isNotEmpty() }

    fun keep(list: List<Session>) = write("sessions", ListSerializer(Session.serializer()), list.sortedByDescending { it.time.updated }.take(300))
    fun keep(r: ProvidersResponse) = write("models", ProvidersResponse.serializer(), r)

    private suspend fun <T> read(name: String, s: KSerializer<T>): T? = withContext(Dispatchers.IO) { runCatching { OcJson.decodeFromString(s, File(dir, name).readText()) }.getOrNull() }

    private fun <T> write(name: String, s: KSerializer<T>, v: T) {
        Graph.scope.launch(Dispatchers.IO) {
            runCatching {
                val text = OcJson.encodeToString(s, v)
                synchronized(this@StartCache) {
                    val f = File(dir, name)
                    if (f.isFile && f.readText() == text) return@launch
                    dir.mkdirs(); File(dir, "$name.new").let { it.writeText(text); it.renameTo(f) }
                }
            }
        }
    }
}
