package app.ocmobile

import app.ocmobile.runtime.Downloader
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest

class DownloaderTest {
    private val data = ByteArray(700_000) { (it * 31 % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    /** Sends [data] from the asked byte and hangs up after [cut] bytes, [drops] times. */
    private fun serve(drops: Int, cut: Int, body: (String, List<String>) -> Unit) {
        val asked = ArrayList<String>(); var left = drops
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/f") { x ->
            val range = x.requestHeaders.getFirst("Range").orEmpty(); asked += range
            val from = range.removePrefix("bytes=").removeSuffix("-").toIntOrNull() ?: 0
            x.responseHeaders.add("Content-Range", if (from >= data.size) "bytes */${data.size}" else "bytes $from-${data.size - 1}/${data.size}")
            if (from >= data.size) { x.sendResponseHeaders(416, -1); x.close(); return@createContext }
            x.sendResponseHeaders(if (from > 0) 206 else 200, (data.size - from).toLong())
            val n = if (left-- > 0) minOf(cut, data.size - from) else data.size - from
            runCatching { x.responseBody.write(data, from, n); x.responseBody.flush() }
            x.close()
        }
        s.start()
        Downloader.pause = 1
        try { body("http://127.0.0.1:${s.address.port}/f", asked) } finally { s.stop(0) }
    }

    private fun target() = File.createTempFile("download", ".bin").apply { delete(); deleteOnExit() }

    @Test fun goesOnFromWhereItStopped() = serve(drops = 3, cut = 200_000) { url, asked ->
        val f = target()
        Downloader.fetch(url, f, sha) { _, _ -> }
        assertArrayEquals(data, f.readBytes())
        assertEquals("", asked.first())
        assertEquals("the last request asks only for the rest", true, asked.last().startsWith("bytes=") && asked.last() != "bytes=0-")
    }

    @Test fun aPieceOfAnotherFileIsNotReused() = serve(drops = 0, cut = 0) { url, asked ->
        val f = target()
        File(f.path + ".part").writeBytes(ByteArray(1000)); File(f.path + ".from").writeText("http://elsewhere/old")
        Downloader.fetch(url, f, sha) { _, _ -> }
        assertArrayEquals(data, f.readBytes())
        assertEquals(listOf(""), asked)
    }

    @Test fun aWholePieceIsTakenAsItIs() = serve(drops = 0, cut = 0) { url, _ ->
        val f = target()
        File(f.path + ".part").writeBytes(data); File(f.path + ".from").writeText(url)
        Downloader.fetch(url, f, sha) { _, _ -> }
        assertArrayEquals(data, f.readBytes())
    }

    @Test fun aClosedSourceGivesWayToTheNext() = serve(drops = 0, cut = 0) { url, _ ->
        val f = target()
        val sum = "sha512-" + java.util.Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-512").digest(data))
        Downloader.fetchAny(listOf(Downloader.Source(url.replace("/f", "/closed"), sha), Downloader.Source("http://127.0.0.1:1/f", sha), Downloader.Source(url, sum)), f) { _, _ -> }
        assertArrayEquals(data, f.readBytes())
        assertEquals("no pieces left", emptyList<String>(), f.parentFile!!.list()!!.filter { it.startsWith(f.name + ".") })
    }

    @Test(expected = Exception::class) fun aWrongFileIsRefusedFromEverySource() = serve(drops = 0, cut = 0) { url, _ ->
        Downloader.fetchAny(listOf(Downloader.Source(url, "00"), Downloader.Source(url, "sha512-AA==")), target()) { _, _ -> }
    }
}
