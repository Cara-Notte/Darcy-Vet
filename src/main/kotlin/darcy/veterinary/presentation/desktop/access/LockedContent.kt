package darcy.veterinary.presentation.desktop.access

import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ContextMenuRepresentation
import androidx.compose.foundation.ContextMenuState
import androidx.compose.foundation.LocalContextMenuRepresentation
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics

/** True while locked. Every dialog and suggestion list stays away while it is. */
val LocalLocked: ProvidableCompositionLocal<Boolean> = compositionLocalOf { false }

/**
 * Keeps [content] and all it remembers, but neither draws it, nor lets it be read, clicked or typed in, while
 * [locked]. Dialogs are windows of their own, so they look at [LocalLocked] themselves.
 */
@Composable
fun LockedContent(locked: Boolean, content: @Composable () -> Unit) {
    val menus = LocalContextMenuRepresentation.current
    CompositionLocalProvider(
        // Also while something around this is locked.
        LocalLocked provides (locked || LocalLocked.current),
        LocalContextMenuRepresentation provides if (locked) NoMenu else menus
    ) {
        Box(
            Modifier
                // Not placed, so there is nothing to draw, click or reach with Tab.
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) { if (!locked) placeable.place(0, 0) }
                }
                .then(if (locked) Modifier.clearAndSetSemantics {} else Modifier)
                // A box that was being typed in may still have the keyboard.
                .onPreviewKeyEvent { locked }
        ) {
            content()
        }
    }
}

/** In place of the right-click menu of a text box, which is also a window of its own. */
private object NoMenu : ContextMenuRepresentation {
    @Composable
    override fun Representation(state: ContextMenuState, items: () -> List<ContextMenuItem>) = Unit
}
