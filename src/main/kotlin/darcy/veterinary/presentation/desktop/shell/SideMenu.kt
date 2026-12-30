package darcy.veterinary.presentation.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import darcy.veterinary.presentation.desktop.access.LocalLocked
import darcy.veterinary.presentation.desktop.components.ControlHeight
import darcy.veterinary.presentation.desktop.components.PixelShape
import darcy.veterinary.presentation.desktop.components.Tooltip
import darcy.veterinary.presentation.desktop.components.focusRing
import darcy.veterinary.presentation.desktop.pixel.PICTURE_PIXELS
import darcy.veterinary.presentation.desktop.pixel.PixelIcon
import darcy.veterinary.presentation.desktop.pixel.PixelIconImage
import darcy.veterinary.presentation.desktop.pixel.PixelImage
import darcy.veterinary.presentation.desktop.pixel.Pomeranian
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.Inverted
import darcy.veterinary.presentation.desktop.theme.NextPalette
import darcy.veterinary.presentation.desktop.theme.OnMenu

private val MenuWidth = 226.dp

/** Holds a name of two lines, so the entries stay where they are with a short name, or without one. */
private val NameHeight = 124.dp
private val EntryHeight = 52.dp

private val DogSize = 128.dp
private val BubbleWidth = 198.dp
private val Edge = 14.dp
private val Foot = 22.dp
private val BubbleGap = 16.dp

/** The clinic's name, the four sections, and below them the lock and the Pomeranian with what it has to say. */
@Composable
internal fun SideMenu(
    clinicName: String,
    current: MenuItem,
    sentence: String?,
    onOpen: (MenuItem) -> Unit,
    onLock: () -> Unit
) {
    val strings = LocalStrings.current

    OnMenu {
        Column(Modifier.width(MenuWidth).fillMaxHeight().background(DarcyTheme.colors.background).padding(end = 4.dp)) {
            Box(Modifier.fillMaxWidth().heightIn(min = NameHeight).padding(start = 22.dp, top = 28.dp, end = 16.dp, bottom = 12.dp)) {
                if (clinicName.isNotEmpty()) MenuName(clinicName)
            }
            MenuItem.entries.forEach { item ->
                MenuEntry(item.icon, strings.menuName(item), selected = item == current) { onOpen(item) }
            }
            // Nothing about the page is said while it is hidden.
            MenuFoot(sentence.takeUnless { LocalLocked.current }, onLock, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

/** At most 3 lines, in smaller letters when it is long. What still doesn't fit is cut, and shown whole in a tooltip. */
@Composable
private fun MenuName(name: String) {
    val large = DarcyTheme.pixelType.clinic
    val small = DarcyTheme.pixelType.small
    val measurer = rememberTextMeasurer()

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = Constraints(maxWidth = constraints.maxWidth)
        fun fits(style: TextStyle) = !measurer.measure(
            name, style, overflow = TextOverflow.Ellipsis, maxLines = 3, constraints = width
        ).hasVisualOverflow

        val fitsLarge = fits(large)
        val text: @Composable () -> Unit = {
            Text(name, style = if (fitsLarge) large else small, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (fitsLarge || fits(small)) text() else Tooltip(name, content = text)
    }
}

/** The current section is a block of amber to both edges, which shows without its colour too, and is bold. */
@Composable
private fun MenuEntry(icon: PixelIcon, text: String, selected: Boolean, onSelect: () -> Unit) {
    val colors = if (selected) NextPalette else DarcyTheme.colors
    val color = if (selected) colors.onNext else colors.textPrimary

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = EntryHeight)
            // Inside, as there is nothing beside the menu's left edge to draw on.
            .focusRing(inside = true, colors = colors)
            .then(if (selected) Modifier.background(colors.next) else Modifier)
            .selectable(selected, role = Role.Tab, onClick = onSelect)
            .padding(start = 22.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PixelIconImage(icon, null, color)
        Text(text, color = color, fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold)
    }
}

/**
 * The Pomeranian bottom left, the lock beside it and the bubble above. In a low window the bubble goes first, and
 * then the Pomeranian gets smaller, by whole multiples of its pixels.
 */
@Composable
private fun MenuFoot(sentence: String?, onLock: () -> Unit, modifier: Modifier) {
    SubcomposeLayout(modifier) { constraints ->
        fun part(part: Part, size: Constraints, content: @Composable () -> Unit) =
            subcompose(part, content).single().measure(size)

        val lock = part(Part.LOCK, Constraints()) { LockButton(onLock) }
        val room = constraints.maxHeight - Foot.roundToPx()
        val largest = (DogSize.roundToPx() / PICTURE_PIXELS).coerceAtLeast(1)
        val times = (room / PICTURE_PIXELS).coerceIn(1, largest)
        val dogSize = times * PICTURE_PIXELS
        // The white one in both modes, as the menu is black in both.
        val dog = part(Part.DOG, Constraints.fixed(dogSize, dogSize)) {
            PixelImage(Pomeranian, DogSize, description = null)
        }
        val bubbleSize = Constraints(maxWidth = BubbleWidth.roundToPx())
        // How high it would be is asked of one that is never shown. A bubble that is only left unplaced would still
        // be read out by a screen reader.
        val fits = sentence != null && times == largest && dogSize + BubbleGap.roundToPx() + part(Part.MEASURE, bubbleSize) {
            Box(Modifier.clearAndSetSemantics {}) { SpeechBubble(sentence) }
        }.height <= room
        val bubble = if (fits) part(Part.BUBBLE, bubbleSize) { SpeechBubble(checkNotNull(sentence)) } else null

        layout(constraints.maxWidth, constraints.maxHeight) {
            dog.place(Edge.roundToPx(), room - dogSize)
            lock.place(constraints.maxWidth - 8.dp.roundToPx() - lock.width, room - lock.height)
            bubble?.place(Edge.roundToPx(), room - dogSize - BubbleGap.roundToPx() - bubble.height)
        }
    }
}

private enum class Part { LOCK, DOG, MEASURE, BUBBLE }

/** White in both modes. A screen reader reads it when it gets there, and is not told of each change. */
@Composable
private fun SpeechBubble(sentence: String) {
    Inverted {
        val colors = DarcyTheme.colors
        Column {
            Text(
                sentence,
                Modifier.widthIn(max = BubbleWidth).fillMaxWidth().clip(PixelShape).background(colors.background)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium
            )
            // Its tail, down to the Pomeranian.
            Box(Modifier.padding(start = 40.dp).size(12.dp).background(colors.background))
        }
    }
}

@Composable
private fun LockButton(onLock: () -> Unit) {
    Column(
        Modifier.widthIn(min = ControlHeight).heightIn(min = ControlHeight).focusRing()
            .clickable(role = Role.Button, onClick = onLock).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        PixelIconImage(PixelIcon.LOCK, null, DarcyTheme.colors.textPrimary)
        Text(LocalStrings.current.lockNow, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

private val MenuItem.icon: PixelIcon
    get() = when (this) {
        MenuItem.TODAY -> PixelIcon.TODAY
        MenuItem.PETS -> PixelIcon.PETS
        MenuItem.REPORTS -> PixelIcon.REPORTS
        MenuItem.SETTINGS -> PixelIcon.SETTINGS
    }

private fun Strings.menuName(item: MenuItem): String = when (item) {
    MenuItem.TODAY -> menuToday
    MenuItem.PETS -> menuPets
    MenuItem.REPORTS -> menuReports
    MenuItem.SETTINGS -> menuSettings
}
