package app.ocmobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc

/**
 * The bar over selected text: Copy, Reply, Listen, All.
 * Replaces the system one via LocalTextToolbar; "Reply" and "Listen" take the text on its way to the clipboard,
 * so what you copied before stays there.
 */
class ChatTextToolbar : TextToolbar {
    var rect by mutableStateOf<Rect?>(null)
    var copy: (() -> Unit)? = null
    var selectAll: (() -> Unit)? = null
    /** Set for one copy: the selected text comes here instead of the clipboard. */
    internal var grab: ((String) -> Unit)? = null
    override var status by mutableStateOf(TextToolbarStatus.Hidden)
        private set

    override fun showMenu(rect: Rect, onCopyRequested: (() -> Unit)?, onPasteRequested: (() -> Unit)?, onCutRequested: (() -> Unit)?, onSelectAllRequested: (() -> Unit)?) {
        this.rect = rect; copy = onCopyRequested; selectAll = onSelectAllRequested
        status = TextToolbarStatus.Shown
    }

    override fun hide() { status = TextToolbarStatus.Hidden; rect = null }
}

private class GrabClipboard(private val real: Clipboard, private val bar: ChatTextToolbar) : Clipboard {
    override val nativeClipboard get() = real.nativeClipboard
    override suspend fun getClipEntry() = real.getClipEntry()
    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        val g = bar.grab ?: return real.setClipEntry(clipEntry)
        bar.grab = null
        val d = clipEntry?.clipData
        g(if (d == null) "" else (0 until d.itemCount).joinToString("") { d.getItemAt(it).text?.toString().orEmpty() })
    }
}

/** The clipboard for text that has [bar] over it: goes to LocalClipboard together with the bar. */
@Composable
fun rememberSelectionClipboard(bar: ChatTextToolbar): Clipboard {
    val real = LocalClipboard.current
    return remember(real, bar) { GrabClipboard(real, bar) }
}

/** Text selected inside [content] gets [bar] over it. */
@Composable
fun SelectionArea(bar: ChatTextToolbar, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalTextToolbar provides bar, LocalClipboard provides rememberSelectionClipboard(bar), content = content)

/** [roof] and [floor]: how much of the window's top (under the status bar) and bottom the bar keeps off. */
@Composable
fun SelectionBarHost(bar: ChatTextToolbar, roof: Dp = 8.dp, floor: Dp = 8.dp, onReply: (String) -> Unit, onRead: (String) -> Unit) {
    val r = bar.rect ?: return
    if (bar.status != TextToolbarStatus.Shown) return
    val c = Oc.c
    val d = LocalDensity.current
    val gap = with(d) { 10.dp.roundToPx() }
    val top = with(d) { WindowInsets.statusBars.getTop(this) + roof.roundToPx() }
    val low = with(d) { floor.roundToPx() }
    fun selected(after: (String) -> Unit) {
        bar.grab = { t -> if (t.isNotBlank()) after(t.trim()) }
        bar.copy?.invoke()
        bar.hide()
    }
    Popup(
        popupPositionProvider = object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val x = (r.center.x - popupContentSize.width / 2f).toInt().coerceIn(gap, (windowSize.width - popupContentSize.width - gap).coerceAtLeast(gap))
                val above = r.top.toInt() - popupContentSize.height - gap
                // over the selection; no room there, then under it and its handles; none there either, then on top of the page
                val below = r.bottom.toInt() + gap * 4
                val y = when { above >= top -> above; below + popupContentSize.height <= windowSize.height - low -> below; else -> top }
                return IntOffset(x, y)
            }
        },
        properties = PopupProperties(focusable = false),
    ) {
        // the same width for each, so no word is ever squeezed out: 4 × 84 dp, less on a narrow screen
        val w = ((LocalConfiguration.current.screenWidthDp.dp - 32.dp) / 4).coerceAtMost(84.dp)
        val shape = Oc.round(18.dp)
        Row(Modifier.clip(shape).background(c.surface).border(1.dp, c.border, shape).padding(horizontal = 6.dp, vertical = 4.dp)) {
            @Composable fun item(label: String, ic: ImageVector, onClick: () -> Unit) {
                Column(Modifier.width(w).tap(scale = 0.97f, onClick = onClick).padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Ico(ic, tint = c.text, size = 20.dp)
                    Spacer(Modifier.height(6.dp))
                    Txt(label, size = 12.5.sp, maxLines = 1)
                }
            }
            bar.copy?.let { cp -> item("Copy", Ic.Copy) { cp(); bar.hide(); copiedNote() } }
            if (bar.copy != null) {
                item("Reply", Ic.Reply) { selected(onReply) }
                item("Listen", Ic.Volume) { selected(onRead) }
            }
            bar.selectAll?.let { sa -> item("Everything", Ic.IBeam) { sa() } }
        }
    }
}
