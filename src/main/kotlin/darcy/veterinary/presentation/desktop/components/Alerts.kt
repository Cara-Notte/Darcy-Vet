package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.material.LocalTextStyle
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.getTextLayoutResult
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.theme.DarcyTheme

private val AlertSides = 13.dp

/** An allergy or illness, white on red. Nothing else is a red block. */
@Composable
fun AlertBlock(text: String) = AlertBlock(text, maxLines = Int.MAX_VALUE, onLayout = {})

/**
 * An [AlertBlock] for [count] things in at most [maxLines]. [say] puts the first so many of them into words. When not
 * all fit, [more] says how many are left, and all of it is in a tooltip. A screen reader always has all of it.
 * [onCut] hears whether something is left out.
 */
@Composable
internal fun ShortAlert(count: Int, maxLines: Int, say: (Int) -> String, more: (Int) -> String, onCut: (Boolean) -> Unit = {}) {
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.copy(fontWeight = FontWeight.Bold)
    BoxWithConstraints {
        val sides = with(LocalDensity.current) { AlertSides.roundToPx() } * 2
        val room = Constraints(maxWidth = (constraints.maxWidth - sides).coerceAtLeast(0))
        // How many letters of a text fit, or null when all of it does.
        fun fitting(text: String): Int? = measurer.measure(text, style, maxLines = maxLines, constraints = room)
            .takeIf { it.hasVisualOverflow }?.let { it.getLineEnd(it.lineCount - 1, visibleEnd = true) }

        val whole = say(count)
        val shown = remember(whole, maxLines, room, style) { shortened(count, say, more, ::fitting) }
        val layout = remember { arrayOfNulls<TextLayoutResult>(1) }
        val block: @Composable () -> Unit = {
            AlertBlock(shown, maxLines, Modifier.clearAndSetSemantics {
                text = AnnotatedString(whole)
                getTextLayoutResult { results -> layout[0]?.let(results::add) ?: false }
            }) { layout[0] = it }
        }
        SideEffect { onCut(shown != whole) }
        if (shown == whole) block() else Tooltip(whole, content = block)
    }
}

/**
 * As many of [count] things as fit, and how many are left. [fitting] gives null when a text fits, or how many of its
 * letters do. It takes long for a long text, and there is no limit to what the clinic types. So all of it is laid out
 * once, and after that only what has about the length that fits, halving what is left to try each time.
 */
internal fun shortened(count: Int, say: (Int) -> String, more: (Int) -> String, fitting: (String) -> Int?): String {
    val whole = say(count)
    val room = fitting(whole) ?: return whole

    fun some(number: Int) = "${say(number)} ${more(count - number)}"
    // Those that are too long even without the number behind them are not tried.
    val short = largest(count - 1) { say(it).length <= room }
    val named = largest(short) { fitting(some(it)) == null }
    if (named > 0) return some(named)

    // Not even the first one, so that is cut.
    val rest = if (count > 1) " ${more(count - 1)}" else ""
    val first = say(1)
    fun cut(length: Int): String {
        // Never in the middle of an emoji, which takes two.
        val end = if (length > 0 && first[length - 1].isHighSurrogate()) length - 1 else length
        return first.take(end).trimEnd() + "…" + rest
    }
    // [room] ends with the last whole word that fits, and a word that is cut can be let in further.
    return cut(largest(minOf(first.length, 2 * room + 40)) { fitting(cut(it)) == null })
}

/** The largest number up to [most] that is [good], when all below it are too. 0 when none is. */
private fun largest(most: Int, good: (Int) -> Boolean): Int {
    var low = 0
    var high = most
    while (low < high) {
        val middle = (low + high + 1) / 2
        if (good(middle)) low = middle else high = middle - 1
    }
    return low
}

/** [AlertBlock] of at most [maxLines]. [onLayout] hears how it is laid out, such as whether [text] was too long. */
@Composable
internal fun AlertBlock(text: String, maxLines: Int, modifier: Modifier = Modifier, onLayout: (TextLayoutResult) -> Unit) {
    val colors = DarcyTheme.colors
    Text(
        text,
        modifier.background(colors.alert).padding(horizontal = AlertSides, vertical = 5.dp),
        color = colors.onAlert, fontWeight = FontWeight.Bold, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        onTextLayout = onLayout
    )
}
