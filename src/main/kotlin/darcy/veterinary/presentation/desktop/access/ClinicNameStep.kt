package darcy.veterinary.presentation.desktop.access

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import darcy.veterinary.presentation.desktop.components.LabeledField
import darcy.veterinary.presentation.desktop.components.MainButton
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.theme.DarcyTheme

/** "Nama klinik": the first step of a new clinic, and of one that has a password but no name yet. */
@Composable
internal fun ColumnScope.ClinicNameStep(access: AccessViewModel) {
    val strings = LocalStrings.current
    // As after a restore of a copy without a name.
    access.restored?.let { RestoredLine(it, tellPassword = false) }
    Heading(strings.clinicNameQuestion, strings.clinicNameBody)
    val box = focusWhenReady(access)
    // A pressed "Lanjut" takes the keyboard with it.
    LaunchedEffect(access.nameRefusals) { box.requestFocus() }
    LabeledField(
        strings.clinicNameLabel, access.typedName, access::changeName,
        error = access.errorIf(UiMessage.CLINIC_NAME_EMPTY), focus = box, onEnter = access::saveName
    )
    access.errorIf(UiMessage.ACCESS_FAILED)?.let { Warning(it) }
    if (access.canContinue) Text(strings.nameContinueHint, color = DarcyTheme.colors.textSecondary)
    Answers {
        ContinueButton(access)
        Spacer(Modifier.weight(1f))
        MainButton(strings.next, access::saveName)
    }
}
