package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import darcy.veterinary.presentation.desktop.access.LocalLocked
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.theme.DarcyTheme

/**
 * Asks before something that cannot simply be taken back.
 * Focus starts on [dismiss], so pressing Enter by habit changes nothing, or on [firstFocus] when the question is
 * there to type in. Escape dismisses too.
 * A click beside it does nothing, or the second click of a double-click would close it as it appears.
 * [content] goes between [body] and the answers. [confirm] is locked while [confirmEnabled] is false.
 * [roomOnRight] moves it to the left, for a page with something on the right that has to stay in view.
 * Not shown while the app is locked, and back afterwards if it is still asked for.
 */
@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirm: String,
    dismiss: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean = true,
    firstFocus: FocusRequester? = null,
    roomOnRight: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit = {}
) {
    if (LocalLocked.current) return
    val colors = DarcyTheme.colors
    // The usual width is narrower than the box with the room beside it.
    val properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = roomOnRight == 0.dp)
    Dialog(onDismissRequest = onDismiss, properties = properties) {
        val safeAnswer = remember { FocusRequester() }
        LaunchedEffect(Unit) { (firstFocus ?: safeAnswer).requestFocus() }
        Column(
            // The window is in the middle, so half of this is how far it moves.
            Modifier.padding(end = roomOnRight).widthIn(min = 360.dp, max = 520.dp).ignoreSecondClick { Unit }
                .dialogBlock().padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(title, style = DarcyTheme.pixelType.heading)
            Text(body, color = colors.textSecondary)
            content()
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.End)
            ) {
                QuietButton(dismiss, onDismiss, modifier = Modifier.focusRequester(safeAnswer))
                MainButton(confirm, onConfirm, enabled = confirmEnabled)
            }
        }
    }
}

/** What everything stands on that is shown over a page: a plain block with a thick outline. */
@Composable
internal fun Modifier.dialogBlock(): Modifier =
    background(DarcyTheme.colors.surfaceStrong).frame(DarcyTheme.colors.textPrimary, 4.dp)

/** Asked before unsaved typing would be lost. */
@Composable
fun DiscardDialog(onDiscard: () -> Unit, onStay: () -> Unit) {
    val strings = LocalStrings.current
    ConfirmDialog(
        title = strings.discardTitle,
        body = strings.discardBody,
        confirm = strings.discardConfirm,
        dismiss = strings.discardStay,
        onConfirm = onDiscard,
        onDismiss = onStay
    )
}
