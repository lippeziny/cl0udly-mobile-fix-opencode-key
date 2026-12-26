package app.ocmobile.runtime

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Download with progress and a sha256 check. Writes to .part and renames when done. A connection that drops goes on
 * from the byte it stopped at, a few times by itself and also on the next try: on a weak network the hundred
 * megabytes of Ubuntu and OpenCode started over each time and never arrived.
 */
object Downloader {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** Pause before a retry, times its number. */
    internal var pause = 1_500L

    fun fetch(url: String, dest: File, sha256: String?, onProgress: (done: Long, total: Long) -> Unit) = fetch(url, dest, sha256, 0L, onProgress)

    private fun fetch(url: String, dest: File, sha256: String?, minSpeed: Long, onProgress: (done: Long, total: Long) -> Unit) {
        dest.parentFile?.mkdirs()
        if (dest.exists() && (sha256 == null || sumOf(dest, sha256) == sha256)) {
            onProgress(dest.length(), dest.length()); return
        }
        val part = File(dest.path + ".part")
        // what the piece on the disk was cut from: another version under the same name must not be glued to it
        val from = File(dest.path + ".from")
        if (part.exists() && runCatching { from.readText() }.getOrNull() != url) part.delete()
        from.writeText(url)
        var tries = 0
        while (true) {
            val had = part.length()
            try { pull(url, part, minSpeed, onProgress); break } catch (e: IOException) {
                if (e is Slow) throw e
                if (part.length() > had) tries = 0
                if (++tries > (if (minSpeed > 0) 2 else 4)) throw e
                Thread.sleep(pause * tries)
            }
        }
        val got = if (sha256 != null) sumOf(part, sha256) else null
        if (got != sha256) {
            part.delete()
            error("Checksum mismatch for ${dest.name}: $got")
        }
        dest.delete()
        if (!part.renameTo(dest)) error("Could not rename ${part.name}")
        from.delete()
        onProgress(dest.length(), dest.length())
    }

    /** Where a file can come from; [sum] is a sha256 in hex or npm's "sha512-…". */
    class Source(val url: String, val sum: String?)

    private class Slow : IOException("The download crawls") // i18n-ignore

    /**
     * The first source that works. One that crawls (under [slow] bytes a second) is left for the next, and when
     * all of them crawl the first is taken as it is; what already came stays on the disk for it.
     */
    fun fetchAny(sources: List<Source>, dest: File, onProgress: (done: Long, total: Long) -> Unit) {
        var first: Exception? = null
        for (hurry in listOf(true, false)) for ((i, s) in sources.withIndex()) {
            // each source keeps its own piece: their archives differ byte by byte
            val f = if (i == 0) dest else File(dest.path + ".$i")
            try {
                fetch(s.url, f, s.sum, if (hurry && sources.size > 1) slow else 0L, onProgress)
                if (f != dest) { dest.delete(); if (!f.renameTo(dest)) error("Could not rename ${f.name}") }
                sources.indices.forEach { n -> val o = dest.path + (if (n == 0) "" else ".$n"); File("$o.part").delete(); File("$o.from").delete() }
                return
            } catch (e: Exception) {
                if (Thread.interrupted()) throw e
                if (first == null) first = e
            }
        }
        throw first ?: IOException("Nothing to download") // i18n-ignore
    }

    internal var slow = 40_000L
    internal var slowAfter = 20_000L

    /** One connection: adds to [part] what it doesn't have yet. */
    private fun pull(url: String, part: File, minSpeed: Long, onProgress: (done: Long, total: Long) -> Unit) {
        val have = part.length()
        val req = Request.Builder().url(url).header("User-Agent", "opencode-mobile").apply { if (have > 0) header("Range", "bytes=$have-") }.build() // i18n-ignore
        client.newCall(req).execute().use { r ->
            // nothing left to send: the piece is the whole file already, the checksum tells
            if (r.code == 416 && have > 0 && r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() == have) return
            if (r.code == 416) { part.delete(); throw IOException("Download $url: starting over") } // i18n-ignore
            if (r.code >= 500) throw IOException("Download $url: HTTP ${r.code}")
            if (!r.isSuccessful) error("Download $url: HTTP ${r.code}")
            val start = if (r.code == 206) have else 0L
            val body = r.body
            val total = body.contentLength().let { if (it >= 0) start + it else -1L }
            var done = start
            var last = start
            var mark = System.currentTimeMillis()
            var markDone = start
            FileOutputStream(part, start > 0).buffered(1 shl 16).use { out ->
                val buf = ByteArray(1 shl 16)
                val src = body.byteStream()
                while (true) {
                    val n = src.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (minSpeed > 0) {
                        val ms = System.currentTimeMillis() - mark
                        if (ms > slowAfter) {
                            if ((done - markDone) * 1000 / ms < minSpeed) throw Slow()
                            mark += ms; markDone = done
                        }
                    }
                    if (done - last > 128 * 1024) { last = done; onProgress(done, total) }
                }
            }
        }
    }

    /** The sum of [f] written the way [like] is. */
    private fun sumOf(f: File, like: String): String =
        if (like.startsWith("sha512-")) "sha512-" + java.util.Base64.getEncoder().encodeToString(digest(f, "SHA-512")) else sha256Of(f)

    fun sha256Of(f: File): String = digest(f, "SHA-256").joinToString("") { "%02x".format(it) }

    private fun digest(f: File, algorithm: String): ByteArray {
        val md = MessageDigest.getInstance(algorithm)
        f.inputStream().buffered(1 shl 16).use { i ->
            val buf = ByteArray(1 shl 16)
            while (true) { val n = i.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest()
    }

    fun getText(url: String): String =
        client.newCall(Request.Builder().url(url).header("User-Agent", "opencode-mobile").build()).execute().use {
            if (!it.isSuccessful) error("GET $url: HTTP ${it.code}")
            it.body.string()
        }
}
