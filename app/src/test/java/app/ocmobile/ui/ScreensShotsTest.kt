package app.ocmobile.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import app.ocmobile.Graph
import app.ocmobile.api.EventHub
import app.ocmobile.api.MessageInfo
import app.ocmobile.api.OcJson
import app.ocmobile.api.OpenCodeApi
import app.ocmobile.api.Part
import app.ocmobile.api.Session
import app.ocmobile.api.TimeInfo
import app.ocmobile.data.Catalog
import app.ocmobile.data.ChatHub
import app.ocmobile.data.ChatMessage
import app.ocmobile.data.Devices
import app.ocmobile.data.I18n
import app.ocmobile.data.Prefs
import app.ocmobile.data.ScheduledTask
import app.ocmobile.data.Scheduler
import app.ocmobile.data.UsageTracker
import app.ocmobile.runtime.RuntimeController
import app.ocmobile.runtime.RuntimePaths
import app.ocmobile.runtime.RuntimeState
import app.ocmobile.ui.components.ChoiceRow
import app.ocmobile.ui.components.DrawnCheck
import app.ocmobile.ui.components.OcDialog
import app.ocmobile.ui.components.OcSwitch
import app.ocmobile.ui.components.OcTextField
import app.ocmobile.ui.components.Segmented
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.screens.AboutScreen
import app.ocmobile.ui.screens.ChatScreen
import app.ocmobile.ui.screens.FindBar
import app.ocmobile.ui.screens.HomeScreen
import app.ocmobile.ui.screens.ScheduledScreen
import app.ocmobile.ui.screens.SettingsScreen
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.OcTheme
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject
import org.junit.After
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Whole screens as pictures, in Russian, dark and light, to look at without a phone. They go to app/build/shots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "ru-w411dp-h891dp-xxhdpi")
class ScreensShotsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** The language and the tasks are the whole app's, and other tests run in the same process. */
    @After fun back() { I18n.lang = "system"; Scheduler.tasks.value = emptyList() }

    private fun wire(mode: String) {
        val a = compose.activity.application
        Graph.app = a
        a.applicationInfo.nativeLibraryDir = a.filesDir.absolutePath
        Graph.prefs = Prefs(a).apply { colorMode = mode; modelId = "deepseek-v4.1-flash"; providerId = "opencode"; opencodeVersion = "1.19.6"; language = "ru" }
        I18n.lang = "ru"
        Graph.paths = RuntimePaths(a)
        Graph.devices = Devices(Graph.prefs)
        Graph.api = OpenCodeApi(Graph.prefs)
        Graph.runtime = RuntimeController(a, Graph.paths, Graph.prefs, Graph.api).apply { state.value = RuntimeState.Starting }
        Graph.events = EventHub(Graph.api, Graph.runtime)
        Graph.chats = ChatHub(Graph.api, Graph.events, Graph.prefs)
        Graph.catalog = Catalog(Graph.api, Graph.prefs, Graph.events)
        Graph.usage = UsageTracker(a, Graph.api, Graph.prefs, Graph.events)
    }

    private fun save(name: String) {
        val dir = File("build/shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shot(name: String, mode: String = "dark", before: () -> Unit = {}, then: () -> Unit = {}, content: @Composable () -> Unit) {
        wire(mode); before()
        compose.mainClock.autoAdvance = false
        compose.setContent { OcTheme { Box(Modifier.fillMaxSize().background(Oc.c.bg)) { content() } } }
        compose.mainClock.advanceTimeBy(2_500)
        then()
        save(name)
    }

    @Test fun aboutDark() = shot("about-dark") { AboutScreen(Nav()) }
    @Test fun aboutLight() = shot("about-light", "light") { AboutScreen(Nav()) }
    @Test @Config(qualifiers = "ru-w411dp-h1400dp-xxhdpi")
    fun aboutWhole() = shot("about-light-whole", "light") { AboutScreen(Nav()) }

    @Test fun settingsDark() = shot("settings-dark") { SettingsScreen(Nav(), {}) }
    @Test fun settingsLight() = shot("settings-light", "light") { SettingsScreen(Nav(), {}) }
    @Test fun homeDark() = shot("home-dark") { HomeScreen(Nav(), {}) }
    @Test fun homeLight() = shot("home-light", "light") { HomeScreen(Nav(), {}) }

    private fun tasks() { Scheduler.tasks.value = listOf(
        ScheduledTask("a", "Сводка по проекту", "p", "/", 9, 0, "weekly", day = 2), ScheduledTask("b", "Проверить сборку", "p", "/", 21, 30, "daily", enabled = false),
    ) }
    @Test fun scheduledLight() = shot("scheduled-light", "light", ::tasks) { ScheduledScreen(Nav(), {}) }
    @Test fun scheduledDark() = shot("scheduled-dark", before = ::tasks) { ScheduledScreen(Nav(), {}) }

    private fun chat() {
        val s = Session(id = "ses_1", title = "Сайт для кофейни", directory = "/root/chats", time = TimeInfo(created = 1_766_000_000_000, updated = 1_766_000_000_000))
        val f = ChatHub::class.java.getDeclaredField("all").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") (f.get(Graph.chats) as MutableStateFlow<Map<String, Session>>).value = mapOf("ses_1" to s)
        Graph.chats.sessions.value = listOf(s)
        val c = Graph.chats.chat("ses_1")
        fun add(id: String, role: String, vararg parts: String) = c.messages.add(ChatMessage(id, MessageInfo(id = id, sessionID = "ses_1", role = role, modelID = "deepseek-v4.1-flash", time = TimeInfo(created = 1_766_000_000_000, completed = 1_766_000_060_000))).also { m ->
            parts.forEach { m.parts.add(Part(OcJson.parseToJsonElement(it) as JsonObject)) }
        })
        add("msg_1", "user", """{"id":"p1","type":"text","text":"Сделай страницу меню с ценами"}""")
        add("msg_2", "assistant", """{"id":"p2","type":"text","text":"Готово. Меню лежит в `menu.html`, цены берутся из `prices.json`.\n\n- Кофе и чай стоят отдельными блоками\n- На телефоне карточки идут в одну колонку\n\nПоменять валюту можно в одной строке."}""")
        add("msg_3", "user", """{"id":"p3","type":"text","text":"А тёмная тема есть?"}""")
        add("msg_4", "assistant", """{"id":"p4","type":"text","text":"Да, страница сама берёт тему телефона. Меню проверил в обеих."}""")
        c.loading = false
    }
    @Test fun chatDark() = shot("chat-dark", before = ::chat) { ChatScreen("ses_1", Nav(), {}) }
    @Test fun chatLight() = shot("chat-light", "light", ::chat) { ChatScreen("ses_1", Nav(), {}) }

    /** The agent changed and showed settings: rows with live switches in the reply. */
    private fun appRows() {
        chat()
        val c = Graph.chats.chat("ses_1"); c.messages.clear()
        fun part(id: String, tool: String, input: String, out: String, status: String = "completed") = Part(OcJson.parseToJsonElement(
            """{"id":"$id","type":"tool","tool":"phone_$tool","callID":"$id","state":{"status":"$status","input":$input,"output":"$out","time":{"start":1,"end":2}}}""") as JsonObject)
        fun msg(id: String, role: String, vararg parts: Part) = c.messages.add(ChatMessage(id, MessageInfo(id = id, sessionID = "ses_1", role = role, modelID = "deepseek-v4.1-flash", time = TimeInfo(created = 1_766_000_000_000, completed = 1_766_000_060_000))).also { m -> m.parts.addAll(parts) })
        fun text(id: String, t: String) = Part(OcJson.parseToJsonElement("""{"id":"$id","type":"text","text":"$t"}""") as JsonObject)
        Graph.prefs.textSize = "large"; Graph.prefs.amoled = true
        msg("m1", "user", text("a1", "Сделай текст крупнее и чёрный фон, и где менять разрешения?"))
        msg("m2", "assistant", part("t0", "app_settings", "{}", "list"),
            part("t1", "app_change", """{"setting":"text_size","value":"large"}""", "Done: Medium is now Large."),
            part("t2", "app_change", """{"setting":"amoled","value":"on"}""", "Done: Off is now On."),
            part("t3", "app_show", """{"what":"permissions"}""", "Shown as a row"),
            part("t4", "app_show", """{"what":"Storage"}""", "Shown as a row"),
            part("t5", "app_change", """{"setting":"undo_history","value":"off"}""", "The user didn't agree, the setting stays as it was."),
            text("a2", "Готово, текст крупнее, фон чёрный. Разрешения меняются прямо здесь."))
    }
    @Test fun appRowsDark() = shot("app-rows-dark", before = ::appRows) { ChatScreen("ses_1", Nav(), {}) }
    @Test fun appRowsLight() = shot("app-rows-light", "light", ::appRows) { ChatScreen("ses_1", Nav(), {}) }

    /** A long reply with everything in it: headings, lists, a table, a quote, code, and the files the agent wrote. */
    private fun rich(live: Boolean = false) {
        chat()
        val c = Graph.chats.chat("ses_1"); c.messages.clear()
        fun q(t: String) = kotlinx.serialization.json.JsonPrimitive(t).toString()
        fun part(json: String) = Part(OcJson.parseToJsonElement(json) as JsonObject)
        fun msg(id: String, role: String, done: Boolean, vararg parts: Part) = c.messages.add(ChatMessage(id, MessageInfo(id = id, sessionID = "ses_1", role = role, modelID = "deepseek-v4.1-flash", time = TimeInfo(created = 1_766_000_000_000, completed = if (done) 1_766_000_060_000 else null))).also { m -> m.parts.addAll(parts) })
        val kt = "/** Цена с учётом скидки. */\nfun price(base: Int, off: Double = 0.1): Int {\n    // копейки не показываем\n    val sum = base * (1 - off)\n    return sum.toInt()\n}\n\nfun main() {\n    listOf(\"Латте\" to 240, \"Раф\" to 310).forEach { (name, p) ->\n        println(name + price(p))\n    }\n}"
        msg("m1", "user", true, part("""{"id":"a1","type":"text","text":"Посчитай цены со скидкой и покажи код"}"""))
        val write = """{"id":"w1","type":"tool","tool":"write","callID":"w1","state":{"status":"${if (live) "running" else "completed"}","input":{"filePath":"/root/chats/Price.kt","content":${q(kt)}},"output":"ok","time":{"start":1,"end":2}}}"""
        if (live) {
            Graph.chats.statuses.value = mapOf("ses_1" to "busy")
            msg("m2", "assistant", false, part("""{"id":"r1","type":"reasoning","text":"Нужна функция цены.","time":{"start":1,"end":2}}"""), part("""{"id":"t1","type":"text","text":"Сейчас напишу функцию и проверю её на двух напитках."}"""),
                part("""{"id":"w0","type":"tool","tool":"write","callID":"w0","state":{"status":"pending","input":{},"raw":""}}"""))
        } else msg("m2", "assistant", true, part("""{"id":"r1","type":"reasoning","text":"Нужна функция цены.","time":{"start":1,"end":2}}"""), part(write), part("""{"id":"t1","type":"text","text":${q(
            "Готово: функция считает цену и отбрасывает копейки.\n\n## Код\n\nСкидка по умолчанию **10%**, её можно передать в `off`.\n\n```kotlin\n$kt\n```\n\n## Что получилось\n\n| Напиток | Было | Стало |\n|---|---|---|\n| Латте | 240 ₽ | 216 ₽ |\n| Раф | 310 ₽ | 279 ₽ |\n\n1. Запусти `kotlinc Price.kt`\n2. Поменяй скидку, если нужно\n   - для своих 15%\n   - утром 20%\n\n> Цены округляются вниз, в пользу гостя.\n\n```bash\nkotlinc Price.kt -include-runtime -d price.jar && java -jar price.jar\n```")}}"""))
    }
    @Test @Config(qualifiers = "ru-w411dp-h1900dp-xxhdpi") fun richDark() = shot("rich-dark", before = { rich() }) { ChatScreen("ses_1", Nav(), {}) }
    @Test @Config(qualifiers = "ru-w411dp-h1900dp-xxhdpi") fun richLight() = shot("rich-light", "light", { rich() }) { ChatScreen("ses_1", Nav(), {}) }
    @Test fun writingDark() = shot("writing-dark", before = { rich(live = true) }) { ChatScreen("ses_1", Nav(), {}) }

    /** The steps opened, and every one of them opened by hand: the code behind a step crashed the app on a phone. */
    private fun steps(live: Boolean = false) {
        chat()
        val c = Graph.chats.chat("ses_1"); c.messages.clear()
        fun q(s: String) = kotlinx.serialization.json.JsonPrimitive(s).toString()
        fun tool(id: String, tool: String, input: String, out: String = "", meta: String = "{}", status: String = "completed", end: Int = 400) =
            """{"id":"$id","type":"tool","tool":"$tool","callID":"$id","state":{"status":"$status","input":$input,"output":${q(out)},"metadata":$meta,"time":{"start":1000,"end":${1000 + end}}}}"""
        fun msg(id: String, role: String, done: Boolean, vararg parts: String) = c.messages.add(ChatMessage(id, MessageInfo(id = id, sessionID = "ses_1", role = role, modelID = "deepseek-v4.1-flash", time = TimeInfo(created = 1_766_000_000_000, completed = if (done) 1_766_000_060_000 else null))).also { m ->
            parts.forEach { m.parts.add(Part(OcJson.parseToJsonElement(it) as JsonObject)) } })
        val thought = "Сайт для проверки двигателя: одна страница, тёмный фон, крупные цифры. " .repeat(9)
        val html = "<!doctype html>\n<html lang=\"ru\">\n<head>\n  <title>Двигатель</title>\n  <style>\n    body { color: #141413; padding: 12px }\n  </style>\n</head>\n<body>\n  <script>const on = document.querySelector('.go');</script>\n</body>\n</html>"
        msg("m1", "user", true, """{"id":"u","type":"text","text":"Сделай сайт для проверки двигателя"}""")
        msg("m2", "assistant", !live,
            """{"id":"s1","type":"reasoning","text":${q(thought)},"time":{"start":1000,"end":9200}}""",
            tool("s2", "skill", """{"name":"frontend-design"}""", "# Frontend design\nPick one display font."),
            tool("s3", "read", """{"filePath":"/a/price.py"}""", "<path>/a/price.py</path>\n<content>\n41: def price(d, off=0.1):\n42:     # без копеек\n43:     return round(d * (1 - off))\n\n(End of file)\n</content>"),
            tool("s4", "bash", """{"command":"cd ~/site && npm run build -- --minify","description":"Собирает сайт"}""", meta = """{"output":"vite v6.0.1 building for production...\n✓ 12 modules transformed.\ndist/index.html  4.10 kB","exit":0}""", end = 7300),
            tool("s5", "bash", """{"command":"node check.js","description":"Проверяет страницу"}""", meta = """{"output":"Error: Cannot find module './engine'","exit":1}"""),
            tool("s6", "write", """{"filePath":"/a/index.html","content":${q(html)}}"""),
            tool("s7", "edit", """{"filePath":"/a/menu.css"}""", meta = """{"diff":${q("--- a/menu.css\n+++ b/menu.css\n@@ -3,3 +3,3 @@\n .menu {\n-  color: red;\n+  color: #141413;\n }")}}"""),
            tool("s8", "phone_notify", """{"title":"Готово"}""", "Shown."),
            if (live) """{"id":"s9","type":"reasoning","text":${q(thought)},"time":{"start":1000}}""" else """{"id":"t","type":"text","text":"Сайт лежит в `index.html`."}""",
        )
        Graph.chats.statuses.value = if (live) mapOf("ses_1" to "busy") else emptyMap()
    }
    private fun openSteps(vararg rows: String) {
        compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText("взял скилл", substring = true))[0].performClick(); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); compose.mainClock.advanceTimeBy(800)
        rows.forEach { r -> compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasText(r, substring = true)).let { it[it.fetchSemanticsNodes().lastIndex] }.performClick(); compose.mainClock.advanceTimeBy(700) }
    }
    @Test @Config(qualifiers = "ru-w411dp-h1000dp-xxhdpi") fun stepsDark() = shot("steps-dark", before = { steps() }, then = { openSteps() }) { ChatScreen("ses_1", Nav(), {}) }
    @Test @Config(qualifiers = "ru-w411dp-h2600dp-xxhdpi") fun stepsOpenDark() = shot("steps-open-dark", before = { steps() }, then = { openSteps("Думал 8", "frontend-design", "price.py", "Собирает", "Проверяет", "Создал", "menu.css", "Уведомление") }) { ChatScreen("ses_1", Nav(), {}) }
    @Test @Config(qualifiers = "ru-w411dp-h2600dp-xxhdpi") fun stepsOpenLight() = shot("steps-open-light", "light", { steps() }, then = { openSteps("Думал 8", "frontend-design", "price.py", "Собирает", "Проверяет", "Создал", "menu.css", "Уведомление") }) { ChatScreen("ses_1", Nav(), {}) }
    @Test @Config(qualifiers = "ru-w411dp-h1000dp-xxhdpi") fun stepsLive() = shot("steps-live", before = { steps(live = true) }, then = { openSteps("Думает") }) { ChatScreen("ses_1", Nav(), {}) }

    /** At work with a plan and a site already written: the plan is one line, nothing else stands over the chat. */
    private fun atWork() {
        steps(live = true)
        val c = Graph.chats.chat("ses_1"); val m = c.messages.last(); m.parts.removeAt(m.parts.lastIndex)
        val list = listOf("Собрать разметку и тексты страницы" to "completed", "Сверстать тёмный пульт и адаптив" to "completed", "Оживить диагностику и протокол на JS" to "in_progress", "Проверить код и открыть превью" to "pending")
        fun add(s: String) = m.parts.add(Part(OcJson.parseToJsonElement(s) as JsonObject))
        add("""{"id":"x1","type":"text","text":"Разметка и стили на месте, дописываю логику диагностики."}""")
        add("""{"id":"x2","type":"tool","tool":"todowrite","callID":"x2","state":{"status":"completed","input":{"todos":[${list.joinToString(",") { (a, b) -> """{"content":"$a","status":"$b"}""" }}]}}}""")
        add("""{"id":"x3","type":"tool","tool":"write","callID":"x3","state":{"status":"pending","input":{}}}""")
        c.todos = list.map { (a, b) -> app.ocmobile.data.Todo(a, b, "high") }
    }
    @Test fun atWorkDark() = shot("at-work-dark", before = ::atWork) { ChatScreen("ses_1", Nav(), {}) }
    @Test fun atWorkOpen() = shot("at-work-open", "light", ::atWork, then = { compose.onNodeWithText("Оживить диагностику и протокол на JS").performClick(); compose.mainClock.advanceTimeBy(800) }) { ChatScreen("ses_1", Nav(), {}) }

    /** Every family of languages in its colours, a long block while it is typed, a wide table, a diff. */
    @Composable private fun Codes() = Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        app.ocmobile.ui.components.CodeBlock("<!-- меню -->\n<section class=\"menu\" id=\"top\">\n  <h1>Кофе</h1>\n  <script>\n    const n = document.querySelector('.menu');\n    n.addEventListener('click', () => open(1200));\n  </script>\n</section>", "html")
        app.ocmobile.ui.components.CodeBlock(".menu a:hover {\n  color: #4a7dfb; /* акцент */\n  padding: 12px 1.5rem;\n  background: var(--paper);\n}\n@media (max-width: 600px) { .menu { display: grid } }", "css")
        app.ocmobile.ui.components.CodeBlock("{\n  \"name\": \"Латте\",\n  \"price\": 240,\n  \"hot\": true\n}", "json")
        app.ocmobile.ui.components.CodeBlock("# собрать и запустить\ncd ~/site && npm run build -- --minify\nPORT=3000 node server.js | tee \"\$HOME/log.txt\"", "bash")
        app.ocmobile.ui.components.CodeBlock("@dataclass\nclass Drink:\n    \"\"\"Напиток.\"\"\"\n    name: str\n\ndef price(d: Drink, off=0.1) -> int:\n    # без копеек\n    return round(d.price * (1 - off))", "python")
        app.ocmobile.ui.components.DiffView("--- a/menu.css\n+++ b/menu.css\n@@ -3,3 +3,3 @@\n .menu {\n-  color: red;\n+  color: #141413;\n }")
        app.ocmobile.ui.components.CodeBlock((1..57).joinToString("\n") { "val line$it = price($it)" }, "kotlin", live = true)
    }
    @Test @Config(qualifiers = "ru-w411dp-h1900dp-xxhdpi") fun codesDark() = shot("codes-dark") { Codes() }
    @Test @Config(qualifiers = "ru-w411dp-h1900dp-xxhdpi") fun codesLight() = shot("codes-light", "light") { Codes() }

    /** The card of a file being written: nothing yet, the text running through, and an edit. */
    @Composable private fun Writing() = Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        fun part(id: String, tool: String, status: String, input: String) = Part(OcJson.parseToJsonElement("""{"id":"$id","type":"tool","tool":"$tool","callID":"$id","state":{"status":"$status","input":$input}}""") as JsonObject)
        val body = (1..60).joinToString("\\n") { "val line$it = price($it)" }
        app.ocmobile.ui.components.WritingCard(part("w1", "write", "pending", "{}"), null) {}
        app.ocmobile.ui.components.WritingCard(part("w2", "write", "running", """{"filePath":"/a/Price.kt","content":"$body"}"""), "Price.kt") {}
        app.ocmobile.ui.components.WritingCard(part("w3", "edit", "running", """{"filePath":"/a/menu.css","oldString":"color: red;","newString":"color: #141413;\\npadding: 12px;"}"""), "menu.css") {}
    }
    @Test fun writingCards() { shot("writing-cards", "light", then = { compose.mainClock.advanceTimeBy(4_000) }) { Writing() } }

    /** ⋯, "Find in chat", a word: the newest place is lit and counted. */
    private fun find(mode: String) = shot("chat-find-$mode", mode, ::chat, then = {
        compose.onNodeWithContentDescription("Меню чата").performClick(); compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Найти в чате").performClick(); compose.mainClock.advanceTimeBy(600)
        compose.onNode(hasSetTextAction()).performTextInput("меню"); compose.mainClock.advanceTimeBy(1_500)
        compose.onNodeWithText("3 / 3").assertExists()
    }) { ChatScreen("ses_1", Nav(), {}) }
    @Test fun findDark() = find("dark")
    @Test fun findLight() = find("light")

    /** Dialogs are windows of their own: the picture is of that window. */
    private fun dialog(name: String, mode: String, content: @Composable () -> Unit) {
        wire(mode)
        compose.mainClock.autoAdvance = false
        compose.setContent { OcTheme { content() } }
        compose.mainClock.advanceTimeBy(1_500)
        val dir = File("build/shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { compose.onNode(isDialog()).captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun dialogDelete() = dialog("dialog-delete", "dark") {
        OcDialog("Delete this set?", {}, "Delete", {}, danger = true) { Txt("Nothing after it is lost.") }
    }
    @Test fun dialogSave() = dialog("dialog-save", "light") {
        OcDialog("Rename session", {}, "Save", {}) { OcTextField("Сайт для кофейни", {}) }
    }
    @Test fun dialogLong() = dialog("dialog-long", "light") {
        OcDialog("cl0udly closed unexpectedly", {}, "Copy details for a bug report", {}) { Txt("Nothing after it is lost.") }
    }
    @Test fun dialogInfo() = dialog("dialog-info", "dark") {
        OcDialog("How this is counted", {}) { Txt("Nothing after it is lost.") }
    }

    @Composable private fun Parts() = Column(Modifier.padding(vertical = 40.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        FindBar("меню", {}, 2, 3, {}, {})
        SettingsGroup {
            SettingsRow("Haptic feedback", trailing = { OcSwitch(true) {} })
            SettingsRow("Check automatically", trailing = { OcSwitch(false) {} })
        }
        Segmented(listOf("a" to "Once", "b" to "Daily", "c" to "Weekly"), "b", {}, Modifier.padding(horizontal = 16.dp))
        ChoiceRow("Dark", true, {}); ChoiceRow("Light", false, {})
        Box(Modifier.padding(horizontal = 24.dp)) { DrawnCheck(Oc.c.text, 48.dp) }
    }
    @Test fun partsDark() = shot("parts-dark") { Parts() }
    @Test fun partsLight() = shot("parts-light", "light") { Parts() }

    /** The calm look: home with the last work, a finished game with the cloud's offer, settings by places. */
    private fun game() {
        chat()
        val f = File(Graph.paths.rootfs, "root/chats/snake.html").apply { parentFile!!.mkdirs(); writeText("<title>Snake</title><canvas></canvas><script>addEventListener('keydown',go);requestAnimationFrame(go)</script>") }
        val b = Bitmap.createBitmap(720, 1000, Bitmap.Config.ARGB_8888); val k = android.graphics.Canvas(b); val p = android.graphics.Paint()
        k.drawColor(0xFF10261A.toInt()); p.color = 0xFF6FCF7C.toInt(); for (i in 0..6) k.drawRect(120f + i * 44, 240f, 160f + i * 44, 280f, p)
        p.color = 0xFFE5604D.toInt(); k.drawRect(560f, 340f, 600f, 380f, p)
        val shots = app.ocmobile.ui.components.PageShots::class.java.getDeclaredField("shots").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") (shots.get(app.ocmobile.ui.components.PageShots) as MutableMap<String, androidx.compose.ui.graphics.ImageBitmap>)[Integer.toHexString(f.path.hashCode()) + "-" + f.lastModified()] = b.asImageBitmap()
        val sess = ChatHub::class.java.getDeclaredField("sessions").apply { isAccessible = true }
        runCatching { @Suppress("UNCHECKED_CAST") (sess.get(Graph.chats) as MutableStateFlow<List<Session>>).value = Graph.chats.allSessions.value.values.toList() }
        val c = Graph.chats.chat("ses_1"); c.messages.clear()
        fun msg(id: String, role: String, vararg parts: String) = c.messages.add(ChatMessage(id, MessageInfo(id = id, sessionID = "ses_1", role = role, modelID = "big-pickle", time = TimeInfo(created = 1_766_000_000_000, completed = 1_766_000_060_000))).also { m -> parts.forEach { m.parts.add(Part(OcJson.parseToJsonElement(it) as JsonObject)) } })
        msg("m1", "user", """{"id":"u","type":"text","text":"Сделай игру змейка"}""")
        msg("m2", "assistant", """{"id":"w","type":"tool","tool":"write","callID":"w","state":{"status":"completed","input":{"filePath":"/root/chats/snake.html","content":"x"},"output":"ok","time":{"start":1,"end":2}}}""",
            """{"id":"t","type":"text","text":"Готово. Змейка ускоряется с каждым яблоком.\n\n```next\nДобавь звуки\nСохраняй рекорд\n```"}""")
    }
    @Test fun calmHome() = shot("calm-home", before = ::game) { HomeScreen(Nav(), {}) }
    @Test fun calmHomeLight() = shot("calm-home-light", "light", ::game) { HomeScreen(Nav(), {}) }
    @Test fun calmGame() = shot("calm-game", before = ::game) { ChatScreen("ses_1", Nav(), {}) }
    @Test fun calmMenu() = shot("calm-menu", before = ::game) { app.ocmobile.ui.screens.AlmostDrawer(Nav(), true) {} }

    /** The menu of a message: what is done to the text on top, the rare things one step in. */
    private fun menu(name: String, mode: String = "dark", user: Boolean = false, more: Boolean = false) {
        wire(mode); game()
        val m = Graph.chats.chat("ses_1").messages.first { it.info.isUser == user }
        app.ocmobile.ui.components.MenuAnchor.rect = androidx.compose.ui.geometry.Rect(500f, 900f, 620f, 1000f)
        compose.mainClock.autoAdvance = false
        compose.setContent { OcTheme { Box(Modifier.fillMaxSize().background(Oc.c.bg)) {
            app.ocmobile.ui.screens.MessageActionsSheet(m, {}, {}, if (user) ({}) else null, if (user) null else ({}), {}, {}, "ses_1", {}, if (user) null else ({}), if (user) null else ({}))
        } } }
        compose.mainClock.advanceTimeBy(1_000)
        if (more) { compose.onNodeWithText("Ещё").performClick(); compose.mainClock.advanceTimeBy(600); compose.onNodeWithText("Ответвить отсюда").assertExists() }
        else compose.onNodeWithText("Копировать").assertExists()
        val roots = compose.onAllNodes(androidx.compose.ui.test.isRoot()); val last = roots.fetchSemanticsNodes().size - 1
        File("build/shots").mkdirs()
        // a popup is a window of its own: its view is drawn straight
        val v = (roots.fetchSemanticsNodes()[last].root as androidx.compose.ui.platform.ViewRootForTest).view
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); compose.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        File("build/shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun menuReply() = menu("menu-reply")
    @Test fun menuReplyLight() = menu("menu-reply-light", "light")
    @Test fun menuUser() = menu("menu-user", user = true)
    @Test fun menuMore() = menu("menu-more", more = true)

    /** A word held down gets the bar; Reply hands over the text and leaves what was copied before alone. */
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    private fun select(name: String, mode: String) {
        wire(mode)
        androidx.compose.foundation.ComposeFoundationFlags.isNewContextMenuEnabled = false // as OcApp does
        val cm = RuntimeEnvironment.getApplication().getSystemService("clipboard") as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("", "раньше"))
        val bar = app.ocmobile.ui.components.ChatTextToolbar(); var got = ""
        val text = "Главное — сохранить твой авторский почерк. Ты три года представляешь этот мир, и было бы обидно заменить его случайной генерацией."
        compose.setContent { OcTheme { Box(Modifier.fillMaxSize().background(Oc.c.bg)) {
            Box(Modifier.align(androidx.compose.ui.Alignment.Center).padding(20.dp)) { app.ocmobile.ui.components.SelectionArea(bar) { androidx.compose.foundation.text.selection.SelectionContainer { app.ocmobile.ui.components.Markdown(text) } } }
            app.ocmobile.ui.components.SelectionBarHost(bar, onReply = { got = it }, onRead = {})
        } } }
        compose.onNodeWithText("Главное", substring = true).performTouchInput { longClick(center) }
        compose.waitForIdle()
        val words = listOf("Копировать", "Ответить", "Озвучить", "Всё")
        val tops = words.map { compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot }
        assertTrue("$tops", tops.all { it.top == tops[0].top && it.height == tops[0].height && it.height <= 72 * compose.density.density })
        val roots = compose.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes()
        File("build/shots").mkdirs()
        roots.forEachIndexed { n, r ->
            val v = (r.root as androidx.compose.ui.platform.ViewRootForTest).view
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); compose.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
            File("build/shots/$name-$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.onNodeWithText("Ответить").performClick(); compose.waitForIdle()
        assertTrue("got=$got", got.isNotBlank() && got in text)
        assertEquals("раньше", cm.primaryClip!!.getItemAt(0).text.toString())
        // Copy still goes to the clipboard
        compose.onNodeWithText("Главное", substring = true).performTouchInput { longClick(center) }
        compose.waitForIdle(); compose.onNodeWithText("Копировать").performClick(); compose.waitForIdle()
        assertEquals(got, cm.primaryClip!!.getItemAt(0).text.toString().trim())
    }
    @Test @Config(shadows = [NoMagnifier::class]) fun selectDark() = select("select-dark", "dark")
    @Test @Config(qualifiers = "ru-w320dp-h640dp-xhdpi", shadows = [NoMagnifier::class])
    fun selectNarrow() = select("select-light", "light")
}

/** The loupe over a selection handle has no surface to draw on in tests. */
@org.robolectric.annotation.Implements(android.widget.Magnifier::class)
class NoMagnifier {
    @org.robolectric.annotation.Implementation fun show(x: Float, y: Float) {}
    @org.robolectric.annotation.Implementation fun show(x: Float, y: Float, a: Float, b: Float) {}
    @org.robolectric.annotation.Implementation fun update() {}
    @org.robolectric.annotation.Implementation fun dismiss() {}
}
