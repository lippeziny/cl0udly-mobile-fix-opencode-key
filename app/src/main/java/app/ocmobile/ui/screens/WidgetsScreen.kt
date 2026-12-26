package app.ocmobile.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.ocmobile.data.I18n
import app.ocmobile.data.Widgets
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.EmptyState
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.WidgetCard
import app.ocmobile.ui.components.WidgetPack
import app.ocmobile.ui.components.askWidget
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.screenBackdrop

/** Every widget the agent made, packs together: a tap opens its settings, a change in a chat, deleting. */
@Composable
fun WidgetsScreen(nav: Nav) {
    val all by Widgets.list.collectAsState()
    Column(Modifier.fillMaxSize().screenBackdrop("WidgetsScreen")) {
        TopBar("Widgets", left = { IconBtn(Ic.Back, { nav.pop() }) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (all.isEmpty()) {
                Spacer(Modifier.height(60.dp))
                EmptyState(Ic.Sections, "No widgets yet", "Say what you want on your home screen: the weather, a habit to tick off, days until something. The agent makes it.")
            } else all.groupBy { w -> w.pack.ifBlank { w.id } }.forEach { (id, set) ->
                key(id) { if (set[0].pack.isBlank() || set.size == 1) WidgetCard(set[0], set[0].size, fresh = false) else WidgetPack(id, set, busy = false, fresh = false) }
            }
            Spacer(Modifier.height(12.dp))
            Pill("Ask for a widget", { askWidget(I18n.t("Make me a home screen widget: ")) }, filled = all.isEmpty())
            Pill("Ask for a pack", { askWidget(I18n.t("Make me a pack of home screen widgets in one style: ")) }, Modifier.padding(top = 10.dp), filled = false)
        }
    }
}
