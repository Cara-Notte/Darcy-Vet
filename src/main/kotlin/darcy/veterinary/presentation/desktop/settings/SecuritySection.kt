package darcy.veterinary.presentation.desktop.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import darcy.veterinary.domain.model.LOCK_MINUTES
import darcy.veterinary.presentation.desktop.access.WaitLine
import darcy.veterinary.presentation.desktop.components.ChoiceRow
import darcy.veterinary.presentation.desktop.components.ConfirmDialog
import darcy.veterinary.presentation.desktop.components.PasswordField
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.theme.DarcyTheme

/** "Keamanan": the lock time, the password and the recovery code. */
@Composable
fun SecurityScreen(viewModel: SecurityViewModel, onBack: () -> Unit) {
    val strings = LocalStrings.current
    SettingsPage(strings.securityTitle, onBack) {
        Text(strings.autoLockTitle, style = DarcyTheme.pixelType.heading)
        Text(strings.lockAfterLabel, color = DarcyTheme.colors.textSecondary)
        ChoiceRow(LOCK_MINUTES, viewModel.lockMinutes, strings::minutes, viewModel::changeLockMinutes)
        if (viewModel.lockTimeFailed) {
            Text(strings.message(UiMessage.ACCESS_FAILED), color = DarcyTheme.colors.warning)
        }
        // Further from what is above than the parts below are from each other, which belong to it.
        Text(strings.passwordAndCodeTitle, Modifier.padding(top = 24.dp), style = DarcyTheme.pixelType.heading)
        // Further apart than a sentence and its button, so that each sentence belongs to its own.
        Column(verticalArrangement = Arrangement.spacedBy(28.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(strings.changePasswordAbout, color = DarcyTheme.colors.textSecondary)
                QuietButton(strings.changePassword, { viewModel.ask(SecurityChange.PASSWORD) })
                if (viewModel.passwordChanged) Text(strings.passwordChanged)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(strings.makeNewCodeAbout, color = DarcyTheme.colors.textSecondary)
                QuietButton(strings.makeNewCode, { viewModel.ask(SecurityChange.CODE) })
            }
        }
    }
    SecurityQuestion(viewModel)
}

/** Asks for the current password before a change, and for the new one if that is the change. */
@Composable
internal fun SecurityQuestion(viewModel: SecurityViewModel) {
    val change = viewModel.asking ?: return
    val strings = LocalStrings.current
    val message = viewModel.message
    val currentBox = remember { FocusRequester() }
    fun errorIf(vararg shownHere: UiMessage) = message?.takeIf { it in shownHere }?.let(strings::message)

    val changesPassword = change == SecurityChange.PASSWORD
    ConfirmDialog(
        title = if (changesPassword) strings.changePassword else strings.makeNewCode,
        body = if (changesPassword) strings.changePasswordBody else strings.makeNewCodeBody,
        confirm = if (changesPassword) strings.changePassword else strings.makeNewCode,
        dismiss = strings.back,
        onConfirm = viewModel::confirm,
        onDismiss = viewModel::dismiss,
        confirmEnabled = viewModel.canConfirm,
        firstFocus = currentBox
    ) {
        // Back to the box that was emptied, as the button that had the focus was locked meanwhile.
        LaunchedEffect(message) { if (message == UiMessage.PASSWORD_WRONG) currentBox.requestFocus() }
        PasswordField(
            strings.currentPasswordLabel, viewModel.current, viewModel::changeCurrent,
            errorIf(UiMessage.PASSWORD_WRONG), currentBox, viewModel::confirm
        )
        if (changesPassword) {
            PasswordField(
                strings.newPasswordLabel, viewModel.password, viewModel::changePassword,
                errorIf(UiMessage.PASSWORD_TOO_SHORT), onEnter = viewModel::confirm
            )
            PasswordField(
                strings.passwordAgainLabel, viewModel.passwordAgain, viewModel::changePasswordAgain,
                errorIf(UiMessage.PASSWORDS_DIFFER), onEnter = viewModel::confirm
            )
        }
        WaitLine(viewModel.wait)
        errorIf(UiMessage.ACCESS_FAILED)?.let { Text(it, color = DarcyTheme.colors.warning) }
    }
}
