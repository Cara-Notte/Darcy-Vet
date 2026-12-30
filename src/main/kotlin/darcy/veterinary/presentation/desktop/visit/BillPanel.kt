package darcy.veterinary.presentation.desktop.visit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import darcy.veterinary.application.Visit
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.presentation.desktop.components.Choice
import darcy.veterinary.presentation.desktop.components.MainButton
import darcy.veterinary.presentation.desktop.components.PrintReceiptButton
import darcy.veterinary.presentation.desktop.components.PrintStatus
import darcy.veterinary.presentation.desktop.components.PrinterTaken
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.ScrollArea
import darcy.veterinary.presentation.desktop.components.focusRing
import darcy.veterinary.presentation.desktop.components.onlyFirstClick
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.formatMoney
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.OnSoft
import darcy.veterinary.presentation.desktop.theme.tabular
import darcy.veterinary.presentation.desktop.today.Line
import darcy.veterinary.presentation.print.ReceiptPrinting

private val PanelWidth = 412.dp
private val Side = 24.dp

/** As high for the largest letters as for the smallest, so that a longer total moves nothing. */
private val TotalHeight = 64.dp

/**
 * The bill on the right, from Bayar until the visit is finished. Only its lines scroll. What goes wrong is said right
 * below them, so that the total and the buttons stay where they are.
 */
@Composable
internal fun BillPanel(
    viewModel: VisitViewModel,
    visit: Visit,
    printing: ReceiptPrinting,
    low: Boolean,
    onSetup: (UiMessage) -> Unit,
    onPayLater: () -> Unit
) = OnSoft {
    val strings = LocalStrings.current
    val colors = DarcyTheme.colors
    val isPaid = viewModel.page != VisitPage.PAY
    // A question shows its own message, and that notes were saved is said beside the notes.
    val message = viewModel.message?.takeIf {
        it != UiMessage.SAVED && viewModel.pendingConfirm == null && viewModel.priceChange == null
    }

    Column(
        Modifier.width(PanelWidth).fillMaxHeight().background(colors.background)
            .padding(top = 12.dp, bottom = if (low) 10.dp else 18.dp)
    ) {
        if (isPaid) PaidHeading(visit.bill?.paymentMethod)
        else Text(strings.bill, Modifier.padding(horizontal = Side), style = DarcyTheme.pixelType.heading)
        PanelLines(viewModel, canChange = !isPaid, isRefused = message == UiMessage.SERVICE_REQUIRED, Modifier.weight(1f))
        // Room above it, so that a line that is cut off doesn't touch what is below.
        Column(Modifier.padding(start = Side, top = 8.dp, end = Side), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            message?.let { Problem(viewModel, it) }
            Line()
            TotalLine(viewModel.total)
            when (viewModel.page) {
                VisitPage.PAY -> PayButtons(viewModel, onPayLater)
                VisitPage.FINISH -> MainButton(
                    strings.finishVisit, viewModel::finish, large = true, modifier = Modifier.fillMaxWidth()
                )
                VisitPage.DONE -> visit.bill?.let { bill ->
                    PrintStatus(bill.id, printing)
                    PrinterTaken(listOf(bill.id), printing)
                    PrintReceiptButton(bill.id, printing, Modifier.fillMaxWidth(), onSetup)
                    if (viewModel.canUndoClose) {
                        QuietButton(
                            strings.undoPayment, { viewModel.ask(VisitConfirm.UNDO) }, modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                else -> Unit
            }
        }
    }
}

/** Whether the bill is beside [page]: while it is made, and once it is paid. */
internal fun Visit.showsBill(page: VisitPage?): Boolean = when (page) {
    VisitPage.PAY, VisitPage.FINISH -> true
    VisitPage.DONE -> bill?.paymentStatus == PaymentStatus.PAID
    else -> false
}

@Composable
private fun PaidHeading(method: PaymentMethod?) {
    val strings = LocalStrings.current
    Column(Modifier.padding(horizontal = Side)) {
        Text(strings.billStatus(PaymentStatus.PAID), style = DarcyTheme.pixelType.big)
        Text(strings.paidBy(method), fontWeight = FontWeight.Bold, fontSize = 24.sp)
    }
}

/** In the order they were added. A new one is scrolled to, or it would be added out of sight. */
@Composable
private fun PanelLines(viewModel: VisitViewModel, canChange: Boolean, isRefused: Boolean, modifier: Modifier) {
    val strings = LocalStrings.current
    val lines = viewModel.lines
    val scroll = rememberScrollState()
    var known by remember { mutableIntStateOf(lines.size) }
    LaunchedEffect(lines.size) {
        val isAdded = lines.size > known
        known = lines.size
        if (!isAdded) return@LaunchedEffect
        // How far it goes is known once the line is drawn.
        withFrameNanos {}
        scroll.scrollTo(scroll.maxValue)
    }
    // Its own room and the scrollbar make up the other side, so that the amounts end where the total does.
    // A line of a bill that can't be changed any more has nothing to focus.
    ScrollArea(modifier.fillMaxWidth().padding(start = Side - 6.dp), state = scroll, keys = !canChange) {
        // Why the button below is off. In red once it was pressed all the same.
        if (lines.isEmpty() && !isRefused) {
            Text(strings.message(UiMessage.SERVICE_REQUIRED), color = DarcyTheme.colors.textSecondary)
        }
        Column(verticalArrangement = Arrangement.spacedBy(if (canChange) 2.dp else 10.dp)) {
            lines.forEach { line ->
                PanelLine(
                    line, viewModel.total.currency,
                    onChangePrice = { viewModel.startPriceChange(line.serviceId) }.takeIf { canChange }
                )
            }
        }
    }
}

@Composable
private fun PanelLine(line: InvoiceItem, currency: Currency, onChangePrice: (() -> Unit)?) {
    val strings = LocalStrings.current
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(strings.serviceName(line.name), Modifier.weight(1f), fontWeight = FontWeight.Bold)
            Text(tabular(formatMoney(Money(line.total, currency))), fontWeight = FontWeight.Bold, softWrap = false)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (line.quantity > 1 || line.isChanged) {
                Column {
                    if (line.quantity > 1) {
                        Text(
                            line.timesPrice(currency), color = DarcyTheme.colors.textSecondary,
                            style = DarcyTheme.caption
                        )
                    }
                    NormalPrice(line, currency)
                }
            }
            onChangePrice?.let { LineButton(strings.changePrice, it) }
        }
    }
}

/** Underlined words, for what can be done to one line of the bill. As high as any other button. */
@Composable
private fun LineButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).focusRing().clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.CenterStart
    ) {
        // The line takes its colour from the letters only when that is given to the letters themselves.
        val underlined = SpanStyle(DarcyTheme.colors.textPrimary, textDecoration = TextDecoration.Underline)
        Text(AnnotatedString(text, underlined), fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Problem(viewModel: VisitViewModel, message: UiMessage) {
    val strings = LocalStrings.current
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            strings.message(message), Modifier.weight(1f), color = DarcyTheme.colors.warning, fontWeight = FontWeight.Bold,
            style = DarcyTheme.caption
        )
        // The message names this button, which can be out of sight below the services.
        if (message == UiMessage.TOTAL_ZERO) QuietButton(strings.closeFree, { viewModel.ask(VisitConfirm.CLOSE_FREE) })
    }
}

/** The total as large as fits. It is never cut. */
@Composable
private fun TotalLine(total: Money) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = TotalHeight),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(LocalStrings.current.total, fontWeight = FontWeight.Bold)
        BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            val text = tabular(formatMoney(total))
            val measurer = rememberTextMeasurer()
            val styles = with(DarcyTheme.pixelType) { listOf(big, title, name) }
            val style = remember(text, constraints.maxWidth, styles) {
                styles.firstOrNull { measurer.measure(text, it, softWrap = false).size.width <= constraints.maxWidth }
                    ?: styles.last()
            }
            Text(text, style = style, textAlign = TextAlign.End)
        }
    }
}

/** How it is paid, and only then that it is. Two steps, as there is no other question. */
@Composable
private fun PayButtons(viewModel: VisitViewModel, onPayLater: () -> Unit) {
    val strings = LocalStrings.current
    val method = viewModel.method

    if (!viewModel.isForFree) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // One line either way, so that picking one moves nothing.
            Text(
                if (method == null) strings.message(UiMessage.METHOD_REQUIRED) else strings.paymentMethodLabel,
                color = DarcyTheme.colors.textSecondary, maxLines = 1, style = DarcyTheme.caption
            )
            PaymentMethod.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach {
                        Choice(strings.paymentMethod(it), it == method, enabled = true, Modifier.weight(1f)) {
                            viewModel.chooseMethod(it)
                        }
                    }
                }
            }
        }
    }
    MainButton(
        strings.paid, { viewModel.pay() },
        // Without a total there is nothing to pay, and pressing it says what to do instead.
        enabled = method != null || viewModel.isForFree,
        large = true,
        modifier = Modifier.fillMaxWidth().onlyFirstClick()
    )
    QuietButton(
        strings.payLater, { if (viewModel.payLater()) onPayLater() }, modifier = Modifier.fillMaxWidth()
    )
}
