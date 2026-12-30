package darcy.veterinary.presentation.desktop.visit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.presentation.desktop.components.Choices
import darcy.veterinary.presentation.desktop.components.ConfirmDialog
import darcy.veterinary.presentation.desktop.components.IconButton
import darcy.veterinary.presentation.desktop.components.LabeledField
import darcy.veterinary.presentation.desktop.components.LimitedScroll
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.ScrollArea
import darcy.veterinary.presentation.desktop.components.ignoreSecondClick
import darcy.veterinary.presentation.desktop.pixel.PixelIcon
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.formatMoney
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.today.PageEnd
import darcy.veterinary.presentation.desktop.today.PageStart

private val BillWidth = 560.dp

/** Keeps a price box off the bill, also in the smallest window. */
private val BesideBill = 320.dp

/** In a question, which cannot scroll as a whole, more lines than this scroll so that the answers stay. */
internal val QuestionLinesHeight = 220.dp

/**
 * The services to pick from, with a search that stays in view: first those on the bill, then the others. What they
 * cost together is beside them, in [BillPanel]. [after] scrolls along below them.
 */
@Composable
internal fun ServiceList(viewModel: VisitViewModel, modifier: Modifier = Modifier, after: @Composable () -> Unit) {
    val strings = LocalStrings.current
    val currency = viewModel.total.currency
    val lines = viewModel.draft.items
    val picked = lines.filter { viewModel.matches(it.name, strings) }
    val offered = viewModel.offered(strings)
    val search = remember { FocusRequester() }
    // The service whose row has just moved, and whose "+" takes the keyboard focus along.
    var follow by remember { mutableStateOf<String?>(null) }
    val followed = { follow = null }

    // Adding or removing a service moves the rows, so the second click of a double-click is kept off them.
    Column(modifier.ignoreSecondClick { viewModel.draft.items.map { it.serviceId } }) {
        Column(
            Modifier.padding(start = PageStart, top = 12.dp, end = PageEnd, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(strings.services, style = DarcyTheme.pixelType.heading)
            if (!viewModel.hasPricedServices) Text(strings.noPricedServices, color = DarcyTheme.colors.textSecondary)
            if (viewModel.hasServicesToPick) {
                LabeledField(
                    strings.serviceSearchLabel, viewModel.serviceSearch, { viewModel.serviceSearch = it }, focus = search
                )
            }
        }
        ScrollArea(Modifier.weight(1f).fillMaxWidth().padding(start = PageStart - 6.dp)) {
            Column {
                picked.forEachIndexed { index, line ->
                    key(line.serviceId, picked.take(index).count { it.serviceId == line.serviceId }) {
                        ServiceRow(
                            line, currency, quantity = line.quantity,
                            takesFocus = follow == line.serviceId,
                            onFocused = followed,
                            onAdd = { viewModel.add(line.serviceId) },
                            onRemove = { hadFocus ->
                                viewModel.remove(line.serviceId)
                                if (hadFocus && viewModel.draft.items.none { it.serviceId == line.serviceId }) {
                                    // Its "+" is still there, unless the price list has changed meanwhile.
                                    if (viewModel.offered(strings).any { it.id == line.serviceId }) {
                                        follow = line.serviceId
                                    } else if (viewModel.hasServicesToPick) {
                                        search.requestFocus()
                                    }
                                }
                            }
                        )
                    }
                }
                offered.forEach { service ->
                    key(service.id) {
                        ServiceRow(
                            viewModel.draft.lineFor(service), currency, quantity = 0,
                            takesFocus = follow == service.id,
                            onFocused = followed,
                            onAdd = { hadFocus ->
                                if (hadFocus) follow = service.id
                                viewModel.add(service.id)
                            },
                            onRemove = {}
                        )
                    }
                }
                if (picked.isEmpty() && offered.isEmpty() && viewModel.serviceSearch.isNotBlank()) {
                    Text(strings.noMatches, color = DarcyTheme.colors.textSecondary)
                }
            }
            after()
        }
    }
}

/** How many at what price, such as "2 x Rp 100.000". */
internal fun InvoiceItem.timesPrice(currency: Currency) = "$quantity x ${formatMoney(Money(price, currency))}"

/** The price a changed one replaced. Nothing for a line at its normal price. */
@Composable
internal fun NormalPrice(line: InvoiceItem, currency: Currency) {
    if (!line.isChanged) return
    val said = LocalStrings.current.normalPrice(formatMoney(Money(line.normalPrice, currency)))
    Text(
        // Where it takes two lines, the amount is not torn apart.
        said.replace("Rp ", "Rp\u00A0"), Modifier.clearAndSetSemantics { text = AnnotatedString(said) },
        color = DarcyTheme.colors.textSecondary, style = DarcyTheme.caption
    )
}

/**
 * One service with what one of it costs on this bill, and how many of it are on the bill. While that is none, [line]
 * is the one that picking it starts. The callbacks hear whether their button had the keyboard.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ServiceRow(
    line: InvoiceItem,
    currency: Currency,
    quantity: Int,
    takesFocus: Boolean,
    onFocused: () -> Unit,
    onAdd: (hadFocus: Boolean) -> Unit,
    onRemove: (hadFocus: Boolean) -> Unit
) {
    val strings = LocalStrings.current
    val name = strings.serviceName(line.name)

    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(formatMoney(Money(line.price, currency)), style = DarcyTheme.caption)
                NormalPrice(line, currency)
            }
        }
        if (quantity > 0) {
            var focused by remember { mutableStateOf(false) }
            IconButton(
                PixelIcon.MINUS, strings.removeOne(name), { onRemove(focused) },
                modifier = Modifier.onFocusChanged { focused = it.hasFocus }
            )
            Text(
                "$quantity", Modifier.widthIn(min = 36.dp), textAlign = TextAlign.Center, softWrap = false,
                style = DarcyTheme.pixelType.name
            )
        }
        PlusButton(strings.addOne(name), takesFocus, onFocused, onAdd)
    }
    Spacer(Modifier.fillMaxWidth().height(2.dp).background(DarcyTheme.colors.border))
}

/** [onClick] is told whether the button had the keyboard focus, which is then worth keeping with the service. */
@Composable
private fun PlusButton(
    description: String,
    takesFocus: Boolean,
    onFocused: () -> Unit,
    onClick: (hadFocus: Boolean) -> Unit
) {
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(takesFocus) {
        if (takesFocus) {
            focus.requestFocus()
            onFocused()
        }
    }
    IconButton(
        PixelIcon.PLUS, description, { onClick(focused) }, strong = true,
        modifier = Modifier.focusRequester(focus).onFocusChanged { focused = it.hasFocus }
    )
}

/** The price of one service, typed for this bill only. */
@Composable
internal fun PriceDialog(viewModel: VisitViewModel, change: PriceChange) {
    val strings = LocalStrings.current
    val priceBox = remember { FocusRequester() }
    ConfirmDialog(
        strings.changePrice, strings.changePriceBody, strings.save, strings.back,
        viewModel::savePrice, viewModel::dismissPrice, firstFocus = priceBox, roomOnRight = BesideBill
    ) {
        Text(strings.serviceName(change.name), fontWeight = FontWeight.Bold)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LabeledField(
                strings.priceLabel(change.normalPrice.currency), change.text, viewModel::changePriceText,
                error = viewModel.message?.let(strings::message), focus = priceBox, typeOver = true
            )
            // In full, so that a misread amount is seen before it is used.
            viewModel.pricePreview?.let { Text(strings.priceReadAs(formatMoney(it)), fontWeight = FontWeight.Bold) }
        }
        Text(strings.normalPrice(formatMoney(change.normalPrice)), color = DarcyTheme.colors.textSecondary)
        QuietButton(strings.useNormalPrice, { viewModel.useNormalPrice(change.serviceId) })
    }
}

/** How the bill was paid, picked with one click. */
@Composable
internal fun MethodChoice(selected: PaymentMethod?, onSelect: (PaymentMethod) -> Unit) {
    val strings = LocalStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(strings.paymentMethodLabel, color = DarcyTheme.colors.textSecondary)
        // All four on one line, so that the question's answers stay inside the smallest window.
        Choices(
            PaymentMethod.entries, selected, strings::paymentMethod, onSelect,
            focusOn = null, focus = null, gap = 8.dp
        )
    }
}

/** A bill to read: what was done, how often, and what it costs. */
@Composable
internal fun BillLines(lines: List<InvoiceItem>, total: Money, maxLinesHeight: Dp = Dp.Unspecified) {
    val strings = LocalStrings.current

    Column(Modifier.widthIn(max = BillWidth).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LimitedScroll(maxLinesHeight) {
            lines.forEach { line ->
                Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(strings.serviceName(line.name), Modifier.weight(1f))
                        Text(formatMoney(Money(line.total, total.currency)))
                    }
                    if (line.quantity > 1) {
                        Text(line.timesPrice(total.currency), color = DarcyTheme.colors.textSecondary)
                    }
                    NormalPrice(line, total.currency)
                }
            }
        }
        Total(total, Modifier.fillMaxWidth())
    }
}

@Composable
internal fun Total(total: Money, modifier: Modifier = Modifier) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(LocalStrings.current.total, color = DarcyTheme.colors.textSecondary)
        Text(formatMoney(total), style = DarcyTheme.pixelType.name)
    }
}
