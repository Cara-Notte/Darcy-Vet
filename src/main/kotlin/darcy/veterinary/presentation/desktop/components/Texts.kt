package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.LocalContentColor
import androidx.compose.material.LocalTextStyle
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.pixel.PixelGrid
import darcy.veterinary.presentation.desktop.pixel.drawGrid
import darcy.veterinary.presentation.desktop.theme.DarcyTheme

/** Text the clinic typed, cut with an ellipsis when it is too long for its line. */
@Composable
internal fun OneLine(
    text: String,
    modifier: Modifier = Modifier,
    weight: FontWeight? = null,
    color: Color = DarcyTheme.colors.textPrimary,
    style: TextStyle = LocalTextStyle.current
) {
    Text(
        text, modifier,
        color = color, fontWeight = weight, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis
    )
}

/** Text the clinic typed, cut after [maxLines], with all of [text] in a tooltip when it is. */
@Composable
internal fun CutLine(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = DarcyTheme.colors.textPrimary,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = 1,
    /** What is drawn, when that is [text] with something added. */
    shown: AnnotatedString = AnnotatedString(text)
) {
    var cut by remember { mutableStateOf(false) }
    Tooltip(text.takeIf { cut }, modifier) {
        Text(
            shown, color = color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
            onTextLayout = { cut = it.hasVisualOverflow }
        )
    }
}

/** An owner and their phone number on one line. The number keeps its place; a long name is what gets cut. */
@Composable
internal fun OwnerLine(name: String, phone: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OneLine(name, Modifier.weight(1f, fill = false), FontWeight.Bold)
        OneLine("· $phone", Modifier.widthIn(max = 260.dp), FontWeight.Bold)
    }
}

private val TickGrid = PixelGrid(
    """
    ........
    .......#
    ......##
    #....##.
    ##..##..
    .####...
    ..##....
    ........
    """
)

/** The mark of whatever is picked. */
@Composable
internal fun Tick(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Spacer(modifier.size(16.dp).drawBehind { drawGrid(TickGrid, color) })
}
