package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Of what could show of a control, how much has to for a press to be meant for it. */
private const val SEEN_PART = 0.5f

private const val MOST_TRIES = 3

private val PressKeys = setOf(Key.Enter, Key.NumPadEnter, Key.Spacebar)

/**
 * What has the keyboard keeps it when it is scrolled away by the wheel or a key. Enter or Space would then press what
 * nobody sees, and some of that can't be taken back. So the first press only brings it back into view, however long the
 * key is held, and the next one presses it. What is in view, also when an edge cuts a part of it, is pressed at once.
 * Only for the control itself, not for what is in it. Put it before the modifier that makes the control focusable.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.showBeforePress(): Modifier {
    val scope = rememberCoroutineScope()
    val list = LocalListState.current
    val press = remember(scope, list) { UnseenPress(scope, list) }
    return onFocusChanged { press.focused(it.isFocused) }
        .bringIntoViewRequester(press.view)
        .onGloballyPositioned { press.place = it }
        .onPreviewKeyEvent { press.takes(it) }
}

@OptIn(ExperimentalFoundationApi::class)
private class UnseenPress(private val scope: CoroutineScope, private val list: LazyListState?) {
    val view = BringIntoViewRequester()
    var place: LayoutCoordinates? = null

    private val held = EnterKey()

    private var hasKeyboard = false

    /** Which row was on top, and how far it was scrolled, when the control got the keyboard. */
    private var listPlace: Pair<Int, Int>? = null

    /** The key that was last pressed here, and whether that press only showed the control. */
    private var pressed: Key? = null
    private var onlyShows = false

    /** What shows of a control that stayed as it was when it was brought into view, so that it is not out of reach. */
    private var best: Size? = null

    fun focused(now: Boolean) {
        if (now && !hasKeyboard) listPlace = list?.let { it.firstVisibleItemIndex to it.firstVisibleItemScrollOffset }
        hasKeyboard = now
    }

    /** Whether the control must not hear of [event]. */
    fun takes(event: KeyEvent): Boolean {
        if (!hasKeyboard || event.key !in PressKeys) return false
        when (event.type) {
            KeyEventType.KeyDown -> {
                // Asked each time, as it also counts the repeats of a held key.
                val isNew = held.isNewPress()
                if (isNew || event.key != pressed) {
                    pressed = event.key
                    onlyShows = !isSeen()
                    if (onlyShows) show()
                }
                return onlyShows
            }
            KeyEventType.KeyUp -> {
                held.letGo()
                return event.key == pressed && onlyShows
            }
            else -> return false
        }
    }

    private fun show() {
        scope.launch {
            // A list doesn't know how far a row is that it no longer draws, so first to where it was.
            if (shown()?.isEmpty() == true) listPlace?.let { (row, offset) -> list?.scrollToItem(row, offset) }
            val before = shown()
            repeat(MOST_TRIES) {
                view.bringIntoView()
                if (shown() == place?.size?.toSize()) return@launch
            }
            best = before.takeIf { it == shown() }
        }
    }

    private fun shown(): Size? = place?.takeIf { it.isAttached }?.boundsInWindow()?.size

    private fun isSeen(): Boolean {
        // Not placed yet: nothing is known to be wrong.
        val control = place?.takeIf { it.isAttached } ?: return true
        val shown = shown() ?: return true
        if (shown.isEmpty()) return false
        val most = best
        if (most != null && !most.isEmpty() && shown.width >= most.width - 1 && shown.height >= most.height - 1) return true
        // A control higher than what it scrolls in can never show all of itself.
        var width = control.size.width
        var height = control.size.height
        var around = control.parentLayoutCoordinates
        while (around != null) {
            width = minOf(width, around.size.width)
            height = minOf(height, around.size.height)
            around = around.parentLayoutCoordinates
        }
        return shown.width >= width * SEEN_PART && shown.height >= height * SEEN_PART
    }
}

/** The list that what is in it scrolls with. */
internal val LocalListState: ProvidableCompositionLocal<LazyListState?> = staticCompositionLocalOf { null }

/** When something in this is brought into view, all of this is. For a row whose button says nothing without the rest. */
internal fun Modifier.showsWhole(): Modifier = this then ShowsWhole

private data object ShowsWhole : ModifierNodeElement<ShowsWholeNode>() {
    override fun create() = ShowsWholeNode()
    override fun update(node: ShowsWholeNode) = Unit
}

private class ShowsWholeNode : Modifier.Node(), BringIntoViewModifierNode {
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) =
        bringIntoView { requireLayoutCoordinates().size.toSize().toRect() }
}
