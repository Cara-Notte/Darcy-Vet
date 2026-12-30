package darcy.veterinary.presentation.desktop.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp

/** What Windows itself counts as a double-click unless it is changed. */
private const val DOUBLE_CLICK_MILLIS = 500L

/** How far the second click may be from the first. Wider than Windows has it, for a hand that isn't steady. */
private val DoubleClickArea = 16.dp

/** Less than it takes to let go of one button and press another one on purpose. */
private const val TOO_SOON_MILLIS = 180L

/** When a mouse button was last used. Shared, because a click in one place can make another one appear. */
class ClickTimes {
    internal var last: Long? = null

    /** Where in the window that was. */
    internal var place: Offset? = null

    /** The click that made something go away, such as a menu. What was behind it must not get the second one. */
    internal var closing: Long? = null
        set(value) {
            field = value
            closingPlace = place
        }
    internal var closingPlace: Offset? = null
        private set
}

val LocalClickTimes: ProvidableCompositionLocal<ClickTimes> = staticCompositionLocalOf { ClickTimes() }

/**
 * Keeps the second click of a double-click away from what the first one made appear.
 *
 * [shown] says what is showing now, such as the step. When it changes, or when this has just appeared, mouse
 * presses inside are ignored for as long as a double-click takes. Clicking on and on in the same place makes that
 * longer. Presses elsewhere don't.
 * The time comes from the clicks themselves, so nothing waits. The keyboard is not affected.
 */
@Composable
fun Modifier.ignoreSecondClick(shown: () -> Any?): Modifier {
    val times = LocalClickTimes.current
    val current by rememberUpdatedState(shown)
    val guard = remember(times) { SecondClickGuard(times) { current() } }
    val nowShown = shown()
    SideEffect { guard.show(nowShown) }

    return pressesInWindow(guard) { inWindow ->
        awaitPointerEventScope {
            while (true) {
                // First on the way in, before anything inside sees the event.
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val isClick = event.type == PointerEventType.Press || event.type == PointerEventType.Release
                val at = event.changes.first().uptimeMillis
                val place = inWindow(event.changes.first().position)
                if (isClick && guard.blocks(event.type, at, place, DoubleClickArea.toPx())) event.changes.forEach { it.consume() }
                // Then on the way out, so that the check above still saw the click before this one.
                awaitPointerEvent(PointerEventPass.Main)
                if (isClick) {
                    times.last = at
                    times.place = place
                }
            }
        }
    }
}

/** [pointerInput] that can tell where in the window something is. */
@Composable
private fun Modifier.pressesInWindow(
    key: Any,
    block: suspend PointerInputScope.(inWindow: (Offset) -> Offset) -> Unit
): Modifier {
    val here = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return onGloballyPositioned { here[0] = it }.pointerInput(key) {
        block { place -> here[0]?.takeIf { it.isAttached }?.localToWindow(place) ?: place }
    }
}

private fun isNear(one: Offset?, other: Offset?, area: Float): Boolean =
    one != null && other != null && (one - other).getDistance() <= area

/**
 * For a button that must never be pressed by accident, such as the one that takes the money. Ignored are:
 * - the second click of a double-click, which is near the one before it,
 * - a press that comes sooner after a click elsewhere than a hand can get here on purpose,
 * - a press within half a second after the button appeared or moved.
 *
 * An ignored press doesn't count as a click itself, so that pressing again soon works. The keyboard is not affected.
 */
@Composable
internal fun Modifier.onlyFirstClick(): Modifier {
    val times = LocalClickTimes.current
    val guard = remember(times) { FirstClickGuard(times) }
    val moving = remember { MovingLines(countsAppearing = true) }
    return ignoreClickAfterMoving(emptyList(), moving)
        .onGloballyPositioned {
            val corner = it.positionInWindow()
            moving.place("left", corner.x)
            moving.place("top", corner.y)
        }
        .pressesInWindow(guard) { inWindow ->
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type != PointerEventType.Press && event.type != PointerEventType.Release) continue
                    val change = event.changes.first()
                    val place = inWindow(change.position)
                    if (guard.blocks(event.type, change.uptimeMillis, place, DoubleClickArea.toPx(), change.isConsumed)) {
                        event.changes.forEach { it.consume() }
                    }
                }
            }
        }
}

private class FirstClickGuard(private val times: ClickTimes) {
    /** The last click that was not ignored here, and where. */
    private var before: Long? = null
    private var beforePlace: Offset? = null

    /** When the mouse was last used here without effect. */
    private var ignoredAt: Long? = null
    private var blocking = false

    /** [isIgnored] is for a press that something around this has ignored already. */
    fun blocks(type: PointerEventType, at: Long, place: Offset, area: Float, isIgnored: Boolean): Boolean {
        if (type == PointerEventType.Press) {
            if (times.last != ignoredAt) {
                before = times.last
                beforePlace = times.place
            }
            val since = before?.let { at - it }?.takeIf { it >= 0 }
            blocking = isIgnored || since != null &&
                (since < TOO_SOON_MILLIS || since < DOUBLE_CLICK_MILLIS && isNear(place, beforePlace, area))
        }
        if (blocking) ignoredAt = at
        return blocking
    }
}

/**
 * [action] for a button that opens something and closes it again, so that a double-click only does the first. The page
 * may also move under the mouse then, so for the second click everything within an [ignoreSecondClick] is off.
 */
@Composable
internal fun opensAndCloses(action: () -> Unit): () -> Unit {
    val times = LocalClickTimes.current
    return {
        times.closing = times.last
        action()
    }
}

/** Longer than it takes to press a button that was already aimed at. */
private const val AIMED_NANOS = 500_000_000L

/**
 * For a list that lines are added to by themselves. [lines] are what is on screen, from the top down. When one of
 * them has moved, mouse presses inside are ignored for half a second, as they were aimed at what was there before.
 * A press from before the move does nothing any more when it is let go. The keyboard is not affected.
 * For what moves them as a whole, give [moving] and put [tellsMoves] on what is moved.
 */
@Composable
internal fun Modifier.ignoreClickAfterMoving(lines: List<Any>, moving: MovingLines = remember { MovingLines() }): Modifier {
    SideEffect { moving.show(lines) }
    LaunchedEffect(moving.moves) {
        // From the first picture that shows them in their new place.
        val start = withFrameNanos { it }
        while (moving.ignores && withFrameNanos { it } - start < AIMED_NANOS) Unit
        moving.ignores = false
    }
    return pointerInput(moving) {
        awaitPointerEventScope {
            var movesAtPress = 0
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Press) movesAtPress = moving.moves
                val ignored = event.type == PointerEventType.Press && moving.ignores ||
                    event.type == PointerEventType.Release && moving.moves != movesAtPress
                if (ignored) event.changes.forEach { it.consume() }
            }
        }
    }
}

/** Tells [moving] when this [part] of the page gets another height on it, because of something above it. */
internal fun Modifier.tellsMoves(moving: MovingLines, part: String): Modifier =
    onGloballyPositioned { moving.place(part, it.positionInWindow().y) }

/** With [countsAppearing], what is there for the first time has also moved. */
internal class MovingLines(private val countsAppearing: Boolean = false) {
    private var shown: List<Any> = emptyList()
    private val places = mutableMapOf<String, Float>()

    /** Changes with each move, to count the time anew. */
    var moves by mutableIntStateOf(0)
        private set
    var ignores = false

    fun show(lines: List<Any>) {
        val hasMoved = shown.withIndex().any { (index, line) -> lines.indexOf(line) !in listOf(-1, index) }
        shown = lines
        if (hasMoved) moved()
    }

    fun place(part: String, y: Float) {
        val before = places.put(part, y)
        if (before == null && countsAppearing || before != null && before != y) moved()
    }

    private fun moved() {
        ignores = true
        moves++
    }
}

private object NothingYet

private class SecondClickGuard(private val times: ClickTimes, private val shown: () -> Any?) {
    private var seen: Any? = NothingYet

    /** The click that made the current content appear, or a later one that was ignored. */
    private var appearedAt: Long? = null
    private var appearedPlace: Offset? = null
    private var blocking = false

    fun show(content: Any?) {
        if (content == seen) return
        seen = content
        appearedAt = times.last
        appearedPlace = times.place
    }

    /** Whether a blocked click is one more in the same place. */
    private var goesOn = false

    fun blocks(type: PointerEventType, at: Long, place: Offset, area: Float): Boolean {
        if (type == PointerEventType.Press) {
            // Asked again here, because a fast click can come before the new content is drawn.
            show(shown())
            val causes = listOf(appearedAt to appearedPlace, times.closing to times.closingPlace)
                .filter { (time, _) -> time != null && at - time in 0 until DOUBLE_CLICK_MILLIS }
            blocking = causes.isNotEmpty()
            goesOn = causes.any { (_, where) -> isNear(place, where, area) }
        }
        if (blocking && goesOn) {
            appearedAt = at
            appearedPlace = place
        }
        return blocking
    }
}
