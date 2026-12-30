package darcy.veterinary.presentation.desktop.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import darcy.veterinary.domain.model.PaperSize
import darcy.veterinary.presentation.desktop.components.ChoiceRow
import darcy.veterinary.presentation.desktop.components.LabeledField
import darcy.veterinary.presentation.desktop.components.MainButton
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.theme.DarcyTheme

private val FormWidth = 640.dp

/** The clinic's receipt and printer. [onBack] returns to where the page was opened from. */
@Composable
fun ReceiptSettingsScreen(viewModel: ReceiptSettingsViewModel, onBack: () -> Unit) {
    val strings = LocalStrings.current
    val form = viewModel.form

    SettingsPage(
        strings.receiptSettingsTitle, onBack,
        // A missing name is said at its box.
        said = { viewModel.message?.takeIf { it != UiMessage.CLINIC_NAME_EMPTY }?.let { Message(it, Modifier) } },
        footer = { if (form != null) MainButton(strings.save, viewModel::save) }
    ) {
        Column(Modifier.widthIn(max = FormWidth), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            viewModel.notice?.let { Text(strings.message(it), color = DarcyTheme.colors.warning) }
            if (form != null) Fields(viewModel, form)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Fields(viewModel: ReceiptSettingsViewModel, form: ReceiptForm) {
    val strings = LocalStrings.current
    val quiet = DarcyTheme.colors.textSecondary

    LaunchedEffect(viewModel) { viewModel.findPrinters() }

    val nameBox = remember { FocusRequester() }
    val nameInView = remember { BringIntoViewRequester() }
    val noName = viewModel.message == UiMessage.CLINIC_NAME_EMPTY
    // At every refused "Simpan", which can be far below the box. Taking the keyboard alone would not scroll to a box
    // that has it already.
    LaunchedEffect(viewModel.nameRefusals) {
        if (noName) {
            nameBox.requestFocus()
            nameInView.bringIntoView()
        }
    }
    Box(Modifier.bringIntoViewRequester(nameInView)) {
        LabeledField(
            strings.clinicNameLabel, form.name, { viewModel.change(form.copy(name = it)) },
            error = if (noName) strings.message(UiMessage.CLINIC_NAME_EMPTY) else null, focus = nameBox
        )
    }
    LabeledField(
        strings.clinicAddressLabel, form.address, { viewModel.change(form.copy(address = it)) },
        singleLine = false
    )
    LabeledField(strings.phone, form.phone, { viewModel.change(form.copy(phone = it)) })
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LabeledField(
            strings.closingLabel, form.closing ?: strings.receiptThanks,
            { viewModel.change(form.copy(closing = it)) }
        )
        Text(strings.closingHint, color = quiet)
    }

    Text(strings.printerLabel, style = DarcyTheme.pixelType.small)
    if (viewModel.printerChoices.isNotEmpty()) {
        ChoiceRow(
            viewModel.printerChoices,
            form.printerName,
            { if (viewModel.isNotFound(it)) strings.printerNotFound(it) else it },
            { viewModel.change(form.copy(printerName = it)) }
        )
    }
    when {
        viewModel.searching -> Text(strings.searchingPrinters, color = quiet)
        viewModel.printersFailed -> Text(strings.printersUnavailable, color = DarcyTheme.colors.warning)
        viewModel.printerChoices.all(viewModel::isNotFound) -> Text(strings.noPrinters, color = quiet)
    }

    Text(strings.paperLabel, style = DarcyTheme.pixelType.small)
    ChoiceRow(PaperSize.entries, form.paper, ::paperName) { viewModel.change(form.copy(paper = it)) }

    // Beside the button, so that what became of the sample is seen where it was asked for.
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        QuietButton(strings.printSample, { viewModel.printSample(strings) }, enabled = !viewModel.printerBusy)
        when {
            viewModel.sending -> Text(strings.sendingToPrinter, Modifier.weight(1f), color = quiet)
            viewModel.printerBusy -> Text(strings.sendingAnotherReceipt, Modifier.weight(1f), color = quiet)
            else -> viewModel.printMessage?.let { Message(it, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Message(message: UiMessage, modifier: Modifier) {
    val strings = LocalStrings.current
    val colors = DarcyTheme.colors
    val fine = message == UiMessage.SAVED || message == UiMessage.SENT_TO_PRINTER
    Text(strings.message(message), modifier, color = if (fine) colors.textPrimary else colors.warning)
}

/** A roll is known by its width, and a sheet by the name on its packet. */
internal fun paperName(paper: PaperSize): String =
    if (paper.heightMm == null) "${paper.widthMm} mm" else paper.name
