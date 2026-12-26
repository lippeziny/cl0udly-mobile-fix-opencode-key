package app.ocmobile.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import app.ocmobile.ui.theme.OcColors

/*
 * Colours for code, the same on the phone and on the computer. Four calm hues and grey comments, dark enough on
 * paper and light enough on ink to read; each family of languages has its own rules, since "class" is a word of
 * the language in Kotlin and an attribute in HTML. Not a parser: good enough to read by, quick enough to run live.
 */

internal class CodePalette(c: OcColors) {
    private fun of(dark: Long, light: Long) = Color(if (isDark) dark else light)
    private val isDark = c.isDark
    /** Words of the language, tags. */
    val keyword = of(0xFF7FA8F5, 0xFF2F64CC)
    val string = of(0xFF9CC9A3, 0xFF2F7A4D)
    /** Numbers, colours, attributes, flags. */
    val number = of(0xFFE3B072, 0xFF9A5B12)
    /** What is called or set: functions, commands, CSS properties, JSON keys. */
    val call = of(0xFFE2CFA9, 0xFF7A5316)
    /** Types, variables of a shell, CSS classes. */
    val type = of(0xFFB9A8EE, 0xFF6A4FB8)
    val comment = c.textDim.copy(alpha = 0.85f)
    val added = c.ok
    val removed = c.danger
}

private fun words(s: String) = s.split(' ').toSet()

private val C_LIKE = words("if else for while do return break continue switch case default try catch finally throw class interface enum struct new this super import package true false null void static public private protected final const extends implements abstract int long float double boolean bool char byte short unsigned sizeof typedef namespace using template virtual override string var async await foreach in is as out ref readonly delegate event operator") // i18n-ignore
private val JS = words("if else for while do return break continue switch case default try catch finally throw class new this super import from export as in of true false null undefined void const let var function async await yield typeof instanceof extends implements static public private protected readonly interface type enum declare namespace delete get set keyof") // i18n-ignore
private val KOTLIN = words("if else for while do return break continue when try catch finally throw class interface object enum data sealed new this super import package true false null fun val var as is in out by override open internal private public protected companion lateinit final abstract suspend inline operator infix const constructor init where typealias reified vararg it") // i18n-ignore
private val SWIFT = words("if else for while repeat return break continue switch case default do try catch throw throws guard defer class struct enum protocol extension self super import true false nil func let var init deinit in is as where static private public internal fileprivate override final lazy weak async await some any mutating") // i18n-ignore
private val PYTHON = words("if elif else for while return break continue try except finally raise class def lambda pass with as import from global nonlocal and or not in is None True False yield async await assert del match case self") // i18n-ignore
private val RUBY = words("if elsif else unless while until for in do end return break next redo retry begin rescue ensure raise class module def self super nil true false and or not then yield require attr_accessor attr_reader lambda proc puts") // i18n-ignore
private val RUST = words("if else for while loop return break continue match fn let mut const static struct enum trait impl pub use mod crate self Self super as in ref move where type unsafe async await dyn true false") // i18n-ignore
private val GO = words("if else for range return break continue switch case default func var const type struct interface map chan go defer select package import fallthrough goto nil true false") // i18n-ignore
private val SHELL = words("if then elif else fi for while until do done case esac in function return exit local export readonly unset set source") // i18n-ignore
private val SQL = words("select from where insert into values update set delete create table drop alter add column primary key foreign references index unique not null and or in is like between join left right inner outer full on as group by order having limit offset distinct union all case when then else end default exists count sum avg min max cascade if begin commit rollback view with returning") // i18n-ignore
private val LUA = words("if then elseif else end for while repeat until do return break function local nil true false and or not in") // i18n-ignore
private val DART = C_LIKE + words("late required dynamic factory mixin with show hide yield get set export library part on Function") // i18n-ignore
private val PHP = C_LIKE + words("function echo array use foreach as fn match trait require include isset unset global self parent mixed elseif") // i18n-ignore
private val GDSCRIPT = words("if elif else for while match break continue pass return class class_name extends is in as self signal func static const enum var onready export await true false null and or not preload void") // i18n-ignore

private class Lang(val words: Set<String>, val hash: Boolean = false, val dash: Boolean = false, val slashes: Boolean = true, val anyCase: Boolean = false, val tags: Boolean = false)

private fun langOf(l: String): Lang = when (l) {
    "js", "mjs", "cjs", "jsx", "javascript", "ts", "tsx", "mts", "typescript" -> Lang(JS, tags = true)
    "kt", "kts", "kotlin", "gradle", "groovy" -> Lang(KOTLIN)
    "swift" -> Lang(SWIFT)
    "py", "python", "python3" -> Lang(PYTHON, hash = true, slashes = false)
    "rb", "ruby" -> Lang(RUBY, hash = true, slashes = false)
    "rs", "rust" -> Lang(RUST)
    "go", "golang" -> Lang(GO)
    "sql", "sqlite", "postgres", "postgresql", "mysql" -> Lang(SQL, dash = true, slashes = false, anyCase = true)
    "lua" -> Lang(LUA, dash = true, slashes = false)
    "dart" -> Lang(DART)
    "php" -> Lang(PHP, hash = true)
    "gd", "gdscript" -> Lang(GDSCRIPT, hash = true, slashes = false)
    "r", "perl", "pl", "nix", "cmake", "elixir", "ex" -> Lang(PYTHON + SHELL, hash = true, slashes = false)
    else -> Lang(C_LIKE + JS + KOTLIN - "it" - "type" - "data" - "object" - "open" - "get" - "set" - "of" - "string") // i18n-ignore
}

private val PLAIN = setOf("text", "txt", "output", "log", "error", "plain", "plaintext", "csv")
private val MARKUP = setOf("html", "htm", "xml", "svg", "vue", "svelte", "xhtml", "plist")
private val STYLES = setOf("css", "scss", "less", "sass")
private val TERMINAL = setOf("sh", "bash", "shell", "zsh", "fish", "console", "terminal", "powershell", "ps1", "bat")
private val KEYED = setOf("yaml", "yml", "toml", "ini", "conf", "env", "properties", "dockerfile", "makefile", "desktop")

/**
 * [code] with its colours; a language it doesn't know gets the common words, plain text and logs stay plain.
 * Colours are never worth a crash: whatever goes wrong with them, the code itself is shown.
 */
fun highlight(code: String, lang: String, c: OcColors): AnnotatedString =
    runCatching { colored(code, lang, c) }.getOrElse { AnnotatedString(code) }

private fun colored(code: String, lang: String, c: OcColors): AnnotatedString {
    val l = lang.lowercase()
    if (l in PLAIN) return AnnotatedString(code)
    val p = CodePalette(c)
    val out = AnnotatedString.Builder(code)
    val paint: (Int, Int, Color) -> Unit = { a, b, col -> if (b > a) out.addStyle(if (col == p.comment) SpanStyle(color = col, fontStyle = FontStyle.Italic) else SpanStyle(color = col), a, b) }
    when (l) {
        in MARKUP -> markup(code, p, paint)
        in STYLES -> styles(code, 0, code.length, p, paint)
        in TERMINAL -> terminal(code, p, paint)
        in KEYED -> keyed(code, p, paint)
        "json", "jsonc", "json5" -> json(code, p, paint)
        "diff", "patch" -> diff(code, p, paint)
        else -> code(code, 0, code.length, langOf(l), p, paint)
    }
    return out.toAnnotatedString()
}

private const val STR = """"(?:\\.|[^"\\\n])*+"?|'(?:\\.|[^'\\\n])*+'?"""
private const val NUM = """\b0x[0-9a-fA-F]+\b|\b\d[\d_]*(?:\.\d+)?(?:[eE][+-]?\d+)?[a-zA-Z%]{0,3}\b"""

private val CODE_TOKENS by lazy { Regex(
    "(//[^\\n]*|/\\*[\\s\\S]*?(?:\\*/|$))|(#[^\\n]*)|(--[^\\n]*)" +
        "|(\"\"\"[\\s\\S]*?(?:\"\"\"|$)|'''[\\s\\S]*?(?:'''|$)|$STR|`(?:\\\\.|[^`\\\\])*`?)" +
        "|($NUM)|(@[A-Za-z_][\\w.]*)|([\\p{L}_$][\\p{L}\\p{N}_$]*)",
) }

private fun code(s: String, from: Int, to: Int, lang: Lang, p: CodePalette, paint: (Int, Int, Color) -> Unit) {
    var at = from
    while (at < to) {
        val m = CODE_TOKENS.find(s, at)?.takeIf { it.range.first < to } ?: return
        val a = m.range.first; val b = minOf(m.range.last + 1, to)
        at = maxOf(b, a + 1)
        val g = m.groups
        when {
            // a sign that is no comment in this language: only the sign is skipped, what follows it is code
            g[1] != null -> if (lang.slashes || s.startsWith("/*", a)) paint(a, b, p.comment) else at = a + 2
            g[2] != null -> if (lang.hash) paint(a, b, p.comment) else at = a + 1
            g[3] != null -> if (lang.dash) paint(a, b, p.comment) else at = a + 2
            g[4] != null -> paint(a, b, p.string)
            g[5] != null -> paint(a, b, p.number)
            g[6] != null -> paint(a, b, p.type)
            else -> {
                val w = m.value
                val before = s.getOrNull(a - 1)
                val next = s.getOrNull(b)
                when {
                    // <Card title=…> in JSX: a tag, unlike List<String>
                    lang.tags && (before == '<' && s.getOrNull(a - 2).let { it == null || it.isWhitespace() || it in "(>?:&|{" } || before == '/' && s.getOrNull(a - 2) == '<') -> paint(a, b, p.keyword)
                    before == '.' -> if (next == '(') paint(a, b, p.call)
                    (if (lang.anyCase) w.lowercase() else w) in lang.words -> paint(a, b, p.keyword)
                    next == '(' -> paint(a, b, p.call)
                    w.length > 1 && w[0].isUpperCase() && w.any { it.isLowerCase() } -> paint(a, b, p.type)
                }
            }
        }
    }
}

private val TAG by lazy { Regex("<!--[\\s\\S]*?(?:-->|$)|<[!?][^>]*>?|</?([A-Za-z][\\w:.-]*)") }
private val ATTR by lazy { Regex("($STR)|([@:#\\w][\\w:@.-]*)(?=\\s*=)|(/?>)") }

private fun markup(s: String, p: CodePalette, paint: (Int, Int, Color) -> Unit) {
    var at = 0
    while (at < s.length) {
        val m = TAG.find(s, at) ?: return
        at = m.range.last + 1
        val name = m.groupValues[1]
        if (name.isEmpty()) { paint(m.range.first, at, p.comment); continue }
        paint(m.range.first + if (s.startsWith("</", m.range.first)) 2 else 1, at, p.keyword)
        while (at < s.length) {
            val a = ATTR.find(s, at) ?: run { at = s.length; null } ?: break
            at = a.range.last + 1
            if (a.groups[3] != null) break
            paint(a.range.first, at, if (a.groups[1] != null) p.string else p.number)
        }
        // a script and a style inside the page keep their own colours
        val low = name.lowercase()
        if ((low == "script" || low == "style") && !s.startsWith("</", m.range.first) && s.getOrNull(at - 2) != '/') {
            val end = s.indexOf("</$low", at, ignoreCase = true).let { if (it < 0) s.length else it }
            if (low == "script") code(s, at, end, Lang(JS, tags = true), p, paint) else styles(s, at, end, p, paint)
            at = end
        }
    }
}

private val STYLE_TOKENS by lazy { Regex(
    "(/\\*[\\s\\S]*?(?:\\*/|$)|//[^\\n]*)|($STR)|(@[\\w-]+)|(#[0-9a-fA-F]{3,8}\\b(?!\\s*[{,.:])|-?\\b\\d*\\.?\\d+(?:[a-z]+|%)?)|(--[\\w-]+|\\$[\\w-]+)" +
        "|([\\w-]+)(?=\\s*:[^{};]*(?:[;}]|$))|([\\w-]+)(?=\\()|([.#][A-Za-z_][\\w-]*)|[\\w-]+",
) }

private fun styles(s: String, from: Int, to: Int, p: CodePalette, paint: (Int, Int, Color) -> Unit) {
    var at = from
    while (at < to) {
        val m = STYLE_TOKENS.find(s, at)?.takeIf { it.range.first < to } ?: return
        at = m.range.last + 1
        val g = m.groups
        val col = when {
            g[1] != null -> p.comment; g[2] != null -> p.string; g[3] != null -> p.keyword; g[4] != null -> p.number
            g[5] != null -> p.type; g[6] != null || g[7] != null -> p.call; g[8] != null -> p.type
            else -> null
        }
        if (col != null) paint(m.range.first, minOf(at, to), col)
    }
}

private val JSON_TOKENS by lazy { Regex("(//[^\\n]*|/\\*[\\s\\S]*?\\*/)|(\"(?:\\\\.|[^\"\\\\\\n])*\"?)(\\s*:)?|($NUM)|\\b(true|false|null)\\b") }

private fun json(s: String, p: CodePalette, paint: (Int, Int, Color) -> Unit) = JSON_TOKENS.findAll(s).forEach { m ->
    val g = m.groups
    when {
        g[1] != null -> paint(m.range.first, m.range.last + 1, p.comment)
        g[2] != null -> paint(g[2]!!.range.first, g[2]!!.range.last + 1, if (g[3] != null) p.call else p.string)
        g[4] != null -> paint(m.range.first, m.range.last + 1, p.number)
        else -> paint(m.range.first, m.range.last + 1, p.keyword)
    }
}

private val SHELL_TOKENS by lazy { Regex("($STR)|((?<=^|\\s)#[^\\n]*)|(\\$\\{[^}\\n]*\\}?|\\$[\\w@#?*!-]+)|((?<=\\s)--?[A-Za-z][\\w-]*)|([^\\s|&;<>()\"'$`=]+)(=)?|([|&;(]+|\\n|\\\\\\n)", RegexOption.MULTILINE) }

/** The command of each line and pipe stands out, then its flags, variables and texts. */
private fun terminal(s: String, p: CodePalette, paint: (Int, Int, Color) -> Unit) {
    var first = true; var value = -1 // where the value of NAME=value starts: it is no command
    SHELL_TOKENS.findAll(s).forEach { m ->
        val g = m.groups; val a = m.range.first; val b = m.range.last + 1
        when {
            g[1] != null -> { paint(a, b, p.string); first = false }
            g[2] != null -> paint(a, b, p.comment)
            g[3] != null -> { paint(a, b, p.type); first = false }
            g[4] != null -> paint(a, b, p.number)
            g[5] != null -> {
                val w = g[5]!!.value
                when {
                    w == "$" || w == ">" || w == "%" -> {}                      // the prompt itself
                    g[6] != null -> { paint(a, b - 1, p.type); value = b }       // NAME=value
                    a == value -> {}
                    w in SHELL -> paint(a, b, p.keyword)
                    first -> { paint(a, b, p.call); if (w != "sudo" && w != "env") first = false }
                }
            }
            m.value != "\\\n" -> first = true
        }
    }
}

private val KEYED_TOKENS by lazy { Regex("((?:^|(?<=\\s))[#;][^\\n]*)|(^\\s*\\[[^\\]\\n]*\\])|(^\\s*(?:- )?[\\w./\"'-]+)(?=\\s*[:=])|($STR)|($NUM)|\\b(true|false|null|yes|no)\\b|(^[A-Z]{2,}(?= ))", RegexOption.MULTILINE) }

private fun keyed(s: String, p: CodePalette, paint: (Int, Int, Color) -> Unit) = KEYED_TOKENS.findAll(s).forEach { m ->
    val g = m.groups
    paint(m.range.first, m.range.last + 1, when {
        g[1] != null -> p.comment; g[2] != null -> p.type; g[3] != null -> p.call; g[4] != null -> p.string; g[5] != null -> p.number; else -> p.keyword
    })
}

private fun diff(s: String, p: CodePalette, paint: (Int, Int, Color) -> Unit) {
    var at = 0
    s.split('\n').forEach { line ->
        val col = when {
            line.startsWith("+++") || line.startsWith("---") || line.startsWith("@@") || line.startsWith("diff ") -> p.type
            line.startsWith("+") -> p.added
            line.startsWith("-") -> p.removed
            else -> null
        }
        if (col != null) paint(at, at + line.length, col)
        at += line.length + 1
    }
}

private val NAMES = mapOf(
    "kt" to "Kotlin", "kts" to "Kotlin", "kotlin" to "Kotlin", "js" to "JavaScript", "javascript" to "JavaScript", "mjs" to "JavaScript", "jsx" to "JSX", "ts" to "TypeScript", // i18n-ignore
    "typescript" to "TypeScript", "tsx" to "TSX", "py" to "Python", "python" to "Python", "rb" to "Ruby", "ruby" to "Ruby", "rs" to "Rust", "rust" to "Rust", "go" to "Go", "golang" to "Go", // i18n-ignore
    "java" to "Java", "swift" to "Swift", "c" to "C", "cpp" to "C++", "c++" to "C++", "cs" to "C#", "csharp" to "C#", "php" to "PHP", "dart" to "Dart", "sql" to "SQL", "lua" to "Lua", // i18n-ignore
    "html" to "HTML", "htm" to "HTML", "css" to "CSS", "scss" to "SCSS", "xml" to "XML", "svg" to "SVG", "json" to "JSON", "jsonc" to "JSON", "yaml" to "YAML", "yml" to "YAML", "toml" to "TOML", // i18n-ignore
    "sh" to "Shell", "bash" to "Bash", "shell" to "Shell", "zsh" to "Zsh", "console" to "Terminal", "powershell" to "PowerShell", "diff" to "Diff", "md" to "Markdown", "markdown" to "Markdown", // i18n-ignore
    "vue" to "Vue", "svelte" to "Svelte", "gd" to "GDScript", "gdscript" to "GDScript", "dockerfile" to "Dockerfile", "ini" to "INI", // i18n-ignore
)

/** "kt" is Kotlin on the block's header; a name it doesn't know stays as the model wrote it. */
fun languageName(lang: String): String = NAMES[lang.lowercase()] ?: lang
