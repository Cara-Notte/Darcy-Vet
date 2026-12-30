package darcy.veterinary.presentation.desktop.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.theme.DarcyPalette
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import kotlin.math.roundToInt

private val Block = 4.dp
private val RingGap = 2.dp
private val RingWidth = 3.dp

/** Blocks, boxes and rows have square corners. */
internal val ControlShape: Shape = RectangleShape

/** For buttons: a rectangle without its four corners, each one block of 4 dp in whole real pixels. */
val PixelShape: Shape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(Path().apply { addStepped(size.toRect(), density.wholePixels(Block)) })
}

/** At least one, so that a thin line never disappears. */
internal fun Density.wholePixels(length: Dp): Float = length.toPx().roundToInt().coerceAtLeast(1).toFloat()

private fun Path.addStepped(area: Rect, wanted: Float) {
    val block = minOf(wanted, area.width / 2, area.height / 2)
    if (block <= 0f) return addRect(area)
    with(area) {
        moveTo(left + block, top)
        lineTo(right - block, top)
        lineTo(right - block, top + block)
        lineTo(right, top + block)
        lineTo(right, bottom - block)
        lineTo(right - block, bottom - block)
        lineTo(right - block, bottom)
        lineTo(left + block, bottom)
        lineTo(left + block, bottom - block)
        lineTo(left, bottom - block)
        lineTo(left, top + block)
        lineTo(left + block, top + block)
        close()
    }
}

/** A frame around this area that begins [inner] outside its edge and ends [outer] outside it. Inside it when negative. */
internal fun DrawScope.drawFrame(color: Color, inner: Float, outer: Float, stepped: Boolean) {
    val block = if (stepped) wholePixels(Block) else 0f
    val frame = Path().apply {
        fillType = PathFillType.EvenOdd
        addStepped(size.toRect().inflate(outer), block)
        addStepped(size.toRect().inflate(inner), block)
    }
    drawPath(frame, color)
}

/** An outline of [width] just inside the edge, in whole real pixels. */
internal fun Modifier.frame(color: Color, width: Dp, stepped: Boolean = false): Modifier = drawWithContent {
    drawContent()
    drawFrame(color, -wholePixels(width), 0f, stepped)
}

/** Set where a control still has the keyboard of its window but another one, over it, has taken over. */
internal val LocalNoFocusRing: ProvidableCompositionLocal<Boolean> = compositionLocalOf { false }

/**
 * A ring around a control while it has keyboard focus, and between them a gap of the opposite colour. One of the two
 * always shows, whether the control stands on white, black, amber or red. [stepped] follows [PixelShape].
 * Put it before the modifier that makes the control focusable.
 *
 * [inside] draws it within the control, for one that reaches the window's edge. [colors] are those the control stands
 * on, when they are not the ones around it.
 *
 * It also keeps Enter and Space from a control that is out of view: see [showBeforePress]. Not with [typing], for a
 * text box, which has its own use for both.
 */
@Composable
internal fun Modifier.focusRing(
    stepped: Boolean = false,
    inside: Boolean = false,
    colors: DarcyPalette = DarcyTheme.colors,
    typing: Boolean = false
): Modifier {
    // Read from focus itself: an interaction source misses focus that is given as the control appears.
    var focused by remember { mutableStateOf(false) }
    val hidden = LocalNoFocusRing.current
    val noticing = onFocusChanged { focused = it.isFocused }
    return (if (typing) noticing else noticing.showBeforePress()).drawWithContent {
        drawContent()
        if (focused && !hidden) {
            val gap = wholePixels(RingGap)
            val width = wholePixels(RingWidth)
            val start = if (inside) -(gap + width) else 0f
            drawFrame(colors.onStrong, start, start + gap, stepped)
            drawFrame(colors.textPrimary, start + gap, start + gap + width, stepped)
        }
    }
}
