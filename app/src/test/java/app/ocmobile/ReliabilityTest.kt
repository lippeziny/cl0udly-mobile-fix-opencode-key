package app.ocmobile

import app.ocmobile.data.CustomProviders
import app.ocmobile.data.CustomProviders.Kind
import app.ocmobile.data.UsageTracker
import app.ocmobile.data.stopTurn
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

class ReliabilityTest {
    @Test fun limitsStayWhileSitesDontAnswer() {
        val before = mapOf("opencode-go" to 40, "openai" to 10)
        fun keep(found: Map<String, Int>, signedIn: Set<String>, unanswered: Boolean) = UsageTracker.keepPlans(before, found, signedIn, unanswered)
        assertEquals(before, keep(emptyMap(), before.keys, true))
        assertEquals(mapOf("opencode-go" to 41, "openai" to 10), keep(mapOf("opencode-go" to 41), before.keys, true))
        // signed out, or the site said there is no plan: gone
        assertEquals(mapOf("opencode-go" to 40), keep(emptyMap(), setOf("opencode-go"), true))
        assertEquals(emptyMap<String, Int>(), keep(emptyMap(), before.keys, false))
    }

    @Test fun goingBackWaitsForTheServer() = runBlocking {
        var asked = 0; var stops = 0
        assertTrue(stopTurn({ stops++ }, { ++asked < 4 }, limit = 1_000, step = 1))
        assertEquals(4, asked); assertEquals(1, stops)
        // still running, or no answer at all: never taken for "over"
        assertFalse(stopTurn({}, { true }, limit = 20, step = 1))
        assertFalse(stopTurn({}, { error("no answer") }, limit = 20, step = 1))
    }

    @Test fun addressesAsOpenCodeWantsThem() {
        fun a(u: String) = CustomProviders.normalize(Kind.Anthropic, u)
        assertEquals("https://api.z.ai/api/anthropic/v1", a("https://api.z.ai/api/anthropic/"))
        assertEquals("https://api.anthropic.com/v1", a("https://api.anthropic.com/v1/messages"))
        assertEquals("https://x.dev/v1", a("https://x.dev/v1"))
        assertEquals("", a(" "))
        assertEquals("http://10.0.0.2:11434/v1", CustomProviders.normalize(Kind.Ollama, "10.0.0.2:11434"))
        // an OpenAI-style address may end in anything (…/v1beta/openai), so it stays as typed
        assertEquals("https://g.dev/v1beta/openai", CustomProviders.normalize(Kind.OpenAI, "https://g.dev/v1beta/openai/chat/completions"))
    }

    /** Answers each request with the status [code] gives for its headers. */
    private fun server(code: (String) -> Int, use: suspend (String) -> Unit) {
        val s = ServerSocket(0)
        thread(isDaemon = true) {
            while (true) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                c.use {
                    val r = it.getInputStream().bufferedReader()
                    val head = StringBuilder(); var len = 0
                    while (true) { val l = r.readLine() ?: break; if (l.isEmpty()) break; head.append(l.lowercase()).append('\n'); if (l.startsWith("Content-Length", true)) len = l.substringAfter(':').trim().toInt() }
                    repeat(len) { r.read() }
                    it.getOutputStream().write("HTTP/1.1 ${code(head.toString())} X\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}".toByteArray())
                }
            }
        }
        s.use { runBlocking { use("http://127.0.0.1:${s.localPort}/v1") } }
    }

    @Test fun findsHowTheServerTakesTheKey() {
        server({ if ("authorization: bearer k" in it) 200 else 401 }) { assertTrue(CustomProviders.wantsBearer(it, "k", "m")) }
        server({ if ("x-api-key: k" in it) 200 else 401 }) { assertFalse(CustomProviders.wantsBearer(it, "k", "m")) }
        // an unknown model is no word about the key
        server({ 404 }) { assertFalse(CustomProviders.wantsBearer(it, "k", "m")); assertEquals(0, CustomProviders.fetchModels(Kind.Anthropic, it, "k").size) }
        server({ 401 }) { assertTrue(runCatching { CustomProviders.wantsBearer(it, "k", "m") }.isFailure) }
    }
}
