package app.ocmobile.ui

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.ocmobile.MainActivity
import app.ocmobile.data.Widgets
import app.ocmobile.ui.components.EmptyState
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.SectionLabel
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.WidgetSettings
import app.ocmobile.ui.components.WidgetTile
import app.ocmobile.ui.components.askToChange
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.OcTheme

/** A widget's settings, opened from the home screen: the pencil there, or a button on the widget. Also which widget the place shows. */
class WidgetSetup : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val place = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        // whatever is picked is already applied: leaving in any way keeps it
        if (place != 0) { setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, place)); Widgets.greet(place) }
        setContent { OcTheme { WidgetSetupScreen(place, intent.getStringExtra("widget"), ::finish) { finish(); startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } }
    }
}

@Composable
fun WidgetSetupScreen(place: Int, widget: String?, onClose: () -> Unit, onApp: () -> Unit) {
    val c = Oc.c
    val all by Widgets.list.collectAsState()
    var picked by remember { mutableStateOf(widget ?: Widgets.widgetAt(place)?.id) }
    val w = all.firstOrNull { it.id == picked } ?: all.firstOrNull()
    Column(Modifier.fillMaxSize().background(c.bg).imePadding()) {
        TopBar(w?.title ?: "Widget", left = { IconBtn(Ic.Back, onClose) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (w == null) {
                EmptyState(Ic.Sections, "No widgets yet", "Say what you want on your home screen: the weather, a habit to tick off, days until something. The agent makes it.")
                Pill("Open cl0udly", onApp)
                return@Column
            }
            WidgetTile(w, w.size, fresh = false)
            Spacer(Modifier.height(20.dp))
            WidgetSettings(w)
            if (place != 0 && all.size > 1) {
                SectionLabel("Show another widget here", Modifier.align(Alignment.Start))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    all.forEach { x ->
                        val (bw, bh) = Widgets.box(x.size)
                        Box(
                            Modifier.width((96f * bw / bh).dp).border(2.dp, if (x.id == w.id) c.text else Color.Transparent, Oc.round(18.dp)).padding(5.dp)
                                .tap { if (x.id != w.id) { picked = x.id; Widgets.put(place, x.id) } },
                        ) { WidgetTile(x, x.size, fresh = false) }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
            Pill("Change it in a chat", { askToChange(w); onApp() }, filled = false)
        }
    }
}
