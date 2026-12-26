package app.ocmobile.runtime

import android.util.Log
import app.ocmobile.Graph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Exit-IP rotation for the free OpenCode models, ported from opencode-infinite.
 *
 * The OpenCode server's traffic goes through a local TCP front (127.0.0.1:41000) that relays to the active
 * route: a Cloudflare WARP WireGuard tunnel run in user space by wireproxy (no root), a free HTTP proxy from
 * a public list, or Tor's HTTP tunnel. Because the server only sees the fixed front port, the route behind it
 * can be swapped without restarting the server: when a free model answers with a limit, a fresh exit IP is
 * brought up and the last message is sent again on the same model.
 */
object Egress {
    data class State(
        val preset: String = "off",
        val phase: String = "idle", // idle | starting | rotating | ready | error
        val ip: String = "",
        val warp: String = "",
        val loc: String = "",
        val backend: String = "",
        val message: String = "",
        val log: List<String> = emptyList(),
        val busy: Boolean = false,
    )

    const val FRONT_PORT = 41000
    private const val SLOT_A_PORT = 41011
    private const val SLOT_B_PORT = 41012
    private const val TOR_PORT = 41018
    private const val EGRESS_ROOT = "/root/.config/cl0udly/egress"
    private const val WARP_DIR = "$EGRESS_ROOT/warp"
    private const val TOR_DIR = "$EGRESS_ROOT/tor"
    private const val PROXY_LIST_URL =
        "https://api.proxyscrape.com/v4/free-proxy-list/get?request=display_proxies&protocol=http&proxy_format=protocolipport&format=text"
    private val ENDPOINTS = listOf(
        "188.114.97.1:2408", "188.114.96.1:2408", "188.114.99.1:2408", "188.114.98.1:2408",
        "162.159.195.1:2408", "162.159.192.1:2408", "engage.cloudflareclient.com:2408",
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Its own scope: delayed cleanup of an old WARP slot outlives a screen. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val frontLock = Any()
    private var serverSocket: ServerSocket? = null
    private var pool: ExecutorService? = null
    @Volatile private var candidates: List<Pair<String, Int>> = emptyList()
    private val slots = HashMap<String, Process>()
    private var activeSlot: String? = null
    private var torProcess: Process? = null
    private var torIp = ""
    private val logLock = Any()

    private data class Trace(val ip: String, val warp: String, val loc: String)

    // ---------- public entry points ----------

    /** The proxy environment for `opencode serve`, or empty when the route is off or could not come up. */
    suspend fun prepareForServer(): Map<String, String> {
        if (Graph.prefs.egressPreset == "off") return emptyMap()
        val ok = runCatching { ensureReady() }.getOrDefault(false)
        return if (ok) envForServer() else emptyMap()
    }

    fun envForServer(): Map<String, String> {
        if (Graph.prefs.egressPreset == "off") return emptyMap()
        val p = "http://127.0.0.1:$FRONT_PORT"
        return mapOf(
            "HTTP_PROXY" to p, "HTTPS_PROXY" to p, "ALL_PROXY" to p,
            "http_proxy" to p, "https_proxy" to p, "all_proxy" to p,
            "NO_PROXY" to "localhost,127.0.0.1,::1", "no_proxy" to "localhost,127.0.0.1,::1",
        )
    }

    /** Brings the selected route up if it is not up yet; true when the front has a working exit. */
    suspend fun ensureReady(): Boolean = mutex.withLock { ensureLocked(rotate = false) }

    /** Swaps the route for a brand-new exit IP (same preset). True when the front now uses a different exit. */
    suspend fun rotate(): Boolean = mutex.withLock { ensureLocked(rotate = true) }

    /** Saves the preset, brings it up and restarts the server so it picks up the proxy environment. */
    suspend fun selectPreset(preset: String) {
        val rt = Graph.runtime.state.value
        val wasRunning = rt is RuntimeState.Running || rt is RuntimeState.Starting
        if (wasRunning) { Graph.runtime.stopServer(); delay(2000) }
        Graph.prefs.egressPreset = preset
        if (preset == "off") {
            mutex.withLock { stopAllLocked() }
            _state.update { State(preset = "off") }
        } else {
            runCatching { ensureReady() }
        }
        if (wasRunning) Graph.runtime.startServer()
    }

    private suspend fun ensureLocked(rotate: Boolean): Boolean {
        val preset = Graph.prefs.egressPreset
        if (preset == "off") { stopAllLocked(); return false }
        if (!startFront()) {
            _state.update { it.copy(phase = "error", preset = preset, busy = false, message = "Local proxy could not listen on 127.0.0.1:$FRONT_PORT") }
            return false
        }
        if (_state.value.preset != preset) {
            stopRoutesLocked()
            _state.update { it.copy(preset = preset) }
        }
        _state.update { it.copy(preset = preset, busy = true, phase = if (rotate) "rotating" else "starting", message = "") }
        val ok = try {
            when (preset) {
                "warp" -> ensureWarpLocked(rotate)
                "proxy" -> ensureProxyLocked(rotate)
                "tor" -> ensureTorLocked(rotate)
                else -> false
            }
        } catch (e: Exception) {
            addLog("$preset failed: ${e.message}")
            false
        }
        if (!ok) {
            val msg = when (preset) {
                "warp" -> "Cloudflare WARP did not come up"
                "proxy" -> "No working free proxy found"
                "tor" -> "Tor did not come up"
                else -> "Unknown route"
            }
            _state.update { it.copy(phase = "error", busy = false, preset = preset, message = msg) }
        } else {
            _state.update { it.copy(preset = preset, busy = false) }
        }
        return ok
    }

    private fun stopAllLocked() {
        stopRoutesLocked()
        stopFront()
        _state.update { it.copy(preset = "off", phase = "idle", ip = "", warp = "", loc = "", backend = "", message = "", busy = false) }
    }

    // ---------- local TCP front ----------

    private fun startFront(): Boolean {
        synchronized(frontLock) {
            val ss = serverSocket
            if (ss != null && ss.isBound && !ss.isClosed) return true
            return try {
                val s = ServerSocket()
                s.reuseAddress = true
                s.bind(InetSocketAddress("127.0.0.1", FRONT_PORT), 64)
                val exec = Executors.newCachedThreadPool { r -> Thread(r, "egress-front").apply { isDaemon = true } }
                serverSocket = s
                pool = exec
                Thread({ acceptLoop(s, exec) }, "egress-accept").apply { isDaemon = true; start() }
                addLog("front listening on 127.0.0.1:$FRONT_PORT")
                true
            } catch (e: Exception) {
                addLog("front bind failed: ${e.message}")
                false
            }
        }
    }

    private fun stopFront() {
        synchronized(frontLock) {
            runCatching { serverSocket?.close() }
            serverSocket = null
            pool?.shutdownNow()
            pool = null
        }
        candidates = emptyList()
    }

    private fun acceptLoop(ss: ServerSocket, exec: ExecutorService) {
        while (!ss.isClosed) {
            val client = try { ss.accept() } catch (_: Exception) { break }
            try { exec.execute { handleClient(client) } } catch (_: Exception) { runCatching { client.close() } }
        }
    }

    private fun handleClient(client: Socket) {
        var upstream: Socket? = null
        try {
            for ((h, p) in candidates) {
                val s = Socket()
                try {
                    s.tcpNoDelay = true
                    s.connect(InetSocketAddress(h, p), 1500)
                    upstream = s
                    break
                } catch (_: Exception) {
                    runCatching { s.close() }
                }
            }
            val up = upstream
            if (up == null) { runCatching { client.close() }; return }
            client.tcpNoDelay = true
            val done = CountDownLatch(2)
            Thread({ pipe(client, up, done) }, "egress-c2u").apply { isDaemon = true; start() }
            Thread({ pipe(up, client, done) }, "egress-u2c").apply { isDaemon = true; start() }
        } catch (_: Exception) {
            runCatching { client.close() }
            runCatching { upstream?.close() }
        }
    }

    private fun pipe(from: Socket, to: Socket, done: CountDownLatch) {
        try {
            val input = from.getInputStream()
            val out = to.getOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n == 0) continue
                out.write(buf, 0, n)
                out.flush()
            }
            runCatching { to.shutdownOutput() }
        } catch (_: Exception) {
            runCatching { to.close() }
        } finally {
            done.countDown()
            if (done.count == 0L) {
                runCatching { from.close() }
                runCatching { to.close() }
            }
        }
    }

    // ---------- route helpers ----------

    private fun slotPort(slot: String) = if (slot == "b") SLOT_B_PORT else SLOT_A_PORT

    private fun stopSlot(slot: String) {
        val p = slots.remove(slot)
        if (p != null) {
            runCatching { p.destroy() }
            if (p.isAlive) runCatching { p.destroyForcibly() }
        }
    }

    private fun stopRoutesLocked() {
        for (k in slots.keys.toList()) stopSlot(k)
        activeSlot = null
        stopTorLocked()
        torIp = ""
        candidates = emptyList()
    }

    private fun addLog(line: String) {
        val clean = line.trim().take(240)
        if (clean.isEmpty()) return
        Log.d("ocm-egress", clean)
        synchronized(logLock) { _state.update { it.copy(log = (it.log + clean).takeLast(80)) } }
    }

    private fun installBinary(name: String, asset: String): Boolean {
        val src = File(Graph.paths.nativeDir, asset)
        if (!src.isFile) { addLog("missing $asset in the apk"); return false }
        val dst = Graph.paths.host("/usr/local/bin/$name")
        return runCatching {
            dst.parentFile?.mkdirs()
            if (!dst.isFile || dst.length() != src.length()) src.copyTo(dst, overwrite = true)
            dst.setExecutable(true, false)
            true
        }.getOrElse { addLog("could not install $name: ${it.message}"); false }
    }

    private fun setReady(t: Trace, backend: String) {
        _state.update {
            it.copy(
                phase = "ready", ip = t.ip,
                warp = if (t.warp == "on" || t.warp == "plus") t.warp else "",
                loc = t.loc, backend = backend, message = "", busy = false,
            )
        }
    }

    private fun traceVia(proxyHost: String, proxyPort: Int, timeoutMs: Int = 6000): Trace? {
        var conn: HttpURLConnection? = null
        try {
            val url = URL("https://www.cloudflare.com/cdn-cgi/trace")
            val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress(proxyHost, proxyPort))
            val c = url.openConnection(proxy) as HttpURLConnection
            conn = c
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "Mozilla/5.0")
            c.setRequestProperty("Accept", "*/*")
            if (c.responseCode !in 200..299) return null
            val text = c.inputStream.bufferedReader().use { it.readText() }
            val map = HashMap<String, String>()
            for (line in text.lineSequence()) {
                val i = line.indexOf('=')
                if (i > 0) map[line.substring(0, i)] = line.substring(i + 1)
            }
            val ip = map["ip"]?.takeIf { it.isNotBlank() } ?: return null
            return Trace(ip, map["warp"] ?: "", map["loc"] ?: "")
        } catch (_: Exception) {
            return null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun httpGetText(url: String, timeoutMs: Int): String {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.setRequestProperty("User-Agent", "Mozilla/5.0")
            if (c.responseCode !in 200..299) "" else c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            runCatching { c.disconnect() }
        }
    }

    private fun ip64(ip: String): String {
        val s = ip.trim().lowercase()
        return if (s.contains(':')) s.split(':').take(4).joinToString(":") else s
    }

    private fun parseHostPort(s: String): Pair<String, Int>? {
        val i = s.lastIndexOf(':')
        if (i <= 0) return null
        val p = s.substring(i + 1).toIntOrNull() ?: return null
        if (p !in 1..65535) return null
        return s.substring(0, i) to p
    }

    // ---------- WARP (wgcf + wireproxy, no root) ----------

    private suspend fun ensureWarpLocked(rotate: Boolean): Boolean {
        if (!installBinary("wgcf", "libwgcf.so") || !installBinary("wireproxy", "libwireproxy.so")) return false
        val dir = Graph.paths.host(WARP_DIR)
        dir.mkdirs()
        val profile = File(dir, "wgcf-profile.conf")
        if (!profile.isFile || profile.length() < 20) {
            addLog("registering a WARP peer")
            val r1 = runGuestLogged(listOf("/usr/local/bin/wgcf", "register", "--accept-tos"), WARP_DIR, 90)
            if (r1 == 0) runGuestLogged(listOf("/usr/local/bin/wgcf", "generate"), WARP_DIR, 60)
            if (!profile.isFile || profile.length() < 20) {
                addLog("wgcf did not produce a profile (rc=$r1)")
                return false
            }
        }
        val cur = activeSlot
        if (!rotate && cur != null) {
            val proc = slots[cur]
            if (proc != null && proc.isAlive) {
                val t = traceVia("127.0.0.1", slotPort(cur))
                if (t != null && (t.warp == "on" || t.warp == "plus")) {
                    setActive(cur)
                    setReady(t, "warp:$cur")
                    return true
                }
            }
        }
        return rotateWarpLocked(dir, profile)
    }

    private suspend fun runGuestLogged(argv: List<String>, cwd: String, timeoutSec: Long): Int =
        runCatching {
            Graph.runtime.runGuest(argv, cwd = cwd, timeoutSec = timeoutSec, log = true, onLine = { addLog("wgcf: $it") })
        }.getOrElse { addLog("exec failed: ${it.message}"); -1 }

    private fun nextEndpoint(dir: File): String {
        val f = File(dir, "endpoint.idx")
        val raw = runCatching { f.readText().trim().toInt() }.getOrDefault(0)
        val idx = if (raw in ENDPOINTS.indices) raw else 0
        runCatching { f.writeText(((idx + 1) % ENDPOINTS.size).toString()) }
        return ENDPOINTS[idx]
    }

    private fun loadUsed(dir: File): MutableSet<String> {
        val f = File(dir, "used64")
        val now = System.currentTimeMillis() / 1000
        val kept = mutableListOf<Pair<Long, String>>()
        runCatching {
            f.readLines().forEach { line ->
                val p = line.trim().split(Regex("\\s+"))
                if (p.size >= 2) {
                    val t = p[0].toLongOrNull() ?: return@forEach
                    if (now - t < 86_400) kept.add(t to p[1])
                }
            }
        }
        runCatching { f.writeText(kept.joinToString("\n") { "${it.first} ${it.second}" }) }
        return kept.map { it.second }.toMutableSet()
    }

    private fun burnKey(dir: File, key: String) {
        if (key.isBlank()) return
        val now = System.currentTimeMillis() / 1000
        runCatching { File(dir, "used64").appendText("$now $key\n") }
    }

    private fun slotConfig(profile: String, endpoint: String, port: Int): String {
        val lines = profile.lines().toMutableList()
        var replaced = false
        for (i in lines.indices) {
            val tr = lines[i].trimStart()
            if (tr.startsWith("Endpoint", ignoreCase = true) && (tr.length == 8 || tr[8] == ' ' || tr[8] == '=')) {
                lines[i] = "Endpoint = $endpoint"
                replaced = true
                break
            }
        }
        val sb = StringBuilder(lines.joinToString("\n").trimEnd())
        if (!replaced) sb.append("\nEndpoint = ").append(endpoint)
        sb.append("\n\n[http]\nBindAddress = 127.0.0.1:").append(port).append("\n")
        return sb.toString()
    }

    private fun setActive(slot: String, keepOld: String? = null) {
        activeSlot = slot
        val list = mutableListOf("127.0.0.1" to slotPort(slot))
        if (keepOld != null && keepOld != slot && slots[keepOld]?.isAlive == true) list.add("127.0.0.1" to slotPort(keepOld))
        candidates = list
        runCatching { File(Graph.paths.host(WARP_DIR), "backend.cur").writeText(slot) }
    }

    private suspend fun rotateWarpLocked(dir: File, profile: File): Boolean {
        val profileText = runCatching { profile.readText() }.getOrNull() ?: return false
        val old = activeSlot
        val oldTrace = if (old != null && slots[old]?.isAlive == true) traceVia("127.0.0.1", slotPort(old), 4000) else null
        val oldKey = oldTrace?.let { ip64(it.ip) }
        val target = if (old == "a") "b" else "a"
        stopSlot(target)
        val used = loadUsed(dir)
        var okTrace: Trace? = null
        for (tryNo in 1..8) {
            val ep = nextEndpoint(dir)
            val conf = File(dir, "wireproxy.$target.conf")
            val wrote = runCatching { conf.writeText(slotConfig(profileText, ep, slotPort(target))) }.isSuccess
            if (!wrote) { addLog("could not write the slot config"); continue }
            val proc = runCatching {
                Graph.runtime.startGuest(
                    listOf("/usr/local/bin/wireproxy", "-c", "$WARP_DIR/wireproxy.$target.conf"),
                    WARP_DIR, emptyMap(), File(dir, "wireproxy.$target.log"),
                )
            }.getOrNull()
            if (proc == null) { addLog("try $tryNo via $ep: wireproxy would not start"); continue }
            slots[target] = proc
            var got: Trace? = null
            for (wait in 1..8) {
                delay(1000)
                if (!proc.isAlive) break
                val t = traceVia("127.0.0.1", slotPort(target), 4000)
                if (t != null && (t.warp == "on" || t.warp == "plus")) { got = t; break }
            }
            if (got == null) { addLog("try $tryNo via $ep: no WARP route"); stopSlot(target); continue }
            val key = ip64(got.ip)
            if (oldKey != null && key == oldKey) { addLog("try $tryNo via $ep: same exit /64 $key"); stopSlot(target); continue }
            if (key in used) { addLog("try $tryNo via $ep: $key was burned"); stopSlot(target); continue }
            okTrace = got
            break
        }
        val t = okTrace
        if (t == null) {
            addLog("no new WARP exit after 8 tries")
            if (old != null && slots[old]?.isAlive == true) setActive(old) else candidates = emptyList()
            return false
        }
        if (oldKey != null) burnKey(dir, oldKey)
        setActive(target, old)
        setReady(t, "warp:$target")
        addLog("warp $target: ${t.ip} ${t.loc} warp=${t.warp}")
        if (old != null) {
            scope.launch {
                delay(15_000)
                mutex.withLock { if (activeSlot != old) stopSlot(old) }
            }
        }
        return true
    }

    // ---------- free proxy list ----------

    private suspend fun ensureProxyLocked(rotate: Boolean): Boolean {
        val dir = Graph.paths.host(EGRESS_ROOT)
        dir.mkdirs()
        val backendFile = File(dir, "proxy.backend")
        val ipFile = File(dir, "proxy.ip")
        if (!rotate) {
            val hp = parseHostPort(runCatching { backendFile.readText().trim() }.getOrDefault(""))
            if (hp != null) {
                val t = traceVia(hp.first, hp.second, 6000)
                if (t != null) { setProxyBackend(hp.first, hp.second, t); return true }
            }
        }
        val oldIp = if (rotate) _state.value.ip.ifBlank { runCatching { ipFile.readText().trim() }.getOrDefault("") } else ""
        addLog("fetching the free proxy list")
        val listText = runCatching { httpGetText(PROXY_LIST_URL, 10_000) }.getOrNull().orEmpty()
        val found = Regex("([0-9]{1,3}(?:\\.[0-9]{1,3}){3}):([0-9]{2,5})").findAll(listText)
            .mapNotNull { m ->
                val h = m.groupValues[1]
                val p = m.groupValues[2].toIntOrNull() ?: return@mapNotNull null
                if (h.split('.').any { (it.toIntOrNull() ?: 256) !in 0..255 } || p !in 1..65535) null else (h to p)
            }
            .toList().distinct().shuffled().take(200)
        if (found.isEmpty()) { addLog("no proxies in the list"); return false }
        var fallback: Pair<Pair<String, Int>, Trace>? = null
        var tries = 0
        for (hp in found) {
            if (++tries > 20) break
            val t = traceVia(hp.first, hp.second, 4000) ?: continue
            if (oldIp.isBlank() || t.ip != oldIp) {
                runCatching { ipFile.writeText(t.ip) }
                addLog("proxy ${hp.first}:${hp.second} -> ${t.ip} ${t.loc}")
                setProxyBackend(hp.first, hp.second, t)
                return true
            }
            if (fallback == null) fallback = hp to t
        }
        val fb = fallback
        if (fb != null) {
            runCatching { ipFile.writeText(fb.second.ip) }
            setProxyBackend(fb.first.first, fb.first.second, fb.second)
            return true
        }
        addLog("tried $tries proxies, none answered")
        return false
    }

    private fun setProxyBackend(host: String, port: Int, t: Trace) {
        candidates = listOf(host to port)
        runCatching { File(Graph.paths.host(EGRESS_ROOT), "proxy.backend").writeText("$host:$port") }
        setReady(t, "proxy $host:$port")
    }

    // ---------- Tor ----------

    private suspend fun ensureTorLocked(rotate: Boolean): Boolean {
        val dir = Graph.paths.host(TOR_DIR)
        dir.mkdirs()
        if (!Graph.paths.host("/usr/bin/tor").isFile) {
            addLog("installing tor in Ubuntu")
            val rc = runCatching {
                Graph.runtime.runGuest(
                    listOf("/bin/bash", "-lc", "apt-get update >/dev/null 2>&1 && apt-get install -y --no-install-recommends tor"),
                    cwd = "/root", timeoutSec = 600, log = true, onLine = { addLog("apt: $it") },
                )
            }.getOrElse { addLog("apt failed: ${it.message}"); -1 }
            if (!Graph.paths.host("/usr/bin/tor").isFile) { addLog("tor not installed (rc=$rc)"); return false }
        }
        val cur = torProcess
        if (!rotate && cur != null && cur.isAlive) {
            val t = traceVia("127.0.0.1", TOR_PORT)
            if (t != null) {
                torIp = t.ip
                candidates = listOf("127.0.0.1" to TOR_PORT)
                setReady(t, "tor")
                return true
            }
        }
        val oldIp = if (rotate) torIp.ifBlank { _state.value.ip } else ""
        val rounds = if (rotate) 3 else 2
        for (round in 1..rounds) {
            stopTorLocked()
            delay(500)
            val proc = runCatching {
                Graph.runtime.startGuest(
                    listOf(
                        "/usr/bin/tor", "--SocksPort", "0",
                        "--HTTPTunnelPort", "127.0.0.1:$TOR_PORT",
                        "--DataDirectory", "$TOR_DIR/data",
                        "--Log", "notice stdout",
                    ),
                    "/root", emptyMap(), File(dir, "tor.log"),
                )
            }.getOrNull()
            if (proc == null) { addLog("tor would not start"); continue }
            torProcess = proc
            var got: Trace? = null
            for (wait in 1..45) {
                delay(1000)
                if (!proc.isAlive) break
                val t = traceVia("127.0.0.1", TOR_PORT, 4000)
                if (t != null) { got = t; break }
            }
            if (got == null) { addLog("tor round $round: no exit yet"); stopTorLocked(); continue }
            if (oldIp.isNotBlank() && got.ip == oldIp) { addLog("tor round $round: same exit, restarting"); continue }
            torIp = got.ip
            candidates = listOf("127.0.0.1" to TOR_PORT)
            setReady(got, "tor")
            addLog("tor: ${got.ip} ${got.loc}")
            return true
        }
        addLog("tor: no working exit")
        return false
    }

    private fun stopTorLocked() {
        val p = torProcess
        torProcess = null
        if (p != null) {
            runCatching { p.destroy() }
            if (p.isAlive) runCatching { p.destroyForcibly() }
        }
    }
}
