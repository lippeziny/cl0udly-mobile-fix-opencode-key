package app.ocmobile.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import java.util.Calendar

/** What's happening around the mascot: dictation, voice level, a holiday for debugging. */
object MascotSignals {
    var listening by mutableStateOf(false)
    var level by mutableFloatStateOf(0f)
    /** Debug build only: `--es dev_holiday halloween` shows an outfit without waiting for the date. */
    var forced by mutableStateOf<Holiday?>(null)
    /** The agent just finished ([Outcome.ok]) or failed: the mascot on screen reacts once. */
    var outcome by mutableStateOf<Outcome?>(null)
    /** How far the side menu is out, 0..1: the mascot on the home screen looks toward it. */
    var drawer by mutableFloatStateOf(0f)
}

class Outcome(val ok: Boolean, val at: Long = System.currentTimeMillis(), val sessionId: String? = null)

/**
 * A holiday or season: the mascot's outfit and what flies around it.
 * [outfit] is a hat/decoration, [ambient] a particle (f snow, c confetti, b bat, l leaf, h heart),
 * [every] how often it appears, ms.
 */
enum class Holiday(val outfit: List<OutfitBlock>?, val ambient: Char?, val every: Long, val sneezes: Boolean = false) {
    NewYear(PARTY_HAT, 'c', 450),
    Christmas(SANTA_HAT, 'f', 380),
    Winter(null, 'f', 1400),
    Valentine(BOW, 'h', 1600),
    WomensDay(TULIP, null, 0),
    Patrick(TOP_HAT, null, 0),
    AprilFools(null, null, 0),
    Spring(SPROUT, null, 0),
    Summer(SHADES, null, 0),
    Halloween(WITCH_HAT, 'b', 1700),
    Autumn(null, 'l', 1300, sneezes = true);

    companion object {
        fun now(): Holiday? {
            MascotSignals.forced?.let { return it }
            val c = Calendar.getInstance()
            val m = c.get(Calendar.MONTH) + 1
            val d = c.get(Calendar.DAY_OF_MONTH)
            return when {
                (m == 12 && d == 31) || (m == 1 && d <= 2) -> NewYear
                m == 12 -> Christmas
                m == 2 && d == 14 -> Valentine
                m == 1 || m == 2 -> Winter
                m == 3 && d == 8 -> WomensDay
                m == 3 && d == 17 -> Patrick
                m == 4 && d == 1 -> AprilFools
                m in 3..5 -> Spring
                m in 6..8 -> Summer
                m == 10 && d >= 25 -> Halloween
                m in 9..11 -> Autumn
                else -> null
            }
        }

        fun parse(s: String): Holiday? = entries.firstOrNull { it.name.equals(s, true) }

        /** What's worn now: debug first, then the settings choice (auto by date, off for nothing). */
        fun chosen(): Holiday? = MascotSignals.forced ?: when (val o = app.ocmobile.Graph.prefs.mascotOutfit) {
            "auto" -> now()
            "off" -> null
            else -> parse(o)
        }

        /** Outfits to pick by hand: label → the holiday whose outfit and particles are used. */
        val wardrobe = listOf(
            "Party hat" to NewYear, "Santa hat" to Christmas, "Witch hat" to Halloween, "Green top hat" to Patrick,
            "Bow" to Valentine, "Tulip" to WomensDay, "Sprout" to Spring, "Shades" to Summer,
        )
    }
}

// outfits, drawn the way the cloud is: a few big flat blocks in the cloud's own units (748 × 428, its head
// is the top block from x 152 to 635, y 0 down), snapped to whole pixels so no seams show between them,
// and outlined in ink like the cloud on a light background. Hats stand on the head, the bow sits on its
// corner, the shades cover the eyes. Earlier outfits were small pixel pictures: a grid showed through them
// and they sat off the head (reported in the chat).
class OutfitBlock(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val col: Char)
private fun b(x0: Int, y0: Int, x1: Int, y1: Int, col: Char) = OutfitBlock(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat(), col)

private val PARTY_HAT = listOf(
    b(300, -38, 490, 0, 'l'), b(320, -76, 470, -38, 'p'), b(340, -114, 450, -76, 'l'),
    b(360, -152, 430, -114, 'p'), b(378, -190, 412, -152, 'l'), b(370, -232, 420, -190, 'y'),
)
private val SANTA_HAT = listOf(
    b(300, -76, 490, -34, 'r'), b(322, -114, 476, -76, 'r'), b(350, -152, 462, -114, 'r'), b(392, -186, 484, -152, 'r'),
    b(276, -40, 514, 0, 'w'), b(470, -232, 524, -178, 'w'),
)
private val WITCH_HAT = listOf(
    b(228, -32, 562, 0, 'd'), b(326, -70, 466, -32, 'l'), b(336, -110, 456, -70, 'd'), b(356, -150, 440, -110, 'd'),
    b(376, -188, 430, -150, 'd'), b(404, -222, 458, -188, 'd'), b(440, -246, 492, -216, 'd'),
)
private val TOP_HAT = listOf(
    b(286, -32, 504, 0, 'g'), b(320, -72, 470, -32, 'k'), b(376, -66, 414, -38, 'y'), b(320, -196, 470, -72, 'g'),
)
private val BOW = listOf(
    b(474, -46, 532, 26, 'p'), b(612, -46, 670, 26, 'p'), b(532, -28, 612, 8, 'p'), b(552, -34, 592, 14, 'r'),
)
private val TULIP = listOf(
    b(385, -118, 405, 0, 'g'), b(405, -74, 447, -48, 'g'),
    b(350, -196, 440, -118, 'p'), b(350, -230, 380, -196, 'p'), b(410, -230, 440, -196, 'p'), b(380, -212, 410, -196, 'p'),
)
private val SPROUT = listOf(
    b(384, -96, 406, 0, 'g'), b(330, -134, 384, -96, 'g'), b(406, -150, 462, -110, 'g'), b(406, -110, 430, -96, 'g'),
)
private val SHADES = listOf(
    // 'e' paints the face back over the eyes first (wherever they glance): only the lenses show
    b(196, 56, 360, 384, 'e'), b(382, 56, 546, 384, 'e'),
    b(204, 146, 352, 252, 'k'), b(392, 146, 540, 252, 'k'), b(352, 164, 392, 190, 'k'),
    b(176, 164, 204, 186, 'k'), b(540, 164, 568, 186, 'k'), b(224, 164, 262, 186, 'w'), b(412, 164, 450, 186, 'w'),
)

// toned to the cloud's own lilac and grey, so they look like part of it, not stickers
private val OUTFIT_COLORS = mapOf(
    'r' to Color(0xFFD9666A), 'w' to Color(0xFFF4F4F6), 'l' to Color(0xFF9F9DF2), 'p' to Color(0xFFEFA3BE),
    'y' to Color(0xFFF2C94C), 'd' to Color(0xFF3A3150), 'g' to Color(0xFF6FB27A), 'k' to Color(0xFF18181A),
)

/** Draws an outfit over a cloud drawn [w] wide at [x], [y] (as drawIconCloud); [outline] as the cloud's. */
internal fun DrawScope.drawOutfit(h: Holiday, x: Float, y: Float, w: Float, outline: Color?, face: Color = Color.White) {
    val pic = h.outfit ?: return
    val k = w / 748f
    val x0r = kotlin.math.round(x); val y0r = kotlin.math.round(y)
    fun sx(v: Float) = x0r + kotlin.math.round(v * k)
    fun sy(v: Float) = y0r + kotlin.math.round(v * k)
    fun rect(bl: OutfitBlock, o: Float, col: Color) =
        drawRect(col, Offset(sx(bl.x0 - o), sy(bl.y0 - o)), Size(sx(bl.x1 + o) - sx(bl.x0 - o), sy(bl.y1 + o) - sy(bl.y0 - o)))
    // the outline first under every block, so touching blocks share one outline
    if (outline != null) pic.forEach { if (it.col != 'e') rect(it, 22f, outline) }
    pic.forEach { bl -> (if (bl.col == 'e') face else OUTFIT_COLORS[bl.col])?.let { rect(bl, 0f, it) } }
}

/** What the mascot says in its room. */
object CloudTalk {
    val hello = listOf("Oh, hi!", "You came to visit!", "Hey, friend.", "I was just floating around.", "Welcome to my room.")
    val tap = listOf("Boop.", "Hehe.", "That tickles!", "Hi again!", "Yes?", "I'm a cloud, not a button!", "Again!", "*bounces*", "Poke detected.", "Careful, I might rain.")
    val pet = listOf("Purrr…", "That's nice.", "More, please.", "I like you.", "Best human ever.", "*happy cloud noises*", "Softest pets.")
    val sleep = listOf("Zzz…", "Five more minutes…", "Dreaming of blue skies…")
    val wake = listOf("I'm up! I'm up!", "Was I snoring?", "Huh? What did I miss?")
    val angry = listOf("Hey! Stop it!", "Grr.", "I'm a storm cloud now.", "Rude.")
    val dizzy = listOf("Whoa… the sky is spinning.", "Not the shaking!", "I feel like a tornado.")
    val idle = listOf(
        "Your task is still running. Wanna play?", "Did you know clouds weigh about 500 tonnes?", "I'd make it rain, but your phone is not waterproof.",
        "I'm 0% water, 100% pixels.", "Ping-pong? I'm undefeated. Mostly.", "Do you think the code is happy?", "I counted the stars. There are many.",
    )
    val won = listOf("Ha! My point.", "Too slow!", "Cloud wins!", "Gotcha.")
    val lost = listOf("Lucky shot.", "Okay, okay, you got me.", "Rematch!", "I let you win.")
    fun of(event: String): String? = when (event) {
        "tap" -> tap; "pet" -> pet; "sleep" -> sleep; "wake" -> wake; "angry" -> angry; "dizzy" -> dizzy
        else -> null
    }?.random()

    fun currentHour(): Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
}
