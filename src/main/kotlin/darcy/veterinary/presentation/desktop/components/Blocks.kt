package darcy.veterinary.presentation.desktop.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.LocalMotion
import darcy.veterinary.presentation.desktop.theme.MOTION_MILLIS
import darcy.veterinary.presentation.desktop.theme.NextPalette
import kotlin.math.roundToInt

private const val VISIT_STEPS = 4

/** How many of the unnamed blocks are filled, so that a test can tell. */
internal val StepsFilled = SemanticsPropertyKey<Int>("StepsFilled")

/** Which of the named blocks are filled, so that a test can tell. */
internal val NamedStepsFilled = SemanticsPropertyKey<List<Boolean>>("NamedStepsFilled")

/**
 * How far a visit is, as four blocks of which [done] are filled. Say the state in words beside it, or give the
 * [names] of the steps, which then stand under the blocks, with the [current] one, counted from 0, in bold.
 * [quiet] is for a visit that is over. [filled] says which of the named ones are filled when that isn't the first
 * [done]. With [wide] the named ones share all the width there is.
 */
@Composable
fun VisitBlocks(
    done: Int,
    onAmber: Boolean = false,
    names: List<String>? = null,
    current: Int? = null,
    quiet: Boolean = false,
    filled: List<Boolean>? = null,
    wide: Boolean = false
) {
    val named = names?.let { all -> filled ?: List(all.size) { it < done } }
    val colors = if (onAmber) NextPalette else DarcyTheme.colors
    val counted = if (named == null) {
        Modifier.semantics { set(StepsFilled, done) }
    } else {
        Modifier.semantics { set(NamedStepsFilled, named) }
    }
    Row(counted.then(if (wide) Modifier.fillMaxWidth() else Modifier), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(names?.size ?: VISIT_STEPS) { index ->
            if (names == null) {
                Block(index < done, if (quiet) colors.textMuted else colors.strong, colors.border, Modifier.width(30.dp))
            } else {
                val width = if (wide) Modifier.weight(1f) else Modifier.width(IntrinsicSize.Max).widthIn(min = 64.dp)
                Column(width, Arrangement.spacedBy(6.dp)) {
                    Block(checkNotNull(named)[index], colors.strong, colors.border, Modifier.fillMaxWidth())
                    Text(
                        names[index],
                        // Selected is how a screen reader hears which step it is.
                        Modifier.padding(end = 8.dp).semantics { selected = index == current },
                        color = colors.textPrimary,
                        fontWeight = if (index == current) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.caption
                    )
                }
            }
        }
    }
}

/** Fills from the left when its step is done while it is on screen. */
@Composable
private fun Block(
    filled: Boolean,
    on: Color,
    off: Color,
    modifier: Modifier
) {
    val part by animateFloatAsState(
        if (filled) 1f else 0f,
        if (LocalMotion.current) tween(MOTION_MILLIS, easing = LinearEasing) else snap()
    )
    Spacer(
        modifier.height(12.dp).drawBehind {
            drawRect(off)
            drawRect(on, size = size.copy(width = (size.width * part).roundToInt().toFloat()))
        }
    )
}
