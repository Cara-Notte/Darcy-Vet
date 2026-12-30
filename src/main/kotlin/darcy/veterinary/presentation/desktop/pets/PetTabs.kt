package darcy.veterinary.presentation.desktop.pets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.components.focusRing
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.today.Line
import darcy.veterinary.presentation.desktop.today.PageStart

private val TabHeight = 56.dp

/**
 * The names of the three lists, of which the open one is a block. Tab goes in and out of the row as a whole and the
 * arrow keys go from one to the next, opening it. A screen reader hears which one is selected.
 */
@Composable
internal fun PetTabs(current: () -> PetTab, unpaid: Int, onSelect: (PetTab) -> Unit) {
    val strings = LocalStrings.current
    val colors = DarcyTheme.colors
    val places = remember { PetTab.entries.associateWith { FocusRequester() } }
    val byArrows = Modifier.onPreviewKeyEvent { event ->
        val step = when (event.key) {
            Key.DirectionLeft -> -1
            Key.DirectionRight -> 1
            else -> return@onPreviewKeyEvent false
        }
        val next = PetTab.entries.getOrNull(current().ordinal + step)
        if (event.type == KeyEventType.KeyDown && next != null) {
            onSelect(next)
            places.getValue(next).requestFocus()
        }
        true
    }

    Row(byArrows.selectableGroup().fillMaxWidth().padding(start = PageStart, top = 8.dp)) {
        PetTab.entries.forEach { each ->
            val selected = each == current()
            val name = when (each) {
                PetTab.NOTES -> strings.vetNotes
                PetTab.VISITS -> strings.visitsTitle
                PetTab.BILLS -> strings.billsTab(unpaid)
            }
            Box(
                Modifier.focusRequester(places.getValue(each))
                    // Asked at the moment focus moves, so an arrow key can open the next tab first.
                    .focusProperties { canFocus = each == current() }
                    .focusRing(inside = true)
                    .background(if (selected) colors.strong else colors.background)
                    .selectable(selected, role = Role.Tab) {
                        onSelect(each)
                        // As with the arrows, so that they go on from a clicked tab.
                        places.getValue(each).requestFocus()
                    }
                    .heightIn(min = TabHeight).padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(name, color = if (selected) colors.onStrong else colors.textPrimary, fontWeight = FontWeight.Bold)
            }
        }
    }
    Line()
}
