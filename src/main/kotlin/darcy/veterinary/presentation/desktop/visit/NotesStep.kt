package darcy.veterinary.presentation.desktop.visit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.components.FieldLabel
import darcy.veterinary.presentation.desktop.components.SuggestField
import darcy.veterinary.presentation.desktop.components.TextBox
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage

/** What the vet found and did, typed by whoever sits at the desk. */
@Composable
internal fun NotesFields(
    form: NotesForm,
    knownVets: List<String>,
    message: UiMessage?,
    onChange: (NotesForm) -> Unit
) {
    val strings = LocalStrings.current

    Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        NoteField(
            strings.diagnosis, form.diagnosis,
            isError = message == UiMessage.DIAGNOSIS_REQUIRED, singleLine = true
        ) { onChange(form.copy(diagnosis = it)) }
        NoteField(
            strings.treatment, form.treatment,
            isError = message == UiMessage.TREATMENT_REQUIRED
        ) { onChange(form.copy(treatment = it)) }
        NoteField(strings.notes, form.notes) { onChange(form.copy(notes = it)) }
        SuggestField(strings.vetLabel, form.vet, knownVets, { onChange(form.copy(vet = it)) })
    }
}

/** A missing field is outlined in red. What is missing is said beside the main button, which is always in view. */
@Composable
private fun NoteField(
    label: String,
    value: String,
    isError: Boolean = false,
    singleLine: Boolean = false,
    onChange: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FieldLabel(label)
        TextBox(label, value, onChange, isError, singleLine, Modifier.fillMaxWidth())
    }
}
