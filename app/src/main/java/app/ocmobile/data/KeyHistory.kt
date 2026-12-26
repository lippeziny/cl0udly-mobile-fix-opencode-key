package app.ocmobile.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.ocmobile.Graph
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Every API key typed into the app, per provider, so a key you lost (replaced, or the provider disconnected) can be
 * looked up again (asked for in the chat). Kept outside the Ubuntu files, where the agent can't read it, and
 * encrypted with a key in the Android Keystore; the screen shows them only after the phone's lock (fingerprint or PIN).
 */
object KeyHistory {
    class Saved(val provider: String, val key: String, val at: Long)

    private const val ALIAS = "cl0udly-key-history"
    private val file get() = File(Graph.app.noBackupFilesDir, "key-history.bin")

    private fun secret(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    private fun read(): JsonObject = runCatching {
        val b = file.readBytes()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, b.copyOfRange(0, 12))) } // i18n-ignore
        Json.parseToJsonElement(String(c.doFinal(b.copyOfRange(12, b.size)))).jsonObject
    }.getOrDefault(JsonObject(emptyMap()))

    private fun write(o: JsonObject) = runCatching {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secret()) } // i18n-ignore
        val out = c.iv + c.doFinal(o.toString().toByteArray())
        val tmp = File(file.path + ".tmp"); tmp.writeBytes(out); tmp.renameTo(file)
    }

    /** A key just set for [provider]: kept once, newest last, at most 10 per provider. */
    @Synchronized fun remember(provider: String, key: String) {
        val k = key.trim()
        if (k.length < 8 || Graph.devices.isRemote) return
        val all = read()
        val list = all[provider]?.jsonArray.orEmpty().filter { it.jsonObject["key"]?.jsonPrimitive?.content != k }
        val next = (list + buildJsonObject { put("key", k); put("at", System.currentTimeMillis()) }).takeLast(10)
        write(JsonObject(all + (provider to JsonArray(next))))
    }

    /** All kept keys, newest first. */
    @Synchronized fun all(): List<Saved> = read().flatMap { (p, v) ->
        (v as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            Saved(p, (o["key"] as? JsonPrimitive)?.content ?: return@mapNotNull null, (o["at"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L)
        }
    }.sortedByDescending { it.at }

    /** "sk-…a1b2": enough to tell keys apart without showing them. */
    fun masked(k: String) = if (k.length <= 10) "•".repeat(k.length) else k.take(4) + "…" + k.takeLast(4)
}
