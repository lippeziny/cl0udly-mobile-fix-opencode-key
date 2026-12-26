package app.ocmobile.ui.screens

import app.ocmobile.ui.openIn
import androidx.compose.animation.core.tween
import app.ocmobile.ui.theme.Mo

import app.ocmobile.ui.theme.screenBackdrop
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.api.AllProvider
import app.ocmobile.api.AuthMethod
import app.ocmobile.api.str
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.Chip
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.OcDialog
import app.ocmobile.ui.components.OcSheet
import app.ocmobile.ui.components.OcTextField
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.SectionLabel
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.SmallButton
import app.ocmobile.ui.components.Spinner
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.launch

private val popular = listOf("opencode-go", "opencode", "anthropic", "openai", "github-copilot", "google", "openrouter", "xai", "deepseek", "groq", "mistral", "nvidia", "zai", "moonshotai")

@Composable
fun ProvidersScreen(nav: Nav) {
    val c = Oc.c
    val scope = rememberCoroutineScope()
    val connected by Graph.catalog.providers.collectAsState()
    var all by remember { mutableStateOf<List<AllProvider>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var connect by remember { mutableStateOf<AllProvider?>(null) }
    var disconnect by remember { mutableStateOf<String?>(null) }
    // "custom" for your own server, "pollinations" for its key
    var custom by remember { mutableStateOf<String?>(null) }
    var addTo by remember { mutableStateOf<Pair<String, String>?>(null) }
    // disconnected ones leave the list at once; the server's own work takes seconds and goes on behind
    var gone by remember { mutableStateOf(emptySet<String>()) }

    // the saved keys open only after the phone's own lock (fingerprint, face or PIN)
    var keys by remember { mutableStateOf<List<app.ocmobile.data.KeyHistory.Saved>?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun showKeys() = scope.launch {
        keys = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            // the keys OpenCode holds now join the history the first time, so a key set before this version is there too
            runCatching {
                val auth = app.ocmobile.api.OcJson.parseToJsonElement(Graph.paths.host("/root/.local/share/opencode/auth.json").readText()) as kotlinx.serialization.json.JsonObject
                auth.forEach { (id, v) -> (v as? kotlinx.serialization.json.JsonObject)?.takeIf { it.str("type") == "api" }?.str("key")?.let { app.ocmobile.data.KeyHistory.remember(id, it) } }
            }
            app.ocmobile.data.KeyHistory.all()
        }
    }
    val lockLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) showKeys()
    }
    fun unlock() {
        val km = ctx.getSystemService(android.app.KeyguardManager::class.java)
        @Suppress("DEPRECATION") val i = km?.takeIf { it.isDeviceSecure }?.createConfirmDeviceCredentialIntent(
            app.ocmobile.data.I18n.t("Your saved keys"), app.ocmobile.data.I18n.t("Unlock to see the API keys you entered"),
        )
        if (i != null) lockLauncher.launch(i)
        else Graph.chats.toasts.tryEmit(app.ocmobile.data.I18n.t("Set a screen lock on the phone first: the keys open only behind it"))
    }
    keys?.let { list ->
        val clip = androidx.compose.ui.platform.LocalClipboardManager.current
        OcDialog("Your saved keys", { keys = null }, "Done", { keys = null }, dismissText = "Close") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (list.isEmpty()) Txt("No keys yet. Each key you enter from now on is kept here.", size = 15.sp, color = c.textDim, lineHeight = 21.sp)
                list.forEach { k ->
                    var open by remember { mutableStateOf(false) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Txt(Graph.catalog.providerName(k.provider), size = 15.sp, raw = true)
                            Txt(if (open) k.key else app.ocmobile.data.KeyHistory.masked(k.key), size = 13.sp, color = c.textDim, family = Oc.mono, raw = true)
                        }
                        IconBtn(Ic.Eye, { open = !open }, size = 36.dp, iconSize = 17.dp, tint = c.textDim)
                        IconBtn(Ic.Copy, {
                            clip.setText(androidx.compose.ui.text.AnnotatedString(k.key))
                            Graph.chats.toasts.tryEmit(app.ocmobile.data.I18n.t("Copied"))
                        }, size = 36.dp, iconSize = 17.dp, tint = c.textDim)
                    }
                }
            }
        }
    }

    // a server still starting refuses the first tries: an empty list here read as "no providers at all" (#43)
    suspend fun load() {
        while (true) {
            runCatching { Graph.api.allProviders().all }.onSuccess { all = it; loading = false; return }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            kotlinx.coroutines.delay(2_000)
        }
    }
    LaunchedEffect(Unit) { load() }

    val shown = connected.filter { it.id !in gone }
    val connectedIds = connected.map { it.id }.toSet()
    val available = all.filter { it.id !in connectedIds && (query.isBlank() || it.name.contains(query, true) || it.id.contains(query, true)) }
        .sortedWith(compareBy({ popular.indexOf(it.id).let { i -> if (i < 0) 999 else i } }, { it.name.lowercase() }))

    Column(Modifier.fillMaxSize().screenBackdrop("ProvidersScreen1")) {
        TopBar("Providers", left = { IconBtn(Ic.Back, { nav.pop() }) })
        LazyColumn(Modifier.weight(1f).navigationBarsPadding(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 32.dp)) {
            item {
                Box(Modifier.padding(top = 4.dp)) {
                    SettingsGroup {
                        SettingsRow("Free models", subtitle = "Copilot and OpenCode's free ones", icon = Ic.Sparkle, chevron = true, onClick = { nav.push(app.ocmobile.ui.Route.Login) })
                        SettingsRow("Custom provider", subtitle = "Any OpenAI or Anthropic compatible API, Ollama, your own server", icon = Ic.Server, chevron = true, onClick = { custom = "custom" })
                        SettingsRow("Pollinations key", subtitle = "Pollinations works again with a key", icon = Ic.Key, chevron = true, onClick = { custom = "pollinations" })
                        if (!Graph.devices.isRemote) SettingsRow("Your saved keys", subtitle = "Every key you entered, shown after the phone's lock", icon = Ic.Key, chevron = true, onClick = { unlock() })
                    }
                }
            }
            item { SectionLabel("Connected") }
            item {
                if (shown.isEmpty()) Txt("Nothing connected yet", Modifier.padding(horizontal = 20.dp), size = 16.sp, color = c.textDim)
                else SettingsGroup {
                    shown.forEach { p ->
                        SettingsRow(p.name.ifBlank { p.id }, subtitle = "${p.models.size} models", leading = { app.ocmobile.ui.components.Monogram(p.id, p.name.ifBlank { p.id }) }, onClick = { addTo = p.id to p.name.ifBlank { p.id } }, trailing = {
                            if (p.id == "opencode-go") Chip("Go", color = c.bg, bg = c.text)
                            // a quiet text button: the red is saved for the confirmation
                            Txt("Disconnect", Modifier.clip(Oc.pill).clickable { disconnect = p.id }.padding(horizontal = 10.dp, vertical = 12.dp), size = 14.sp, color = c.textDim)
                        })
                    }
                }
            }
            item {
                SectionLabel("Add provider")
                Box(Modifier.padding(horizontal = 16.dp)) { OcTextField(query, { query = it }, placeholder = "Search providers") }
                Spacer(Modifier.height(12.dp))
            }
            if (loading) item(key = "loading") { app.ocmobile.ui.components.Skeleton(Modifier.animateItem(fadeInSpec = tween(Mo.SMALL, easing = Mo.Out), placementSpec = null, fadeOutSpec = tween(Mo.TAP, easing = Mo.Out)).padding(horizontal = 20.dp, vertical = 8.dp), lines = 5, height = 44.dp) }
            item {
                SettingsGroup {
                    available.take(60).forEach { p ->
                        SettingsRow(p.name.ifBlank { p.id }, subtitle = p.id, leading = { app.ocmobile.ui.components.Monogram(p.id, p.name.ifBlank { p.id }) }, chevron = true, onClick = {
                            // one console key opens both, and the guided sign-in saves it for both (#47)
                            if ((p.id == "opencode" || p.id == "opencode-go") && !Graph.devices.isRemote) nav.push(app.ocmobile.ui.Route.ConsoleLogin("")) else connect = p
                        })
                    }
                }
            }
        }
    }

    custom?.let { k -> CustomProviderSheet(k == "pollinations") { custom = null; scope.launch { load() } } }
    // a tap on a connected provider: its address and key changed in place, models added by their id
    addTo?.let { (id, name) ->
        var ids by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        var key by remember { mutableStateOf("") }
        var saving by remember { mutableStateOf(false) }
        LaunchedEffect(id) { runCatching { app.ocmobile.data.CustomProviders.baseUrl(id) }.getOrNull()?.let { url = it } }
        val oauth = id == app.ocmobile.data.FreeModels.COPILOT_ID || id == app.ocmobile.data.FreeModels.POLLINATIONS_ID
        OcDialog(name, { addTo = null }, if (saving) "Saving…" else "Save", if (ids.isBlank() && key.isBlank() && url.isBlank() || saving) null else ({
            saving = true
            scope.launch {
                val list = ids.split(',', '\n', ' ').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                runCatching {
                    app.ocmobile.data.CustomProviders.edit(id, url, key)
                    if (list.isNotEmpty()) app.ocmobile.data.CustomProviders.addModels(id, list)
                    else { runCatching { Graph.api.disposeAll() }; runCatching { Graph.catalog.refresh() } }
                }
                    .onSuccess { Graph.chats.toasts.tryEmit(if (list.isNotEmpty()) app.ocmobile.data.I18n.t("Added to the model menu") + ": " + list.joinToString(", ") else app.ocmobile.data.I18n.t("Saved")); addTo = null; load() }
                    .onFailure { Graph.chats.toasts.tryEmit(it.message ?: "Couldn't save") }
                saving = false
            }
        }), dismissText = "Cancel") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!oauth) {
                    Txt("Address (base URL). Empty uses the provider's own.", size = 15.sp, color = c.textDim, lineHeight = 21.sp)
                    OcTextField(url, { url = it }, placeholder = "https://…/v1", mono = true)
                    Txt("New API key. Empty keeps the current one.", size = 15.sp, color = c.textDim, lineHeight = 21.sp)
                    OcTextField(key, { key = it }, placeholder = "Paste key", password = true, mono = true)
                }
                Txt("Add models by their ID, as the provider names them. Separate several with commas.", size = 15.sp, color = c.textDim, lineHeight = 21.sp)
                OcTextField(ids, { ids = it }, placeholder = "e.g. gpt-4.1-mini", mono = true)
            }
        }
    }
    connect?.let { p ->
        ConnectSheet(p, onDone = { connect = null; scope.launch { load() } })
    }
    disconnect?.let { id ->
        val name = connected.firstOrNull { it.id == id }?.name?.ifBlank { null } ?: id
        OcDialog("Disconnect $name?", { disconnect = null }, "Disconnect", {
            disconnect = null
            gone = gone + id
            // the app's scope: leaving the screen mustn't stop it halfway
            Graph.scope.launch {
                if (id == app.ocmobile.data.FreeModels.COPILOT_ID || id == app.ocmobile.data.FreeModels.POLLINATIONS_ID) app.ocmobile.data.FreeModels.disable(id)
                else if (app.ocmobile.data.CustomProviders.isCustom(id, runCatching { Graph.api.config() }.getOrNull())) app.ocmobile.data.CustomProviders.remove(id)
                // the key goes, and the provider is switched off too: Go and Zen share one console key, so with
                // the free OpenCode models still connected the server kept offering Go's models after its key was gone
                else { runCatching { Graph.api.removeAuth(id) }; runCatching { app.ocmobile.data.CustomProviders.remove(id) }; runCatching { Graph.api.disposeAll() } }
                runCatching { Graph.catalog.refresh() }; runCatching { load() }
                gone = gone - id
            }
        }, danger = true) { Txt("Its key or sign-in is removed from the phone, and its models leave the model list. Chats stay.", size = 16.sp, color = Oc.c.textDim) }
    }
}

@Composable
private fun ConnectSheet(p: AllProvider, onDone: () -> Unit) {
    val c = Oc.c
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var methods by remember { mutableStateOf<List<AuthMethod>?>(null) }
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var oauthIndex by remember { mutableStateOf<Int?>(null) }
    var oauthHint by remember { mutableStateOf<String?>(null) }
    var oauthMode by remember { mutableStateOf("code") }
    var code by remember { mutableStateOf("") }

    LaunchedEffect(p.id) {
        methods = runCatching { Graph.api.providerAuthMethods()[p.id] }.getOrNull().orEmpty().ifEmpty { listOf(AuthMethod("api", "API key")) }
    }

    fun finish() { scope.launch { runCatching { app.ocmobile.data.CustomProviders.enable(p.id) }; runCatching { Graph.api.disposeAll() }; Graph.catalog.refresh(); Graph.chats.toasts.tryEmit("${p.name} connected"); onDone() } }

    OcSheet(onDone, p.name.ifBlank { p.id }, skipHalf = false) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (methods == null) Box(Modifier.fillMaxWidth().padding(24.dp)) { Spinner(26.dp) }
            methods?.forEachIndexed { i, m ->
                if (m.type == "api") {
                    Txt(m.label.ifBlank { "API key" }, size = 16.sp, color = c.textDim)
                    OcTextField(key, { key = it }, placeholder = "Paste key", password = true, mono = true)
                    if (p.id == "opencode-go" || p.id == "opencode") {
                        Txt("Get a key at opencode.ai/console (Go and Zen use the same console).", size = 14.sp, color = c.textDim)
                        SmallButton("Open console", { ctx.openIn(Intent(Intent.ACTION_VIEW, Uri.parse("https://opencode.ai/console")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) })
                    }
                    Pill(if (busy) "Connecting…" else "Connect", {
                        busy = true; error = null
                        scope.launch {
                            runCatching { Graph.api.setApiKey(p.id, key.trim()) }.onSuccess { finish() }.onFailure { error = it.message }
                            busy = false
                        }
                    }, enabled = key.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth())
                } else {
                    Pill(m.label.ifBlank { "Sign in" }, {
                        busy = true; error = null
                        scope.launch {
                            runCatching { Graph.api.oauthAuthorize(p.id, i) }.onSuccess { r ->
                                oauthIndex = i
                                oauthMode = r.str("method") ?: "code"
                                oauthHint = r.str("instructions")
                                r.str("url")?.let { u -> ctx.openIn(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                if (oauthMode == "auto") {
                                    runCatching { Graph.api.oauthCallback(p.id, i, null) }.onSuccess { finish() }.onFailure { error = it.message }
                                }
                            }.onFailure { error = it.message }
                            busy = false
                        }
                    }, filled = false, modifier = Modifier.fillMaxWidth(), enabled = !busy)
                }
            }
            oauthHint?.let { Txt(it, size = 15.sp, color = c.textDim) }
            if (oauthIndex != null && oauthMode == "code") {
                OcTextField(code, { code = it }, placeholder = "Paste the code from the browser", mono = true)
                Pill("Complete sign-in", {
                    busy = true
                    scope.launch {
                        runCatching { Graph.api.oauthCallback(p.id, oauthIndex!!, code.trim()) }.onSuccess { finish() }.onFailure { error = it.message }
                        busy = false
                    }
                }, enabled = code.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth())
            }
            error?.let { Txt(it, size = 15.sp, color = c.danger) }
        }
    }
}
