package app.ocmobile.runtime

import app.ocmobile.BuildConfig
import app.ocmobile.data.Kits
import app.ocmobile.data.I18n
import app.ocmobile.data.Vault
import app.ocmobile.data.Brain
import app.ocmobile.data.Jailbreak
import app.ocmobile.data.CHAT_DIR
import app.ocmobile.data.PhoneBridge
import app.ocmobile.Graph
import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import app.ocmobile.api.OpenCodeApi
import app.ocmobile.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Owns the local server: installs the Ubuntu rootfs and OpenCode, runs
 * `opencode serve` inside proot and keeps the process alive.
 */
class RuntimeController(
    private val app: Application,
    val paths: RuntimePaths,
    private val prefs: Prefs,
    private val api: OpenCodeApi,
) {
    companion object {
        const val ROOTFS_URL = "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-arm64.tar.gz"
        const val ROOTFS_SHA = "a91d5a93010193712d346d761372b7c9db6dfcf093893161c64ca107f05914f2"
        // Pin a tested version: the client is written against its API.
        const val OC_VERSION = "1.19.4"
        const val OC_SHA = "8568230ccd847dc93e95b9f6894379077d3e014a16b48040743573e77c23e85f"
        /** The same Ubuntu archive elsewhere (one checksum for all), for networks where Canonical's server is slow or closed. */
        val ROOTFS_MIRRORS = listOf(
            "https://mirrors.tuna.tsinghua.edu.cn/ubuntu-cdimage/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-arm64.tar.gz",
            "https://mirrors.aliyun.com/ubuntu-cdimage/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-arm64.tar.gz",
        )
        /** OpenCode's own npm package of the same version: GitHub is closed or crawls in some countries. */
        const val OC_NPM_SUM = "sha512-bA/QpgwRgv20xVay0b4EGo3IjMQQl4GbODjhXWGUvovoJYYyFosueox2aLASxTbHK6oP1zpUxaZRFhgNrhhfgA=="
        fun ocNpm(v: String) = listOf("https://registry.npmjs.org", "https://registry.npmmirror.com").map { "$it/opencode-linux-arm64/-/opencode-linux-arm64-$v.tgz" }
        /** An empty file here asks the app to have the server reread its settings. */
        const val RELOAD = "/root/.config/cl0udly/reload"
        const val OC_BIN = "/usr/local/bin/opencode"
        fun ocUrl(v: String) = "https://github.com/anomalyco/opencode/releases/download/v$v/opencode-linux-arm64.tar.gz"
    }

    val state = MutableStateFlow<RuntimeState>(
        if (BuildConfig.DEMO || !paths.localSupported || prefs.runtimeReady && paths.opencodeBin.exists()) RuntimeState.Stopped else RuntimeState.NotInstalled
    )
    val log = MutableStateFlow<List<String>>(emptyList())

    private val proot = ProotCommand(paths, prefs)
    @Volatile private var process: Process? = null
    @Volatile private var stopRequested = false
    @Volatile private var installing = false

    // what the app says about its repairs stays in the log, so a bug report shows them
    private val medic = Medic(paths.host("/root/.config/opencode"), paths.host("/root/.local/share/opencode"), File(app.filesDir, "settings-that-work"), paths::host, ::logLine)
    /** The server goes down because the app wants it to (a repair): it starts again at once and nobody calls it a crash. */
    @Volatile private var planned = false
    @Volatile private var healedAt = 0L
    private val healing = kotlinx.coroutines.sync.Mutex()

    fun settingsWork() = medic.works(now = true)

    private fun tell(cure: Medic.Cure) {
        Graph.chats.toasts.tryEmit(I18n.t(when (cure) {
            Medic.Cure.Settings -> "OpenCode's settings had a mistake. It's fixed, the server starts again"
            Medic.Cure.Helper -> "A helper's file was broken. It's set aside, the server starts again"
            Medic.Cure.Database -> "The chat database was damaged. The server starts with a new one, the old one is kept"
            Medic.Cure.Space -> "The phone ran out of space. Download caches are cleared, the server starts again"
            Medic.Cure.None -> return
        }))
    }

    /**
     * The server runs but answers every request with "the settings are wrong" ([body]). Takes the mistake out and
     * restarts it, since it remembers the bad settings until then. [asked]: when the failed request went out; one
     * from before the last repair complains about what is already fixed. True when it is worth asking again.
     */
    suspend fun heal(body: String, asked: Long): Boolean = withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
        healing.withLock {
            if (asked < healedAt) return@withLock true
            val p = process ?: return@withLock false
            // a reply that still runs is not cut off for this
            if (Graph.chats.statuses.value.isNotEmpty()) return@withLock false
            val cure = medic.answer(body)
            if (cure == Medic.Cure.None) return@withLock false
            tell(cure)
            planned = true
            state.value = RuntimeState.Starting
            kill(p)
            healedAt = System.currentTimeMillis()
            kotlinx.coroutines.withTimeoutOrNull(120_000) { state.first { it is RuntimeState.Running } } != null
        }
    }

    private fun came(version: String) {
        state.value = RuntimeState.Running(version)
        prefs.opencodeVersion = version
        // asked once: when it can read its settings they are kept, when it can't, the request itself heals them
        Graph.scope.launch { runCatching { api.config() }.onSuccess { withContext(Dispatchers.IO) { medic.works() } } }
    }

    fun logLine(s: String) = log.update { (it + s).takeLast(600) }

    // ---------- install ----------

    suspend fun install() = withContext(Dispatchers.IO) {
        if (installing || !paths.localSupported) return@withContext
        installing = true
        try {
            step("Preparing", null)
            paths.libDir.mkdirs()
            File(paths.nativeDir, "libtalloc.so").copyTo(File(paths.libDir, "libtalloc.so.2"), overwrite = true)

            if (!paths.rootfsReady) {
                val tgz = File(paths.downloads, "ubuntu-base.tar.gz")
                step("Downloading Ubuntu", 0f)
                Downloader.fetchAny((listOf(ROOTFS_URL) + ROOTFS_MIRRORS).map { Downloader.Source(it, ROOTFS_SHA) }, tgz) { d, t -> step("Downloading Ubuntu", frac(d, t), mb(d, t)) }
                step("Unpacking Ubuntu", 0f)
                paths.rootfs.deleteRecursively()
                val r = TarExtractor.extract(tgz, paths.rootfs) { d, t -> step("Unpacking Ubuntu", frac(d, t)) }
                logLine("rootfs: ${r.files} files, skipped ${r.skipped}") // i18n-ignore
                configureRootfs()
                tgz.delete()
            }

            Vault.restore()
            installOpencode(OC_VERSION, OC_URL_OR(OC_VERSION), if (OC_VERSION == "1.19.4") OC_SHA else null)
            smokeTest()

            prefs.runtimeReady = true
            state.value = RuntimeState.Stopped
        } catch (e: Throwable) {
            logLine("Install failed: ${e.message}") // i18n-ignore
            state.value = RuntimeState.InstallFailed(e.message ?: e.javaClass.simpleName)
        } finally {
            installing = false
        }
    }

    /**
     * OpenCode broke (a damaged binary, an update cut off): download it again over the old one. Only the program
     * is replaced; Ubuntu and everything under /root (chats, projects, sign-ins, memory) stay as they are.
     */
    suspend fun reinstallOpencode() = withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
        if (installing || !paths.localSupported) return@withContext
        stopServer()
        kotlinx.coroutines.withTimeoutOrNull(15_000) { while (serverAlive) kotlinx.coroutines.delay(200) }
        logLine("Reinstalling OpenCode, chats and projects stay") // i18n-ignore
        install()
        if (state.value is RuntimeState.Stopped) startServer()
    }

    /** Stops the server, deletes the undo history (gigabytes after long tasks), starts it again. Chats stay. */
    // to the end even if the screen that asked for it closes: cut off in the middle, the server stayed stopped
    suspend fun clearUndoHistory() = withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
        val was = serverAlive
        stopServer()
        kotlinx.coroutines.withTimeoutOrNull(15_000) { while (serverAlive) kotlinx.coroutines.delay(200) }
        Storage.clearSnapshots(paths)
        logLine("Undo history cleared") // i18n-ignore
        if (was) startServer()
    }

    private fun OC_URL_OR(v: String) = ocUrl(v)

    private fun installOpencode(version: String, url: String, sha: String?) {
        val tgz = File(paths.downloads, "opencode-$version.tar.gz")
        step("Downloading OpenCode $version", 0f)
        Downloader.fetchAny(listOf(Downloader.Source(url, sha)) + (if (version == "1.19.4") ocNpm(version).map { Downloader.Source(it, OC_NPM_SUM) } else emptyList()), tgz) { d, t -> step("Downloading OpenCode $version", frac(d, t), mb(d, t)) }
        step("Installing OpenCode", 0f)
        val tmp = File(paths.downloads, "oc-extract")
        tmp.deleteRecursively()
        TarExtractor.extract(tgz, tmp) { d, t -> step("Installing OpenCode", frac(d, t)) }
        val bin = tmp.walkTopDown().firstOrNull { it.isFile && it.name == "opencode" } ?: error("No opencode binary in the archive")
        paths.opencodeBin.parentFile?.mkdirs()
        paths.opencodeBin.delete()
        bin.copyTo(paths.opencodeBin, overwrite = true)
        paths.opencodeBin.setExecutable(true, false)
        tmp.deleteRecursively()
        tgz.delete()
        prefs.opencodeVersion = version
    }

    private suspend fun smokeTest() {
        step("Checking startup", null)
        suspend fun once(): Pair<Int, String> {
            val out = StringBuilder()
            val code = runGuest(listOf(OC_BIN, "--version"), timeoutSec = 120) { out.appendLine(it) }
            return code to out.toString()
        }
        var (code, out) = once()
        if (code != 0 || !Regex("\\d+\\.\\d+\\.\\d+").containsMatchIn(out)) {
            logLine("First launch failed (code $code), retrying with PROOT_NO_SECCOMP=1")
            prefs.noSeccomp = true
            val second = once()
            code = second.first; out = second.second
            if (code != 0 || !Regex("\\d+\\.\\d+\\.\\d+").containsMatchIn(out)) {
                prefs.noSeccomp = false
                error("opencode does not start in proot (code $code): ${out.trim().takeLast(400)}") // i18n-ignore
            }
        }
        logLine("opencode: ${out.trim()}")
    }

    private fun configureRootfs() {
        fun w(guest: String, text: String) {
            val f = paths.host(guest)
            f.parentFile?.mkdirs()
            f.delete()
            f.writeText(text)
        }
        Dns.write(paths, Dns.servers(app))
        w("/etc/hosts", "127.0.0.1 localhost\n::1 localhost ip6-localhost\n")
        w("/etc/hostname", "opencode-mobile\n")
        // apt inside proot can't drop privileges to the _apt user.
        w("/etc/apt/apt.conf.d/99proot", "APT::Sandbox::User \"root\";\nAcquire::Retries \"3\";\n")
        Storage.slimApt(paths)
        val pem = app.assets.open("cacert.pem").use { it.readBytes() }
        for (p in listOf("/etc/ssl/certs/ca-certificates.crt", "/etc/ssl/cert.pem")) {
            val f = paths.host(p); f.parentFile?.mkdirs(); f.delete(); f.writeBytes(pem)
        }
        paths.host("/root/work").mkdirs()
        paths.host("/root/.config/opencode").mkdirs()
        paths.host("/tmp").mkdirs()
        File(paths.rootfs, ".oc-configured").writeText("1")
    }

    private fun step(name: String, p: Float?, detail: String = "") {
        state.value = RuntimeState.Installing(name, p, detail)
    }
    private fun frac(d: Long, t: Long) = if (t > 0) (d.toFloat() / t).coerceIn(0f, 1f) else null
    private fun mb(d: Long, t: Long) = if (t > 0) "%.0f / %.0f MB".format(d / 1e6, t / 1e6) else "%.0f MB".format(d / 1e6)

    // ---------- run ----------

    suspend fun supervise() = withContext(Dispatchers.IO) {
        stopRequested = false
        Storage.slimApt(paths)
        runCatching { Storage.tidy(paths) }
        Dns.watch(app, paths)
        var failures = 0
        var neverUp = 0
        var windowStart = System.currentTimeMillis()
        while (isActive && !stopRequested) {
            state.value = RuntimeState.Starting
            runCatching { killStray() }
            paths.host(CHAT_DIR).mkdirs()
            paths.host(RELOAD).parentFile?.mkdirs()
            Brain.install()
            Kits.install()
            Brain.skipNpm()
            PhoneBridge.seedConfig()
            Jailbreak.install()
            var cameUp = false
            medic.starting()
            val said = java.util.Collections.synchronizedList(ArrayList<String>())
            // exit-IP rotation (opencode-infinite): when a route is selected, its local proxy goes into the server
            val egressEnv = runCatching { Egress.prepareForServer() }.getOrDefault(emptyMap())
            val cmd = proot.build(
                listOf(OC_BIN, "serve", "--hostname", "127.0.0.1", "--port", prefs.serverPort),
                // the chats' folder: what the app asks without naming one loads once, together with the chats, not twice
                cwd = CHAT_DIR,
                extraEnv = mapOf(
                    "OPENCODE_SERVER_PASSWORD" to prefs.serverPassword,
                    // the past-chats skill reads old chats through the server's own API
                    "OPENCODE_URL" to "http://127.0.0.1:${prefs.serverPort}",
                    "CL0UDLY_RELOAD" to RELOAD,
                    "OPENCODE_DISABLE_AUTOUPDATE" to "true",
                    // no language servers fetched behind the user's back: hundreds of megabytes of storage and memory
                    "OPENCODE_DISABLE_LSP_DOWNLOAD" to "true",
                    // two minutes by default: on a phone unpacking an app or a build takes longer and was cut off midway
                    "OPENCODE_EXPERIMENTAL_BASH_DEFAULT_TIMEOUT_MS" to "900000",
                ) + egressEnv,
            )
            val pb = ProcessBuilder(cmd).redirectErrorStream(true)
            pb.environment().putAll(proot.env())
            val p = try { pb.start() } catch (e: Exception) {
                state.value = RuntimeState.Crashed("Could not start proot: ${e.message}")
                return@withContext
            }
            process = p
            val listening = kotlinx.coroutines.CompletableDeferred<Unit>()
            val reader = launch {
                runCatching { p.inputStream.bufferedReader().forEachLine { logLine(it); if (said.size < 400) said.add(it); if ("server listening on" in it) listening.complete(Unit) } }
                listening.complete(Unit)
            }
            try {
                var version: String? = null
                val deadline = System.currentTimeMillis() + 120_000
                val pulse = Pulse()
                // OpenCode opens its port a moment before it listens there, and a request sent into that gap is never
                // answered: each one cost seconds, longer on a slow phone. So nothing is asked until it says it is ready
                while (isActive && !listening.isCompleted && System.currentTimeMillis() < deadline - 60_000) {
                    kotlinx.coroutines.withTimeoutOrNull(5_000) { listening.await() }
                    if (!listening.isCompleted) pulse.stuck()
                }
                while (isActive && p.isAlive && System.currentTimeMillis() < deadline && version == null) {
                    val t0 = System.currentTimeMillis()
                    // a slow phone (or a busy first start) answers after the 2 s quick check: wait longer after a while
                    version = try { api.healthVersionOrThrow(patient = System.currentTimeMillis() > deadline - 90_000) } catch (e: Exception) { android.util.Log.d("ocm-health", "err ${e.javaClass.simpleName} ${e.message}"); logLine("health: ${e.javaClass.simpleName} ${e.message}"); null }
                    android.util.Log.d("ocm-health", "version=$version in ${System.currentTimeMillis() - t0}ms")
                    if (version == null) {
                        if (pulse.stuck()) { logLine("The server hangs at its start, trying again"); kill(p); break } // i18n-ignore
                        delay(100)
                    }
                }
                if (version != null) {
                    cameUp = true
                    came(version)
                    failures = 0
                }
                // Watchdog: the process is alive but not answering (hung), so restart it instead of waiting forever.
                val dog = launch {
                    var bad = 0
                    var busySince = 0L
                    val since = System.currentTimeMillis()
                    while (isActive && p.isAlive) {
                        val cpu = cpuTicks()
                        delay(15_000)
                        val v = runCatching { kotlinx.coroutines.withTimeout(12_000) { api.healthVersionOrThrow(patient = true) } }
                        val ok = v.isSuccess
                        // it came up after the start wait ran out: the app said "Starting…" forever over a working server (#35)
                        v.getOrNull()?.let { ver -> cameUp = true; if (state.value !is RuntimeState.Running) { came(ver); failures = 0 } }
                        // not answering but busy: chewing on something big (compacting a long chat, a huge file) or
                        // waiting on the model in a chat that is still running. A restart would throw that work
                        // away and start it over, the "server restarted by itself and the reply took longer" bug.
                        val working = !ok && cpuTicks() - cpu > 100
                        val chatting = Graph.chats.statuses.value.isNotEmpty()
                        val busyNow = working || chatting
                        busySince = if (!busyNow) 0L else if (busySince == 0L) System.currentTimeMillis() else busySince
                        // ten minutes of computing is a hang after all; a chat waiting on a free model gets twenty
                        val patience = busyNow && System.currentTimeMillis() - busySince < if (chatting) 1_200_000 else 600_000
                        if (patience && bad == 0) logLine("Server is busy, waiting for it") // i18n-ignore
                        bad = if (ok) 0 else if (patience) maxOf(bad, 1) else bad + 1
                        // never answered since this start: a weak phone can take minutes over its first request (reading from
                        // storage, little CPU), and killing it there started the same wait over and over (#43)
                        if (!cameUp && pulse.stuck()) { logLine("The server hangs at its start, trying again"); kill(p); break } // i18n-ignore
                        val loading = state.value !is RuntimeState.Running && System.currentTimeMillis() - since < 360_000
                        if (bad >= 4 && !loading) { logLine("Server stopped answering, restarting"); kill(p); break } // i18n-ignore
                    }
                }
                // an agent that changed the settings asks to reread them once its reply is done (the fix-and-extend skill)
                val ears = launch {
                    val ask = paths.host(RELOAD)
                    while (isActive) {
                        delay(3_000)
                        if (!ask.isFile || api.busy) continue
                        ask.delete()
                        logLine("Reading the settings again") // i18n-ignore
                        runCatching { api.disposeAll() }
                        runCatching { api.config() }
                        runCatching { Graph.catalog.refresh() }
                    }
                }
                runInterruptible { p.waitFor() }
                dog.cancel(); ears.cancel()
                // the last lines say why it stopped
                kotlinx.coroutines.withTimeoutOrNull(1_000) { reader.join() }
            } finally {
                p.destroy()
                if (p.isAlive) { runCatching { p.waitFor(3, TimeUnit.SECONDS) }; if (p.isAlive) p.destroyForcibly() }
                process = null
                reader.cancel()
            }
            if (stopRequested) break
            if (planned) { planned = false; continue }
            val code = runCatching { p.exitValue() }.getOrDefault(-1)
            logLine("Server exited (code $code)") // i18n-ignore
            val now = System.currentTimeMillis()
            if (now - windowStart > 120_000) { failures = 0; windowStart = now }
            failures++
            recentCrashes = failures
            // it said what's wrong: that is repaired, and it starts again without a pause
            if (!cameUp) {
                val cure = medic.treat(said.toList())
                if (cure == Medic.Cure.Space) runCatching { Storage.clear(paths, "build") } // i18n-ignore
                if (cure != Medic.Cure.None) { tell(cure); failures = 0; recentCrashes = 0; continue }
            }
            // it died three times before it ever answered: on some kernels (older Xiaomi, MediaTek) proot's fast mode
            // passes the short check at install and fails under the server, so the other mode gets its turn
            neverUp = if (cameUp) 0 else neverUp + 1
            if (neverUp == 3) { prefs.noSeccomp = !prefs.noSeccomp; logLine("Never came up, trying PROOT_NO_SECCOMP=${if (prefs.noSeccomp) 1 else 0}") } // i18n-ignore
            // it doesn't say why: what it downloaded for itself goes (it comes back), then the program itself is checked
            if (neverUp == 2) { logLine("Never came up, clearing OpenCode's cache"); Storage.deleteTree(paths.host("/root/.cache/opencode")) } // i18n-ignore
            if (neverUp == 5) runCatching {
                val out = StringBuilder()
                val ok = runGuest(listOf(OC_BIN, "--version"), timeoutSec = 120) { out.appendLine(it) } == 0 && Regex("\\d+\\.\\d+\\.\\d+").containsMatchIn(out)
                if (!ok) { logLine("OpenCode itself is damaged, downloading it again"); installOpencode(OC_VERSION, OC_URL_OR(OC_VERSION), if (OC_VERSION == "1.19.4") OC_SHA else null) } // i18n-ignore
            }.onFailure { logLine("Medic: ${it.message}") } // i18n-ignore
            if (neverUp >= 6) neverUp = 0
            state.value = RuntimeState.Crashed("Server stopped (code $code). Restarting…")
            // don't give up: restart with a growing pause (up to 30 s) until the user stops the server
            delay((1500L * failures).coerceAtMost(30_000))
        }
        state.value = RuntimeState.Stopped
    }

    /**
     * CPU time the server has used so far, in clock ticks (100 a second), 0 when it isn't found. Growing while the
     * server doesn't answer means it is busy; standing still means it hangs.
     */
    fun cpuTicks(): Long {
        val port = prefs.serverPort
        return File("/proc").listFiles()?.sumOf { d ->
            if (d.name.toIntOrNull() == null) return@sumOf 0L
            val args = runCatching { File(d, "cmdline").readText().split('\u0000') }.getOrNull() ?: return@sumOf 0L
            if ("serve" !in args || args.windowed(2).none { it[0] == "--port" && it[1] == port }) return@sumOf 0L
            // after the name in brackets: state is field 3, utime and stime are 14 and 15
            runCatching { File(d, "stat").readText().substringAfterLast(')').trim().split(' ').let { it[11].toLong() + it[12].toLong() } }.getOrDefault(0L)
        } ?: 0L
    }

    /** Bytes the server has read so far, from files and storage; null when the phone doesn't tell. */
    private fun bytesRead(): Long? {
        val port = prefs.serverPort
        var known = false
        val sum = File("/proc").listFiles()?.sumOf { d ->
            if (d.name.toIntOrNull() == null) return@sumOf 0L
            val args = runCatching { File(d, "cmdline").readText().split('\u0000') }.getOrNull() ?: return@sumOf 0L
            if ("serve" !in args || args.windowed(2).none { it[0] == "--port" && it[1] == port }) return@sumOf 0L
            runCatching { File(d, "io").readLines().filter { it.startsWith("rchar") || it.startsWith("read_bytes") }.sumOf { it.substringAfter(':').trim().toLong() } }
                .onSuccess { known = true }.getOrDefault(0L)
        } ?: 0L
        return sum.takeIf { known }
    }

    /**
     * Tells a start that is slow from one that hangs. A weak phone may need minutes, but it computes or reads all the
     * while; one that did neither for a minute won't come up, and used to be waited for eight minutes.
     */
    private inner class Pulse {
        private var cpu = 0L
        private var io = -1L
        private var alive = System.currentTimeMillis()
        private var looked = 0L

        fun stuck(): Boolean {
            val now = System.currentTimeMillis()
            if (now - looked < 5_000) return false
            looked = now
            val c = cpuTicks(); val b = bytesRead()
            if (b == null || c - cpu > 5 || b != io) { cpu = c; io = b ?: -1L; alive = now }
            return now - alive > 60_000
        }
    }

    /** While the server is on its way up a request can only get lost: waits for it, six minutes at most. */
    suspend fun whenUp() {
        // the app has just opened and the server is about to be started
        if (state.value is RuntimeState.Stopped && prefs.autoStartServer && !userStopped) kotlinx.coroutines.withTimeoutOrNull(3_000) { state.first { it !is RuntimeState.Stopped } }
        if (state.value is RuntimeState.Starting) kotlinx.coroutines.withTimeoutOrNull(360_000) { state.first { it !is RuntimeState.Starting } }
    }

    /** It used the CPU over the next two seconds: busy, not hung. */
    suspend fun isWorking(): Boolean = withContext(Dispatchers.IO) { val a = cpuTicks(); delay(2_000); cpuTicks() - a > 20 }

    /** Crashes in the last two minutes; several in a row on Android 12+ is usually Android killing proot's processes. */
    @Volatile var recentCrashes = 0
        private set

    /** Android 12+ kills an app's "extra" child processes unless Developer options turn that off. */
    fun androidKillsChildren(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 31) return false
        val v = runCatching {
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java, String::class.java)
                .invoke(null, "persist.sys.fflag.override.settings_enable_monitor_phantom_procs", "true") as String
        }.getOrDefault("true")
        return v != "false"
    }

    /**
     * An `opencode serve` left from an earlier run: proot went away but the server inside it lived on, so the
     * chats still answered while the app said the server was stopped (and a new one could not take the port).
     * It runs under our own user, so it is found in /proc by its arguments and killed.
     */
    private fun killStray() {
        val me = android.os.Process.myPid()
        val port = prefs.serverPort
        File("/proc").listFiles()?.forEach { d ->
            val pid = d.name.toIntOrNull() ?: return@forEach
            if (pid == me) return@forEach
            val args = runCatching { File(d, "cmdline").readText().split('\u0000') }.getOrNull() ?: return@forEach
            if ("serve" in args && "--hostname" in args && args.windowed(2).any { it[0] == "--port" && it[1] == port }) {
                logLine("Stopping a server left from before (pid $pid)") // i18n-ignore
                android.os.Process.sendSignal(pid, 9)
            }
        }
    }

    /** A hung proot may ignore the polite signal, and waiting for it would keep the server down for good. */
    private fun kill(p: Process) {
        p.destroy()
        if (!runCatching { p.waitFor(4, TimeUnit.SECONDS) }.getOrDefault(false)) p.destroyForcibly()
    }

    /**
     * Back in the app after hours away: the phone may have slept the server into a state where it is alive but
     * deaf. Ask it right away and restart it if it doesn't answer, instead of leaving the screen dead until
     * the watchdog's next minute.
     */
    fun checkNow() {
        if (userStopped || state.value !is RuntimeState.Running) return
        val p = process ?: return startServer()
        Graph.scope.launch(Dispatchers.IO) {
            // a server deep in a reply can be slow to answer: give it time, and never cut a reply that is
            // still running (that ended it with "All fibers interrupted"); the minute watchdog still catches a real hang
            repeat(3) { i ->
                if (runCatching { kotlinx.coroutines.withTimeout(12_000) { api.healthVersionOrThrow(patient = true) } }.isSuccess) return@launch
                if (Graph.chats.statuses.value.isNotEmpty()) return@launch
                if (i < 2) delay(2_000)
            }
            if (isWorking()) return@launch
            if (process === p && p.isAlive) { logLine("Server did not answer after the app came back, restarting"); kill(p) } // i18n-ignore
        }
    }

    /** The user stopped the server: then we don't start it when they come back to the app. */
    @Volatile var userStopped = false

    /** The server process is still alive (after stopServer it doesn't exit right away). */
    val serverAlive get() = process != null

    fun requestStop() {
        stopRequested = true
        process?.destroy()
    }

    /** Start the server through a foreground service, otherwise Android kills the process in the background. */
    fun startServer() {
        val s = state.value
        if (!paths.localSupported) return
        if (s is RuntimeState.NotInstalled || s is RuntimeState.Installing || s is RuntimeState.InstallFailed) return
        userStopped = false
        ContextCompat.startForegroundService(app, Intent(app, ServerService::class.java).setAction(ServerService.ACTION_START))
    }

    fun stopServer() {
        userStopped = true
        requestStop()
        app.stopService(Intent(app, ServerService::class.java))
        if (state.value !is RuntimeState.NotInstalled) state.value = RuntimeState.Stopped
        Graph.scope.launch(Dispatchers.IO) { delay(3_000); if (userStopped && process == null) runCatching { killStray() } }
    }

    /** A long-running process inside Ubuntu (the updater's test server); the caller stops it. */
    fun startGuest(argv: List<String>, cwd: String, extraEnv: Map<String, String>, logTo: File): Process {
        val pb = ProcessBuilder(proot.build(argv, cwd, extraEnv)).redirectErrorStream(true).redirectOutput(logTo)
        pb.environment().putAll(proot.env())
        return pb.start()
    }

    /** Run a command inside Ubuntu (installing git and so on). */
    suspend fun runGuest(
        argv: List<String>,
        cwd: String = "/root",
        timeoutSec: Long = 900,
        extraEnv: Map<String, String> = emptyMap(),
        /** false for the Terminal screen: what you type there is yours, not the server's log. */
        log: Boolean = true,
        onLine: (String) -> Unit = {},
    ): Int = withContext(Dispatchers.IO) {
        val pb = ProcessBuilder(proot.build(argv, cwd, extraEnv)).redirectErrorStream(true)
        pb.environment().putAll(proot.env())
        val p = pb.start()
        val rd = launch { runCatching { p.inputStream.bufferedReader().forEachLine { onLine(it); if (log) logLine(it) } } }
        val done = try { runInterruptible { p.waitFor(timeoutSec, TimeUnit.SECONDS) } } finally { if (p.isAlive) p.destroyForcibly() }
        if (!done) { rd.cancel(); return@withContext -1 }
        rd.join()
        p.exitValue()
    }

    /**
     * git, ripgrep and the like: without them the agent in Ubuntu is nearly useless. Compilers (gcc, g++, make,
     * about 250 MB) only when asked. Old uncompressed package lists go first, so the new ones are gzipped.
     */
    suspend fun installDevTools(compilers: Boolean = false, onLine: (String) -> Unit): Int {
        Storage.slimApt(paths)
        val pkgs = if (compilers) "build-essential" else "git ripgrep curl ca-certificates openssh-client unzip less nano python3" // i18n-ignore
        val script = "dpkg --configure -a; rm -rf /var/lib/apt/lists/* && apt-get update && apt-get install -y --no-install-recommends $pkgs; rc=\$?; apt-get clean; exit \$rc"
        return runGuest(listOf("/bin/bash", "-lc", script), onLine = onLine).also {
            Toolbox.forget()
            if (it == 0) { if (compilers) prefs.compilersUpdated = System.currentTimeMillis() else prefs.devToolsUpdated = System.currentTimeMillis() }
        }
    }

    /** Downloads what a kit needs; safe to run again after a cut-off download. */
    suspend fun installKit(k: Kits.Kit, onLine: (String) -> Unit): Int {
        Storage.slimApt(paths)
        Kits.install()
        return runGuest(listOf("/bin/bash", "-lc", "bash ${Kits.DIR}/${k.script}"), timeoutSec = 3600, onLine = onLine).also { Toolbox.forget() }
    }

    fun resetRuntime() {
        Vault.save()
        stopServer()
        paths.rootfs.deleteRecursively()
        paths.downloads.deleteRecursively()
        prefs.runtimeReady = false
        state.value = RuntimeState.NotInstalled
    }
}
