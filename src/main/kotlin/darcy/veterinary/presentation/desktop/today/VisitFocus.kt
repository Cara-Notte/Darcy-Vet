package darcy.veterinary.presentation.desktop.today

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged

/** What of a visit can have the keyboard: the whole of its row or block, or the button in it. */
internal data class VisitPlace(val visitId: String, val isButton: Boolean)

/**
 * Lets the keyboard go along with a visit between its row and the block on top, whether it was pressed or the clock
 * moved it. Otherwise it would be lost with what is taken away, or stay behind on another visit.
 */
internal class VisitFocus {
    private val requesters = mutableMapOf<VisitPlace, FocusRequester>()
    private var current: VisitPlace? = null
    private var onTop: String? = null

    /** Where the keyboard was when its visit began to move. */
    var moving: VisitPlace? = null
        private set

    /** Before the old place is taken away, so while composing. */
    fun top(visitId: String?) {
        moving = current?.takeIf { visitId != onTop && it.visitId in listOf(visitId, onTop) }
        onTop = visitId
    }

    fun arrive(place: VisitPlace) {
        moving = null
        requesters[place]?.requestFocus()
    }

    fun Modifier.place(visitId: String, isButton: Boolean): Modifier {
        val place = VisitPlace(visitId, isButton)
        return focusRequester(requesters.getOrPut(place) { FocusRequester() })
            .onFocusChanged { if (it.isFocused) current = place else if (current == place) current = null }
    }
}

@Composable
internal fun rememberVisitFocus(top: String?): VisitFocus {
    val focus = remember { VisitFocus() }
    remember(top) { focus.top(top) }
    return focus
}
