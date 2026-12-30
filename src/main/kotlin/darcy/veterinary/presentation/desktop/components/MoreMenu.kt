package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import darcy.veterinary.presentation.desktop.access.LocalLocked
import darcy.veterinary.presentation.desktop.theme.DarcyTheme

private val EntryHeight = 48.dp
private val MenuGap = 10.dp

/**
 * A button called [label] that opens a list of actions, by default a quiet one for those used rarely.
 * The keyboard starts on the first one. The arrow keys and Tab go round, Enter picks, Escape closes.
 * Closed by locking, so that nothing in it is on screen then or right after.
 */
@Composable
fun MoreMenu(
    label: String,
    entries: List<Pair<String, () -> Unit>>,
    modifier: Modifier = Modifier,
    /** For a menu that is a usual action, not a rare one. */
    strong: Boolean = false
) {
    val locked = LocalLocked.current
    val times = LocalClickTimes.current
    val button = remember { FocusRequester() }
    var open by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf(IntRect.Zero) }
    if (locked && open) open = false

    fun close() {
        open = false
        times.closing = times.last
        button.requestFocus()
    }

    // The button keeps this window's keyboard under the menu, where only the current line may look chosen.
    CompositionLocalProvider(LocalNoFocusRing provides open) {
        val placed = modifier.focusRequester(button)
            .onGloballyPositioned { anchor = it.boundsInWindow().roundToIntRect() }
        if (strong) StrongButton(label, { open = true }, modifier = placed)
        else QuietButton(label, { open = true }, modifier = placed)
    }
    if (!open || locked) return
    // As large as the window, so that it hears a click beside the menu itself, and can tell a second click.
    Popup(WholeWindow, onDismissRequest = ::close, properties = PopupProperties(focusable = true, dismissOnClickOutside = false)) {
        Box(
            Modifier.fillMaxSize()
                .ignoreSecondClick { open }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown()
                        // Only once it is let go: by then this click is the last one, and its place is what closed the
                        // menu, so that a second click there presses nothing behind.
                        waitForUpOrCancellation()
                        close()
                    }
                }
        ) {
            Entries(entries, anchor, onClose = ::close) { action ->
                // Pressed again before it was gone.
                if (open) {
                    close()
                    action()
                }
            }
        }
    }
}

@Composable
private fun Entries(entries: List<Pair<String, () -> Unit>>, anchor: IntRect, onClose: () -> Unit, onPick: (() -> Unit) -> Unit) {
    val colors = DarcyTheme.colors
    val lines = remember(entries.size) { List(entries.size) { FocusRequester() } }
    var current by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { lines.firstOrNull()?.requestFocus() }

    Column(
        Modifier.beside(anchor)
            // A click on the edge is not one beside the menu.
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }
            .onPreviewKeyEvent { event ->
                if (event.key == Key.Escape) {
                    if (event.type == KeyEventType.KeyDown) onClose()
                    return@onPreviewKeyEvent true
                }
                val step = when (event.key) {
                    Key.DirectionDown -> 1
                    Key.DirectionUp -> -1
                    Key.Tab -> if (event.isShiftPressed) -1 else 1
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown && entries.isNotEmpty()) {
                    current = (current + step).mod(entries.size)
                    lines[current].requestFocus()
                }
                true
            }
            .width(IntrinsicSize.Max).widthIn(min = 200.dp, max = 420.dp)
            .background(colors.surfaceStrong).frame(colors.textPrimary, 3.dp)
            .verticalScroll(rememberScrollState())
            .padding(12.dp)
    ) {
        entries.forEachIndexed { index, (text, action) ->
            Text(
                text,
                Modifier.fillMaxWidth().focusRing().focusRequester(lines[index])
                    .clickable(role = Role.Button) { onPick(action) }
                    .heightIn(min = EntryHeight).wrapContentHeight(Alignment.CenterVertically)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/** Under [anchor] and in line with its right edge, or above it when there is more room, and never outside the window. */
private fun Modifier.beside(anchor: IntRect): Modifier = layout { measurable, constraints ->
    val gap = MenuGap.roundToPx()
    val below = constraints.maxHeight - anchor.bottom - gap
    val above = anchor.top - gap
    val wanted = measurable.maxIntrinsicHeight(constraints.maxWidth)
    val under = wanted <= below || below >= above
    val menu = measurable.measure(
        constraints.copy(minWidth = 0, minHeight = 0, maxHeight = (if (under) below else above).coerceAtLeast(0))
    )
    layout(menu.width, menu.height) {
        menu.place(
            (anchor.right - menu.width).coerceIn(0, (constraints.maxWidth - menu.width).coerceAtLeast(0)),
            if (under) anchor.bottom + gap else anchor.top - gap - menu.height
        )
    }
}

private object WholeWindow : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize
    ): IntOffset = IntOffset.Zero
}
