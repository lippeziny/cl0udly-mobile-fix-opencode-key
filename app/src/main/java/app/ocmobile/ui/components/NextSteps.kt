package app.ocmobile.ui.components

/**
 * What to do next, offered by the cloud after a finished piece of work. The agent ends such a reply with a ```next
 * block, one message of yours per line; the block itself is never shown, its lines are offered one by one in the empty input, by the cloud sitting on it.
 */
object NextSteps {
    const val INSTRUCTION = "After you finish a piece of work (made or changed files, set something up, researched something), end the reply " + // i18n-ignore
        "with a ```next block: one to three lines, each a short message (at most 6 words, in the user's language, written as the user's " + // i18n-ignore
        "own instruction to you, never as a question) for the most useful next step in this very work. The app shows them as buttons and opens files by itself, so don't offer to open anything. Don't mention the block. " + // i18n-ignore
        "Leave it out for small talk, plain answers, questions to the user and unfinished work." // i18n-ignore

    private val block = Regex("\\n*```next[ \\t]*\\n([\\s\\S]*?)(```|\\z)")

    fun of(text: String): List<String> = block.findAll(text).lastOrNull()?.takeIf { it.groupValues[2].isNotEmpty() }?.groupValues?.get(1)?.lines().orEmpty()
        .map { it.trim().removePrefix("- ").removePrefix("* ").replace(Regex("^\\d+[.)] "), "").trim('"', '`', ' ') }
        .filter { it.length in 2..80 }
        // small models offer to open what the app already shows
        .filterNot { l -> listOf("open ", "открой ", "открыть ", "abrir ", "abra ", "buka ", "打开").any { l.startsWith(it, ignoreCase = true) } } // i18n-ignore
       .distinct().take(3)

    /** The reply without the block, for copying, reading aloud and sharing. */
    fun strip(text: String): String = if ("```next" !in text) text else text.replace(block, "").trimEnd() // i18n-ignore
}
