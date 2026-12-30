package darcy.veterinary.presentation.desktop.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PricedService
import darcy.veterinary.presentation.desktop.components.Choices
import darcy.veterinary.presentation.desktop.components.ConfirmDialog
import darcy.veterinary.presentation.desktop.components.DiscardDialog
import darcy.veterinary.presentation.desktop.components.LabeledField
import darcy.veterinary.presentation.desktop.components.MainButton
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.ignoreSecondClick
import darcy.veterinary.presentation.desktop.components.opensAndCloses
import darcy.veterinary.presentation.desktop.pixel.PixelIcon
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.formatMoney
import darcy.veterinary.presentation.desktop.theme.DarcyTheme

private val ListWidth = 720.dp
private val FormWidth = 640.dp
private val PriceWidth = 180.dp

/**
 * The currency with the list of services, or the form for one of them. [settings] holds the currency.
 * [onBack] returns to Pengaturan.
 */
@Composable
fun PriceListScreen(viewModel: PriceListViewModel, settings: SettingsViewModel, onBack: () -> Unit) {
    val strings = LocalStrings.current
    val guard = Modifier.ignoreSecondClick {
        Triple(viewModel.form == null, viewModel.pendingDiscard, settings.pendingCurrency)
    }

    val form = viewModel.form
    // What was said about the currency or the like is not news any more once something else is done.
    val act: (() -> Unit) -> Unit = {
        settings.clearMessage()
        it()
    }
    if (form == null) ListPage(viewModel, settings, guard, onBack, act) else FormPage(viewModel, form, guard, act)

    if (viewModel.pendingDiscard) {
        DiscardDialog(viewModel::discard, viewModel::keepTyping)
    }
    settings.pendingCurrency?.let {
        ConfirmDialog(
            title = strings.currencyTitle(it),
            body = strings.currencyBody,
            confirm = strings.currencyConfirm,
            dismiss = strings.currencyKeep,
            onConfirm = {
                viewModel.clearMessage()
                settings.confirmCurrency()
                viewModel.reload()
            },
            onDismiss = settings::dismissCurrency
        )
    }
}

@Composable
private fun ListPage(
    viewModel: PriceListViewModel,
    settings: SettingsViewModel,
    modifier: Modifier,
    onBack: () -> Unit,
    act: (() -> Unit) -> Unit
) {
    val strings = LocalStrings.current
    val rows = viewModel.rows(strings)

    SettingsPage(
        strings.pricesTitle, onBack, modifier,
        action = {
            MainButton(strings.addService, { act(viewModel::startAdd) }, icon = PixelIcon.PLUS)
        },
        // One thing at a time: each action takes away what the one before it had to say.
        said = { Message(viewModel.message ?: settings.message) }
    ) {
        Currencies(settings) {
            viewModel.clearMessage()
            settings.askCurrency(it)
        }
        Text(strings.services, style = DarcyTheme.pixelType.heading)
        Column(Modifier.widthIn(max = ListWidth), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (rows.isEmpty()) Text(strings.noServices, color = DarcyTheme.colors.textSecondary)
            rows.forEach {
                ServiceRow(viewModel, it, act)
                Divider(color = DarcyTheme.colors.border)
            }
        }
        if (viewModel.hasHiddenServices) {
            QuietButton(
                if (viewModel.showHidden) strings.hideHiddenServices else strings.showHiddenServices,
                opensAndCloses { viewModel.showHidden = !viewModel.showHidden }
            )
        }
    }
}

/** Above the list, which can be long. */
@Composable
private fun Currencies(settings: SettingsViewModel, onChoose: (Currency) -> Unit) {
    val strings = LocalStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(strings.currencyLabel, style = DarcyTheme.pixelType.heading)
            Choices(
                Currency.entries,
                settings.currency,
                strings::currencyName,
                onChoose,
                focusOn = null,
                focus = null,
                enabled = !settings.currencyLocked
            )
        }
        if (settings.currencyLocked) Text(strings.currencyLockedReason, color = DarcyTheme.colors.textSecondary)
    }
}

/** The name wraps when it is long, so the price and the buttons stay in their columns. */
@Composable
private fun ServiceRow(viewModel: PriceListViewModel, service: PricedService, act: (() -> Unit) -> Unit) {
    val strings = LocalStrings.current
    val quiet = DarcyTheme.colors.textSecondary

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(strings.serviceName(service.name), fontWeight = FontWeight.Bold)
                if (service.hidden) Text(strings.serviceHidden, color = quiet)
            }
            Spacer(Modifier.width(12.dp))
            val price = service.price
            Text(
                price?.let { formatMoney(Money(it, viewModel.currency)) } ?: strings.priceUnset,
                Modifier.width(PriceWidth),
                color = if (price == null) quiet else DarcyTheme.colors.textPrimary,
                textAlign = TextAlign.End
            )
            Spacer(Modifier.width(16.dp))
            QuietButton(strings.editService, { act { viewModel.startEdit(service.id, strings) } })
        }
        if (service.hidden) QuietButton(strings.showService, { act { viewModel.show(service.id) } })
    }
}

@Composable
private fun FormPage(
    viewModel: PriceListViewModel,
    form: ServiceForm,
    modifier: Modifier,
    act: (() -> Unit) -> Unit
) {
    val strings = LocalStrings.current
    val editing = viewModel.editing
    val message = viewModel.message
    fun problem(vararg fields: UiMessage) = message?.takeIf { it in fields }?.let(strings::message)

    // Keyed, so that the form starts at its top.
    key(editing?.id) {
        SettingsPage(
            if (editing == null) strings.addServiceTitle else strings.editServiceTitle,
            viewModel::closeForm,
            modifier,
            // What belongs to a box is said under it.
            said = { Message(message?.takeIf { it == UiMessage.UNEXPECTED }) },
            footer = { MainButton(strings.save, { act(viewModel::save) }) }
        ) {
            Column(Modifier.widthIn(max = FormWidth), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                LabeledField(
                    strings.serviceNameLabel, form.name, { viewModel.change(form.copy(name = it)) },
                    error = problem(UiMessage.SERVICE_NAME_REQUIRED, UiMessage.SERVICE_NAME_TAKEN)
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LabeledField(
                        strings.priceLabel(viewModel.currency), form.price,
                        { viewModel.change(form.copy(price = it)) },
                        error = problem(UiMessage.PRICE_INVALID)
                    )
                    // In full, so that a misread amount is seen before it is saved.
                    viewModel.preview()?.let { Text(strings.priceReadAs(formatMoney(it)), fontWeight = FontWeight.Bold) }
                }
                if (editing != null && !editing.hidden) {
                    Text(strings.hideServiceNote, color = DarcyTheme.colors.textSecondary)
                    QuietButton(strings.hideService, { act { viewModel.hide(editing.id) } })
                }
            }
        }
    }
}

@Composable
private fun Message(message: UiMessage?) {
    val strings = LocalStrings.current
    val colors = DarcyTheme.colors
    message?.let {
        Text(
            strings.message(it),
            color = if (it == UiMessage.SAVED) colors.textPrimary else colors.warning
        )
    }
}
