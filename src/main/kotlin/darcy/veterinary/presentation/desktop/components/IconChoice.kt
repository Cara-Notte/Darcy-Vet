package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.pixel.PixelImage
import darcy.veterinary.presentation.desktop.pixel.PixelPicture
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.Inverted

private val TileWidth = 132.dp
private val TileGap = 10.dp

/**
 * A grid of pictures with a word under each, of which one is picked. Tab goes in and out of it as a whole, the arrow
 * keys go from one picture to the next, and Enter or Space picks.
 */
@Composable
fun <T> IconChoice(
    options: List<T>,
    selected: T?,
    picture: (T) -> PixelPicture,
    label: (T) -> String,
    onSelect: (T) -> Unit
) {
    val tiles = remember(options.size) { List(options.size) { FocusRequester() } }
    // Where Tab comes in: what was last used, or else what is picked.
    var used by remember(options) { mutableStateOf<Int?>(null) }
    val times = LocalClickTimes.current
    // The tiles of which only a part shows, at the edge of what scrolls.
    val cut = remember(options.size) { BooleanArray(options.size) }
    val entry = used ?: options.indexOf(selected).coerceAtLeast(0)

    BoxWithConstraints(Modifier.selectableGroup()) {
        val columns = if (!constraints.hasBoundedWidth) options.size.coerceAtLeast(1) else {
            ((maxWidth + TileGap) / (TileWidth + TileGap)).toInt().coerceAtLeast(1)
        }
        val byArrows = Modifier.onPreviewKeyEvent { event ->
            val step = when (event.key) {
                Key.DirectionLeft -> -1
                Key.DirectionRight -> 1
                Key.DirectionUp -> -columns
                Key.DirectionDown -> columns
                else -> return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyDown && entry + step in options.indices) {
                used = entry + step
                tiles[entry + step].requestFocus()
            }
            true
        }
        Column(byArrows, verticalArrangement = Arrangement.spacedBy(TileGap)) {
            options.withIndex().chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(TileGap)) {
                    row.forEach { (index, option) ->
                        Tile(
                            picture(option), label(option), option == selected,
                            Modifier.focusRequester(tiles[index])
                                .onFocusChanged { if (it.isFocused) used = index }
                                // Asked at the moment focus moves, so an arrow key can open the next tile first.
                                .focusProperties { canFocus = index == (used ?: options.indexOf(selected).coerceAtLeast(0)) }
                                .onGloballyPositioned { cut[index] = it.boundsInWindow().height < it.size.height }
                                // Before the press is heard by the tile, which takes the keyboard with it. So a click
                                // leaves the keyboard on what was clicked, and the arrows go on from there.
                                .pointerInput(index) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent(PointerEventPass.Initial)
                                            if (event.type == PointerEventType.Press) used = index
                                        }
                                    }
                                }
                        ) {
                            used = index
                            // Taking the keyboard scrolls a cut tile into view, which puts another under the mouse.
                            // A second click must not pick that one.
                            if (cut[index]) times.closing = times.last
                            onSelect(option)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Tile(picture: PixelPicture, label: String, selected: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    val colors = DarcyTheme.colors
    Box(
        modifier.width(TileWidth).block(if (selected) colors.strong else colors.quiet, enabled = true)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
    ) {
        Inverted(selected) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PixelImage(picture, 64.dp, null)
                Text(
                    label,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.caption
                )
            }
            // So that a picked one is not only told by its colour.
            if (selected) Tick(Modifier.align(Alignment.TopEnd).padding(8.dp))
        }
    }
}
