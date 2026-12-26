package app.ocmobile

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import app.ocmobile.ui.components.CodePalette
import app.ocmobile.ui.components.highlight
import app.ocmobile.ui.theme.Looks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The colours of code: the text is never changed, each language is coloured by its own rules, and all of it can be read. */
class HighlightTest {
    private val c = Looks.cloud.dark
    private val p = CodePalette(c)
    /** The colour a word got, or null. */
    private fun of(code: String, lang: String, word: String): Color? {
        val t = highlight(code, lang, c); val at = code.indexOf(word)
        return t.spanStyles.lastOrNull { it.start <= at && it.end >= at + word.length }?.item?.color
    }

    @Test fun neverChangesTheText() {
        val odd = listOf("", "\"", "'", "`", "<", "</", "<a b=\"", "/*", "/* x", "{\"a", "$", "\${", "#", "--", "@", "a:", "+", "<script>let a = 1", "\\", "0x", "é日本 = 1", "<!--")
        for (l in listOf("kotlin", "html", "css", "json", "bash", "yaml", "diff", "sql", "python", "", "nonsense", "tsx")) for (s in odd + odd.joinToString("\n")) assertEquals("$l: $s", s, highlight(s, l, c).text)
    }

    @Test fun wordsOfTheLanguage() {
        assertEquals(p.keyword, of("fun a() = 1", "kotlin", "fun")); assertEquals(p.call, of("list.map(x)", "js", "map"))
        assertEquals(null, of("data = 1", "python", "data")); assertEquals(p.keyword, of("SELECT a FROM b", "sql", "SELECT"))
        assertEquals(p.comment, of("a = 1 # note", "python", "# note")); assertEquals(null, of("a = b // 2", "python", "b"))
        assertEquals(p.number, of("a = b // 2", "python", "2"))
    }

    @Test fun pagesAndStyles() {
        val page = "<p class=\"x\">if</p><script>const a = 1</script>"
        assertEquals(p.keyword, of(page, "html", "p")); assertEquals(p.number, of(page, "html", "class")); assertEquals(p.string, of(page, "html", "\"x\""))
        assertEquals(null, of(page, "html", "if")); assertEquals(p.keyword, of(page, "html", "const"))
        val css = "a:hover { color: #fff; }"
        assertEquals(p.call, of(css, "css", "color")); assertEquals(p.number, of(css, "css", "#fff")); assertEquals(null, of(css, "css", "a"))
        assertEquals(p.call, of("{\"a\": \"b\"}", "json", "\"a\"")); assertEquals(p.string, of("{\"a\": \"b\"}", "json", "\"b\""))
    }

    @Test fun terminal() {
        val s = "sudo apt install -y git && echo \"\$HOME\""
        assertEquals(p.call, of(s, "bash", "apt")); assertEquals(null, of(s, "bash", "install")); assertEquals(p.number, of(s, "bash", "-y")); assertEquals(p.call, of(s, "bash", "echo"))
    }

    @Test fun readable() = listOf(Looks.cloud.dark, Looks.cloud.light).forEach { t ->
        val pal = CodePalette(t)
        mapOf("keyword" to pal.keyword, "string" to pal.string, "number" to pal.number, "call" to pal.call, "type" to pal.type, "comment" to pal.comment).forEach { (n, col) ->
            val (hi, lo) = listOf(col.compositeOver(t.codeBg).luminance(), t.codeBg.luminance()).sortedDescending()
            val r = (hi + 0.05) / (lo + 0.05)
            assertTrue("$n is %.2f:1".format(r), r >= if (n == "comment") 3.6 else 4.5)
        }
    }

    /** A long file is coloured in a moment: it happens while the chat scrolls. */
    @Test fun quick() {
        val big = (1..3000).joinToString("\n") { "    val item$it = price($it, \"text $it\") // note" }
        highlight(big, "kotlin", c); val t = System.nanoTime(); highlight(big, "kotlin", c); highlight(big, "css", c); highlight(big, "bash", c); highlight(big, "html", c)
        assertTrue("took ${(System.nanoTime() - t) / 1_000_000} ms", System.nanoTime() - t < 1_500_000_000)
    }
}
