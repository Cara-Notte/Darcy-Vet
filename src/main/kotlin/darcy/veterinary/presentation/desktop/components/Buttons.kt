package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.LocalContentColor
import androidx.compose.material.MaterialTheme
import androidx.compose.material.ProvideTextStyle
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import darcy.veterinary.presentation.desktop.access.LocalLocked
import darcy.veterinary.presentation.desktop.pixel.PixelIcon
import darcy.veterinary.presentation.desktop.pixel.PixelIconImage
import darcy.veterinary.presentation.desktop.theme.DarcyTheme

internal val ControlHeight = 48.dp
private val LargeHeight = 64.dp

/** Marks the amber button, so that a test can find it. */
internal val IsMainButton = SemanticsPropertyKey<Unit>("IsMainButton")

/** The one amber button of a page. [large] is for the last step, such as "Sudah dibayar". */
@Composable
fun MainButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    icon: PixelIcon? = null,
    large: Boolean = false
) = with(DarcyTheme.colors) {
    BlockButton(text, onClick, enabled, modifier.semantics { set(IsMainButton, Unit) }, next, onNext, icon, large)
}

/** The usual action of a row, or a page's second one: black on light, white on dark. */
@Composable
fun StrongButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    icon: PixelIcon? = null,
    large: Boolean = false
) = with(DarcyTheme.colors) { BlockButton(text, onClick, enabled, modifier, strong, onStrong, icon, large) }

/** Every other action. */
@Composable
fun QuietButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    icon: PixelIcon? = null
) = with(DarcyTheme.colors) { BlockButton(text, onClick, enabled, modifier, quiet, textPrimary, icon, large = false) }

/** While off, a button is only an outline. */
@Composable
private fun BlockButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier,
    fill: Color,
    onFill: Color,
    icon: PixelIcon?,
    large: Boolean
) {
    val color = if (enabled) onFill else DarcyTheme.colors.textMuted
    // Around the button too, as being pressed takes this colour.
    CompositionLocalProvider(LocalContentColor provides color) {
        Row(
            modifier.heightIn(min = if (large) LargeHeight else ControlHeight).block(fill, enabled)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = if (large) 26.dp else 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            icon?.let { PixelIconImage(it, null, color) }
            val style = MaterialTheme.typography.button
            ProvideTextStyle(if (large) style.copy(fontSize = 22.sp) else style) { Text(text, textAlign = TextAlign.Center) }
        }
    }
}

/** The stepped block that every button is, with its ring. Put what makes it clickable after it. */
@Composable
internal fun Modifier.block(fill: Color, enabled: Boolean): Modifier {
    val border = DarcyTheme.colors.border
    val ringed = focusRing(stepped = true)
    return if (enabled) ringed.clip(PixelShape).background(fill) else ringed.frame(border, 2.dp, stepped = true)
}

/**
 * A square button with only an icon. [description] is said to those who can't see it, and shown to everyone who rests
 * the mouse on it. Only for "+", "−", the eye, and the arrows for days and months.
 */
@Composable
fun IconButton(
    icon: PixelIcon,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    strong: Boolean = false
) {
    val colors = DarcyTheme.colors
    val color = if (!enabled) colors.textMuted else if (strong) colors.onStrong else colors.textPrimary
    // The modifier is the whole button's, so that its place in a row or a box can be given.
    Tooltip(description, modifier) {
        CompositionLocalProvider(LocalContentColor provides color) {
            Box(
                Modifier.size(ControlHeight).block(if (strong) colors.strong else colors.quiet, enabled)
                    .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                    .semantics { contentDescription = description },
                contentAlignment = Alignment.Center
            ) {
                PixelIconImage(icon, null, color)
            }
        }
    }
}

/** Shows [text], if any, while the mouse rests on [content]. Never while locked, as it is a window of its own. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tooltip(text: String?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = DarcyTheme.colors
    TooltipArea(
        tooltip = {
            if (text != null && !LocalLocked.current) {
                Text(
                    text,
                    Modifier.widthIn(max = 360.dp).background(colors.strong).padding(horizontal = 12.dp, vertical = 8.dp),
                    color = colors.onStrong,
                    style = MaterialTheme.typography.caption
                )
            }
        },
        modifier = modifier,
        content = content
    )
}
