package app.ocmobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.data.I18n
import app.ocmobile.data.Search
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.riseIn
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc

/** One place the words were found: its message, and how far down the message's text it is (0 the top, 1 the end). */
class Found(val messageId: String, val at: Float)

/** Every place in [texts] (message id to its text, oldest first) where [q] stands, not minding case and ё. */
fun findIn(texts: List<Pair<String, String>>, q: String, limit: Int = 500): List<Found> {
    val needle = Search.fold(q.trim())
    if (needle.length < 2) return emptyList()
    val out = ArrayList<Found>()
    for ((id, text) in texts.asReversed()) {
        val t = Search.fold(text)
        var i = t.lastIndexOf(needle)
        while (i >= 0) {
            out += Found(id, i.toFloat() / t.length)
            if (out.size >= limit) return out.asReversed()
            i = if (i == 0) -1 else t.lastIndexOf(needle, i - 1)
        }
    }
    return out.asReversed()
}

/**
 * Search inside the open chat (#37), in the top bar's place: the words, which of the places this is, and two
 * arrows. It starts from the newest one, since that is the end you are looking at.
 */
@Composable
fun FindBar(q: String, onChange: (String) -> Unit, at: Int, total: Int, onStep: (Int) -> Unit, onClose: () -> Unit) {
    val c = Oc.c
    val focus = remember { FocusRequester() }
    val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (runCatching { focus.requestFocus() }.isSuccess) kb?.show() }
    Row(Modifier.fillMaxWidth().statusBarsPadding().riseIn(0).height(64.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).height(44.dp).clip(Oc.pill).background(c.surface).border(1.dp, c.border, Oc.pill).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ico(Ic.Search, tint = c.textDim, size = 18.dp)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (q.isEmpty()) Txt("Find in chat", size = 16.sp, color = c.textDim, maxLines = 1)
                BasicTextField(
                    q, onChange, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                    textStyle = TextStyle(color = c.text, fontSize = 16.sp, fontFamily = Oc.body), cursorBrush = SolidColor(c.text),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onStep(-1); kb?.hide() }),
                )
            }
            if (q.trim().length >= 2) {
                Spacer(Modifier.width(8.dp))
                Txt(if (total == 0) I18n.t("Nothing") else "${at + 1} / $total", size = 13.sp, color = c.textDim, maxLines = 1, raw = true)
            }
        }
        val on = total > 0
        IconBtn(Ic.ChevronDown, { if (on) onStep(-1) }, Modifier.rotate(180f), tint = if (on) c.text else c.textDim, iconSize = 22.dp, contentDescription = I18n.t("Previous"))
        IconBtn(Ic.ChevronDown, { if (on) onStep(1) }, tint = if (on) c.text else c.textDim, iconSize = 22.dp, contentDescription = I18n.t("Next"))
        IconBtn(Ic.Close, onClose, iconSize = 20.dp)
    }
}
