package app.ocmobile

import app.ocmobile.runtime.Storage
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** One walk splits the rootfs into the parts of the Storage screen, each byte counted once. */
class StorageTallyTest {
    @Test fun splitsEveryByteOnce() {
        val root = Files.createTempDirectory("rootfs").toFile()
        try {
            var total = 0L
            fun put(path: String, n: Int): File = File(root, path).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(n)); total += n }
            put("usr/lib/x.so", 10)
            val bin = put("usr/local/bin/opencode", 20)
            put("root/.cache/pip/a", 30); put("root/.cache/opencode/node_modules/b", 40)
            put("root/.local/share/opencode/opencode.db", 50); put("root/.local/share/opencode/snapshot/p/1", 60)
            put("root/.local/share/opencode/storage/session_diff/s", 70); put("root/.local/share/opencode/log/l", 80)
            put("root/chats/ses_1/uploads/photo", 90); put("root/chats/ses_1/outbox/video", 100)
            put("root/outbox/film", 110); put("root/uploads/old", 120); put("tmp/t", 130)
            Files.createSymbolicLink(File(root, "root/link").toPath(), File(root, "root/outbox").toPath())
            val t = Storage.tally(root, listOf(bin))
            assertEquals(mapOf("system" to 10L, "opencode" to 60L, "build" to 160L, "chats" to 50L, "undo" to 60L, "diffs" to 70L, "output" to 80L, "uploads" to 210L, "projects" to 210L), t.parts)
            assertEquals(total, t.parts.values.sum())
            assertEquals(mapOf("/root/chats/ses_1" to 190L, "/root/outbox" to 110L), t.folders)
        } finally { root.deleteRecursively() }
    }
}
