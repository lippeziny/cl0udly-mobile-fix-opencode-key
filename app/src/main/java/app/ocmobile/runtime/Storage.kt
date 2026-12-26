package app.ocmobile.runtime

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** What the local Ubuntu takes on the phone, in bytes, split the way a person thinks about it. */
data class StorageUse(val opencode: Long, val previous: Long, val aptCache: Long, val home: Long, val system: Long, val snapshots: Long = 0, val caches: Long = 0) {
    val total get() = opencode + previous + aptCache + home + system + snapshots + caches
    /** What [Storage.clean] can give back without touching chats or files. */
    val freeable get() = previous + aptCache + caches
}

/**
 * One line of the Storage screen: what it is, how much it takes, and whether it can go without losing anything
 * you'd miss. [paths] are the Ubuntu folders it is made of (to clear them); [host] adds folders of the app itself.
 */
data class SpacePart(val key: String, val title: String, val note: String, val bytes: Long, val clearable: Boolean)

/** The whole picture: the parts, biggest first, and the biggest folders among your projects and files. */
data class SpaceMap(val total: Long, val parts: List<SpacePart>, val folders: List<Pair<String, Long>>) {
    val freeable get() = parts.filter { it.clearable }.sumOf { it.bytes }
}

/**
 * Keeps the install small: apt drops downloaded packages and keeps its lists compressed, the previous
 * OpenCode goes after a few days of the new one working, and Server settings shows where the space went.
 */
object Storage {
    /** apt inside Ubuntu: no .deb kept after installing, package lists stay gzipped (about a fifth of the size). */
    const val APT_SLIM = "APT::Keep-Downloaded-Packages \"false\";\n" +
        "Binary::apt::APT::Keep-Downloaded-Packages \"false\";\n" +
        "Acquire::GzipIndexes \"true\";\n" +
        "Acquire::CompressionTypes::Order:: \"gz\";\n" +
        "DPkg::Post-Invoke { \"rm -f /var/cache/apt/archives/*.deb /var/cache/apt/archives/partial/*.deb /var/cache/apt/*.bin || true\"; };\n"

    /** Download caches inside Ubuntu that tools fill again by themselves (not OpenCode's own, its providers live there). */
    val CACHES = listOf("/root/.cache/pip", "/root/.npm/_cacache", "/root/.bun/install/cache", "/root/.cache/node-gyp", "/root/.cache/go-build")

    /** Where OpenCode keeps its per-project snapshots (git copies of the files, for undo). */
    const val SNAPSHOTS = "/root/.local/share/opencode/snapshot"

    /** Writes [APT_SLIM] when it is missing or older; cheap, so it runs on every server start. */
    fun slimApt(paths: RuntimePaths) {
        runCatching {
            val f = paths.host("/etc/apt/apt.conf.d/99cl0udly-slim")
            if (f.isFile && f.readText() == APT_SLIM) return
            f.parentFile?.mkdirs(); f.writeText(APT_SLIM)
        }
    }

    fun measure(paths: RuntimePaths): StorageUse {
        val root = paths.rootfs
        val oc = size(paths.opencodeBin) + size(File(paths.opencodeBin.parentFile, "opencode.next"))
        val prev = size(File(paths.opencodeBin.parentFile, "opencode.prev"))
        val apt = size(paths.host("/var/cache/apt")) + size(paths.host("/var/lib/apt/lists"))
        // OpenCode's copies of the projects for undoing its edits: they grow with every task and can take gigabytes
        val snaps = size(paths.host(SNAPSHOTS))
        // download caches of pip, npm, bun and the app's own (opened files, shared pictures): all come back when needed
        val guestCaches = CACHES.sumOf { size(paths.host(it)) }
        val caches = guestCaches + size(app.ocmobile.Graph.app.cacheDir)
        val home = size(paths.host("/root")) - snaps - guestCaches
        val all = size(root) + size(paths.downloads)
        return StorageUse(oc, prev, apt, home, (all - oc - prev - apt - home - snaps - guestCaches).coerceAtLeast(0), snaps, caches)
    }

    /** Deletes OpenCode's undo history (its project snapshots). The server must be stopped: it writes there. */
    fun clearSnapshots(paths: RuntimePaths) { deleteTree(paths.host(SNAPSHOTS)) }

    /**
     * Deletes the previous OpenCode, apt's downloaded packages and lists (the next install fetches them
     * again), and what an interrupted update left behind. Chats, projects and settings stay.
     */
    fun clean(paths: RuntimePaths) {
        File(paths.opencodeBin.parentFile, "opencode.prev").delete()
        File(paths.opencodeBin.parentFile, "opencode.swap").delete()
        paths.host("/var/cache/apt").listFiles()?.forEach { if (it.isFile) it.delete() }
        paths.host("/var/cache/apt/archives").listFiles()?.forEach { if (it.isFile && it.name.endsWith(".deb")) it.delete() }
        paths.host("/var/cache/apt/archives/partial").listFiles()?.forEach { it.delete() }
        paths.host("/var/lib/apt/lists").listFiles()?.forEach { if (it.isFile && it.name != "lock") it.delete() }
        paths.host("/var/lib/apt/lists/partial").listFiles()?.forEach { it.delete() }
        paths.host("/root/.oc-smoke").deleteRecursively()
        paths.downloads.listFiles()?.forEach { it.deleteRecursively() }
        CACHES.forEach { deleteTree(paths.host(it)) }
        app.ocmobile.Graph.app.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    private const val OC_DATA = "/root/.local/share/opencode"

    /**
     * Everything that grows by itself while the agent builds things: compilers' and package managers' download
     * caches, Gradle and Maven repositories, temp folders. All of it comes back by itself when a build needs it.
     */
    val BUILD_CACHES = CACHES + listOf(
        "/root/.cache", "/root/.gradle/caches", "/root/.gradle/wrapper/dists", "/root/.gradle/daemon", "/root/.m2/repository",
        "/root/.cargo/registry", "/root/.cargo/git", "/root/.npm/_logs", "/root/.pnpm-store", "/root/.local/share/pnpm/store", "/root/.yarn/cache", "/tmp", "/var/tmp",
    )
    /** Inside ~/.cache, OpenCode's own packages (its providers): they stay. */
    private const val OC_CACHE = "/root/.cache/opencode"

    /** What one walk found: bytes by part, and by each of the user's folders. */
    class Tally(val parts: Map<String, Long>, val folders: Map<String, Long>)

    /** Folders whose children are listed one by one among the biggest folders. */
    private val SHELVES = setOf("chats", "projects", "Projects", "code")
    private val NOT_YOURS = setOf(".cache", ".local", ".gradle", ".m2", ".cargo", ".npm", ".bun", ".opencode", ".config", ".cl0udly", "uploads")

    /**
     * One pass over every file under [rootfs]: a folder belongs to the part named for it, or to its parent's. It used
     * to be walked anew for each part, a dozen times over, and with hundreds of thousands of files that took minutes.
     */
    fun tally(rootfs: File, programs: List<File>): Tally {
        val root = rootfs.toPath()
        fun at(p: String) = root.resolve(p.trimStart('/'))
        val chats = at(app.ocmobile.data.CHAT_DIR)
        val home = at("/root")
        val rules = HashMap<Path, String>()
        BUILD_CACHES.forEach { rules[at(it)] = "build" }
        rules[at("/var/cache/apt")] = "build"; rules[at("/var/lib/apt/lists")] = "build"
        rules[home] = "projects"
        rules[at("/root/.opencode")] = "opencode"; rules[at(OC_CACHE)] = "opencode"
        // chats: the old storage/ folder and, since OpenCode 1.x, its database files (opencode.db and its -wal) next to it
        rules[at(OC_DATA)] = "chats"; rules[at("$OC_DATA/bin")] = "opencode"
        rules[at("$OC_DATA/storage/session_diff")] = "diffs"; rules[at(SNAPSHOTS)] = "undo"
        rules[at("$OC_DATA/tool-output")] = "output"; rules[at("$OC_DATA/log")] = "output"
        rules[at(app.ocmobile.data.Attachments.UPLOADS)] = "uploads"
        programs.forEach { rules[it.toPath()] = "opencode" }

        val parts = HashMap<String, Long>(); val folders = HashMap<String, Long>()
        val part = ArrayDeque<String>().apply { add("system") }
        val folder = ArrayDeque<String?>().apply { add(null) }
        fun folderOf(p: Path): String? {
            val up = p.parent ?: return null
            val name = p.fileName.toString()
            if (up == home) return if (name in SHELVES || name in NOT_YOURS) null else "/root/$name"
            return if (up.parent == home && up.fileName.toString() in SHELVES) "/root/${up.fileName}/$name" else null
        }
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, a: BasicFileAttributes): FileVisitResult {
                // each chat keeps what was sent to it in its own uploads folder
                val own = rules[dir] ?: if (dir.fileName.toString() == "uploads" && dir.parent?.parent == chats) "uploads" else null
                part.addLast(own ?: part.last())
                folder.addLast(folder.last() ?: folderOf(dir))
                return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir: Path, e: IOException?): FileVisitResult { part.removeLast(); folder.removeLast(); return FileVisitResult.CONTINUE }
            override fun visitFile(file: Path, a: BasicFileAttributes): FileVisitResult {
                seen++
                if (!a.isRegularFile) return FileVisitResult.CONTINUE
                parts.merge(rules[file] ?: part.last(), a.size(), Long::plus)
                (folder.last() ?: folderOf(file))?.let { folders.merge(it, a.size(), Long::plus) }
                return FileVisitResult.CONTINUE
            }
            override fun visitFileFailed(file: Path, e: IOException) = FileVisitResult.CONTINUE
        })
        return Tally(parts, folders)
    }

    /** The last count, shown at once while a new one runs. */
    @Volatile var last: SpaceMap? = null
        private set

    /** Counts the space part by part for the Storage screen. Looks at every file once; call it off the main thread. */
    fun map(paths: RuntimePaths): SpaceMap {
        val programs = listOf("opencode.next", "opencode.prev").map { File(paths.opencodeBin.parentFile, it) } + paths.opencodeBin
        val t = tally(paths.rootfs, programs)
        val inside = paths.opencodeBin.path.startsWith(paths.rootfs.path)
        val build = (t.parts["build"] ?: 0) + size(paths.downloads) + size(app.ocmobile.Graph.app.cacheDir)
        val opencode = (t.parts["opencode"] ?: 0) + if (inside) 0 else programs.sumOf { size(it) }
        val parts = listOf(
            SpacePart("chats", "Chats", "Messages and the pictures sent in them. Deleting a chat frees its part", t.parts["chats"] ?: 0, false),
            SpacePart("diffs", "Chat change summaries", "The Changes view of each chat. The files themselves stay", t.parts["diffs"] ?: 0, true),
            SpacePart("undo", "Undo history", "Copies of projects before each edit. After clearing, past edits can't be undone", t.parts["undo"] ?: 0, true),
            SpacePart("build", "Build and download caches", "Gradle, npm, pip, apt and temp files. They come back when a build needs them", build, true),
            SpacePart("output", "Tool output and logs", "Long command output the agent saved aside", t.parts["output"] ?: 0, true),
            SpacePart("uploads", "Files you attached", "Copies of files sent to chats. Old chats can't reopen them after", t.parts["uploads"] ?: 0, true),
            SpacePart("projects", "Your projects and files", "Everything the agent made in your home folder", t.parts["projects"] ?: 0, false),
            SpacePart("opencode", "OpenCode", "The program and its provider packages", opencode, false),
            SpacePart("system", "Ubuntu and installed tools", "The system and what was installed into it", t.parts["system"] ?: 0, false),
        ).filter { it.bytes > 0 }.sortedByDescending { it.bytes }
        val folders = t.folders.toList().filter { it.second > 5_000_000 }.sortedByDescending { it.second }.take(10)
        return SpaceMap(parts.sumOf { it.bytes }, parts, folders).also { last = it }
    }

    /** Clears one clearable part of [map]. Undo history needs the server stopped, so the caller handles "undo". */
    fun clear(paths: RuntimePaths, key: String) {
        val hourAgo = System.currentTimeMillis() - 3600_000L
        fun wipe(p: String) {
            paths.host(p).listFiles()?.forEach {
                if (p == "/root/.cache" && it.name == "opencode") return@forEach
                // something running right now (a dev server) may still use its fresh temp files
                if ((p == "/tmp" || p == "/var/tmp") && it.lastModified() > hourAgo) return@forEach
                deleteTree(it)
            }
        }
        when (key) {
            "diffs" -> wipe("$OC_DATA/storage/session_diff")
            "output" -> { wipe("$OC_DATA/tool-output"); paths.host("$OC_DATA/log").listFiles()?.sortedByDescending { it.lastModified() }?.drop(2)?.forEach { it.delete() } }
            "uploads" -> {
                wipe(app.ocmobile.data.Attachments.UPLOADS)
                paths.host(app.ocmobile.data.CHAT_DIR).listFiles()?.filter { it.isDirectory }?.forEach { deleteTree(java.io.File(it, "uploads")) }
            }
            "build" -> { clean(paths); BUILD_CACHES.forEach(::wipe) }
        }
    }

    /**
     * Small cleanup on every server start, so space doesn't pile up unseen: temp files older than three days
     * and saved tool output older than a week. Only top-level entries are looked at, so it costs nothing.
     */
    fun tidy(paths: RuntimePaths) {
        val now = System.currentTimeMillis()
        fun old(dir: String, days: Int) = paths.host(dir).listFiles()?.filter { now - it.lastModified() > days * 86_400_000L && !it.name.startsWith(".X") }?.forEach { deleteTree(it) }
        old("/tmp", 3); old("/var/tmp", 3); old("$OC_DATA/tool-output", 7)
    }

    /**
     * Deletes [f] and everything in it without following links: Kotlin's deleteRecursively walks into a linked
     * folder and empties the folder the link points at, which inside a project can be somewhere else entirely.
     */
    fun deleteTree(f: File) {
        val p = f.toPath()
        if (!Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
        if (!Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) { runCatching { Files.delete(p) }; return }
        runCatching {
            Files.walkFileTree(p, object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, a: BasicFileAttributes): FileVisitResult { runCatching { Files.delete(file) }; return FileVisitResult.CONTINUE }
                override fun visitFileFailed(file: Path, e: IOException): FileVisitResult { runCatching { Files.delete(file) }; return FileVisitResult.CONTINUE }
                override fun postVisitDirectory(dir: Path, e: IOException?): FileVisitResult { runCatching { Files.delete(dir) }; return FileVisitResult.CONTINUE }
            })
        }
    }

    /** Files looked at so far, across every walk: the Storage screen counts them up while it waits. */
    @Volatile var seen = 0L

    /** Bytes under [f] without following links: the rootfs is full of them, and proot's hard links are links too. */
    fun size(f: File): Long {
        if (!f.exists()) return 0
        var n = 0L
        runCatching {
            Files.walkFileTree(f.toPath(), object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, a: BasicFileAttributes): FileVisitResult { if (a.isRegularFile) n += a.size(); seen++; return FileVisitResult.CONTINUE }
                override fun visitFileFailed(file: Path, e: IOException) = FileVisitResult.CONTINUE
            })
        }
        return n
    }
}
