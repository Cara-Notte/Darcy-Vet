package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.v2.ScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.LocalMotion
import darcy.veterinary.presentation.desktop.theme.MOTION_MILLIS

// Room for the focus ring, which sits outside a control and would otherwise be cut off.
private val RingRoom = 6.dp
private val BarWidth = 12.dp
private val Room = PaddingValues(start = RingRoom, top = RingRoom, end = RingRoom + BarWidth + 6.dp, bottom = RingRoom)

/**
 * A column that scrolls, with a scrollbar that shows whenever there is more than fits. [centered] is both ways.
 * [edgeToEdge] is for parts that reach both edges, keep their own room and follow each other without a gap.
 * [keys] is for a page with nothing of its own to focus: see [scrollsByKeys].
 */
@Composable
fun ScrollArea(
    modifier: Modifier = Modifier,
    centered: Boolean = false,
    state: ScrollState = rememberScrollState(),
    edgeToEdge: Boolean = false,
    keys: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val alignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    Box(modifier) {
        Column(
            Modifier
                .fillMaxSize()
                .then(
                    if (!keys) Modifier else Modifier.scrollsByKeys(
                        state,
                        viewport = { state.viewportSize },
                        toStart = { state.dispatchRawDelta(-state.maxValue.toFloat()) },
                        toEnd = { state.dispatchRawDelta(state.maxValue.toFloat()) }
                    )
                )
                .verticalScroll(state)
                .padding(if (edgeToEdge) PaddingValues() else Room),
            verticalArrangement = Arrangement.spacedBy(
                if (edgeToEdge) 0.dp else 16.dp, if (centered) Alignment.CenterVertically else Alignment.Top
            ),
            horizontalAlignment = alignment,
            content = content
        )
        Scrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd))
    }
}

/**
 * While there is more than fits, one stop for Tab, at which the arrows, Page Up, Page Down, Home and End scroll. No
 * stop while all of it fits. For what would otherwise have parts that no stop brings into view. Only while the area
 * itself has the keyboard: keys that come up from something in it must not take that out of view, where Enter would
 * still press it.
 */
@Composable
private fun Modifier.scrollsByKeys(
    state: ScrollableState,
    viewport: () -> Int,
    toStart: () -> Unit,
    toEnd: () -> Unit
): Modifier {
    val scrolls by remember(state) { derivedStateOf { state.canScrollForward || state.canScrollBackward } }
    if (!scrolls) return this
    val step = with(LocalDensity.current) { KeyStep.toPx() }
    var isOwn by remember { mutableStateOf(false) }
    return focusRing(inside = true)
        // Of the stop below, which is this area itself: true for it, and false while something in it has the keyboard.
        .onFocusChanged { isOwn = it.isFocused }
        .onKeyEvent { event ->
            if (!isOwn) return@onKeyEvent false
            val page = viewport() * PAGE_PART
            val scroll: () -> Unit = when (event.key) {
                Key.DirectionUp -> ({ state.dispatchRawDelta(-step) })
                Key.DirectionDown -> ({ state.dispatchRawDelta(step) })
                Key.PageUp -> ({ state.dispatchRawDelta(-page) })
                Key.PageDown -> ({ state.dispatchRawDelta(page) })
                Key.MoveHome -> toStart
                Key.MoveEnd -> toEnd
                else -> return@onKeyEvent false
            }
            if (event.type == KeyEventType.KeyDown) scroll()
            true
        }
        .focusable()
}

private val KeyStep = 48.dp

/** Of what is in view, so that a line stays to read on from. */
private const val PAGE_PART = 0.9f

private const val FAR = 1_000_000

/** A column no taller than [maxHeight], scrolling beyond that. With no limit it is only a column. */
@Composable
fun LimitedScroll(maxHeight: Dp, content: @Composable ColumnScope.() -> Unit) {
    val spacing = Arrangement.spacedBy(8.dp)
    if (maxHeight == Dp.Unspecified) {
        Column(verticalArrangement = spacing, content = content)
        return
    }
    // Only for lines to read, so the keys are what reaches those that are cut off.
    val state = rememberScrollState()
    Box(Modifier.heightIn(max = maxHeight)) {
        Column(
            Modifier
                .scrollsByKeys(
                    state,
                    viewport = { state.viewportSize },
                    toStart = { state.dispatchRawDelta(-state.maxValue.toFloat()) },
                    toEnd = { state.dispatchRawDelta(state.maxValue.toFloat()) }
                )
                .verticalScroll(state)
                .padding(end = BarWidth + 6.dp),
            verticalArrangement = spacing,
            content = content
        )
        // Sized after the lines, so that a short list stays short.
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            Scrollbar(rememberScrollbarAdapter(state), Modifier)
        }
    }
}

/**
 * [ScrollArea] for a list that may be long. [edgeToEdge] is for rows that keep their own room and draw their own lines.
 * [keys] is for a list whose rows have nothing to focus.
 */
@Composable
fun LazyScrollArea(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    edgeToEdge: Boolean = false,
    keys: Boolean = false,
    content: LazyListScope.() -> Unit
) {
    Box(modifier) {
        CompositionLocalProvider(LocalListState provides state) {
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize().then(
                    if (!keys) Modifier else Modifier.scrollsByKeys(
                        state,
                        viewport = { state.layoutInfo.viewportSize.height },
                        toStart = { state.requestScrollToItem(0) },
                        // Far past the last one's top, which the list brings back to its very end.
                        toEnd = { state.requestScrollToItem((state.layoutInfo.totalItemsCount - 1).coerceAtLeast(0), FAR) }
                    )
                ),
                contentPadding = if (edgeToEdge) PaddingValues() else Room,
                verticalArrangement = Arrangement.spacedBy(if (edgeToEdge) 0.dp else 12.dp),
                content = content
            )
        }
        Scrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd))
    }
}

/** Wider and darker than the standard one, which is hard to see in either mode. */
@Composable
private fun Scrollbar(adapter: ScrollbarAdapter, modifier: Modifier) {
    val colors = DarcyTheme.colors
    VerticalScrollbar(
        adapter = adapter,
        modifier = modifier.fillMaxHeight().width(BarWidth),
        style = LocalScrollbarStyle.current.copy(
            thickness = BarWidth,
            shape = RectangleShape,
            hoverDurationMillis = if (LocalMotion.current) MOTION_MILLIS else 0,
            unhoverColor = colors.textMuted,
            hoverColor = colors.textPrimary
        )
    )
}
