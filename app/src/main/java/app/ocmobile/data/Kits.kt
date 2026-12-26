package app.ocmobile.data

import app.ocmobile.Graph
import java.io.File

/**
 * Building kits for the agent: small shell scripts that come with the app (assets/kits), and what they download once
 * the user or the agent (after asking) runs them. The android-app and game skills tell the agent how to use them.
 */
object Kits {
    class Kit(val id: String, val title: String, val what: String, val script: String)

    val all = listOf(
        Kit("android", "Android apps", "The agent builds an APK right on the phone. Java and Google's Android API, about 400 MB", "android-setup.sh"),
        Kit("games", "Games", "Phaser and three.js for 2D and 3D games that work offline, 2 MB", "games-setup.sh"),
    )

    /** Where they live in the Ubuntu; the same place under the home folder on a computer. */
    const val DIR = "/root/.cl0udly/kits"

    fun ready(k: Kit) = Graph.paths.host("$DIR/${k.id}/ready").isFile

    /** Puts the scripts of this version in place; what they downloaded and the signing key are not touched. */
    fun install(dir: File = Graph.paths.host(DIR)) {
        runCatching {
            dir.mkdirs()
            val a = Graph.app.assets
            a.list("kits").orEmpty().forEach { n ->
                val bytes = a.open("kits/$n").use { it.readBytes() }
                val f = File(dir, n)
                if (!f.isFile || !f.readBytes().contentEquals(bytes)) f.writeBytes(bytes)
            }
        }
    }
}
