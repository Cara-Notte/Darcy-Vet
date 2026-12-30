package darcy.veterinary.presentation.desktop.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import darcy.veterinary.application.ClinicOverviewReport
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.presentation.desktop.access.LocalLocked
import darcy.veterinary.presentation.desktop.components.ScrollArea
import darcy.veterinary.presentation.desktop.shell.PageFacts
import darcy.veterinary.presentation.desktop.shell.ShowPageFacts
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.dayAndDate
import darcy.veterinary.presentation.desktop.text.formatMoney
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.OnNext
import darcy.veterinary.presentation.desktop.theme.tabular
import darcy.veterinary.presentation.desktop.today.PageEnd
import darcy.veterinary.presentation.desktop.today.PageStart
import java.time.LocalDate
import kotlinx.coroutines.delay

/** One number of the report, already in words. */
data class ReportFigure(val label: String, val value: String)

fun todayFigures(report: ClinicOverviewReport, strings: Strings): List<ReportFigure> {
    val received = report.receivedToday
    fun money(amount: Money?) = formatMoney(amount ?: Money.zero(report.receivedTodayTotal.currency))

    return buildList {
        add(ReportFigure(strings.reportVisitsToday, report.todayAppointments.toString()))
        add(ReportFigure(strings.reportDoneToday, report.completedToday.toString()))
        PaymentMethod.entries.forEach { add(ReportFigure(strings.paymentMethod(it), money(received[it]))) }
        // Only there when some payment of the day was recorded without one.
        received[null]?.let { add(ReportFigure(strings.methodNotRecorded, money(it))) }
        add(ReportFigure(strings.reportReceivedToday, money(report.receivedTodayTotal)))
    }
}

fun allTimeFigures(report: ClinicOverviewReport, strings: Strings): List<ReportFigure> = listOf(
    ReportFigure(strings.reportOwners, report.totalOwners.toString()),
    ReportFigure(strings.reportPets, report.totalPets.toString()),
    ReportFigure(strings.reportVisits, report.totalAppointments.toString()),
    ReportFigure(strings.reportVisitsDone, report.completedAppointments.toString()),
    ReportFigure(strings.reportVisitsCancelled, report.cancelledAppointments.toString()),
    ReportFigure(strings.reportBillsUnpaid, report.unpaidInvoices.toString()),
    ReportFigure(strings.reportBillsPaid, report.paidInvoices.toString()),
    ReportFigure(strings.reportBillsVoided, report.voidedInvoices.toString()),
    ReportFigure(strings.reportMoneyReceived, formatMoney(report.paidRevenue))
)

/**
 * How many blocks the bar of each of [amounts] has: [most] for the largest, the others by their part of it, to the
 * nearest block. Money, however little, has at least one, and none has none.
 */
fun barBlocks(amounts: List<Money>, most: Int = 28): List<Int> {
    val largest = amounts.maxOfOrNull { it.amount } ?: 0
    return amounts.map {
        if (it.amount <= 0 || largest <= 0) 0 else ((it.amount * most + largest / 2) / largest).toInt().coerceAtLeast(1)
    }
}

/**
 * Read-only. The numbers are counted when the page opens, after unlocking, and when the day changes while it is open,
 * which is looked at every [checkEveryMillis].
 */
@Composable
fun ReportsScreen(viewModel: ReportsViewModel, checkEveryMillis: Long = 1_000L) {
    val strings = LocalStrings.current
    val locked = LocalLocked.current
    // Before anything of it is drawn, so that an earlier visit's numbers never are.
    remember(viewModel) { viewModel.refresh() }
    val wasLocked = remember(viewModel) { booleanArrayOf(locked) }
    remember(locked) {
        if (wasLocked[0] && !locked) viewModel.recount()
        wasLocked[0] = locked
    }
    LaunchedEffect(viewModel) {
        while (true) {
            delay(checkEveryMillis)
            viewModel.recountOnNewDay()
        }
    }
    // No report is there when it could not be read.
    ShowPageFacts(viewModel.report?.let { PageFacts.Reports(it.unpaidInvoices) })

    val report = viewModel.report
    viewModel.message?.let {
        Column(
            Modifier.fillMaxSize().padding(start = PageStart, top = 16.dp, end = PageEnd),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(strings.menuReports, style = DarcyTheme.pixelType.title)
            Text(strings.message(it), color = DarcyTheme.colors.warning)
        }
        return
    }

    // Nothing on it takes the keyboard.
    ScrollArea(Modifier.fillMaxSize(), edgeToEdge = true, keys = true) {
        ReceivedToday(viewModel.day, report)
        if (report != null) {
            if (report.receivedTodayTotal.amount > 0) Bars(report)
            Lists(report)
        }
    }
}

/** Today's money, large, on amber. It is as high while [report] is still being counted, so that nothing jumps. */
@Composable
private fun ReceivedToday(day: LocalDate, report: ClinicOverviewReport?) {
    val strings = LocalStrings.current
    val huge = DarcyTheme.pixelType.huge
    val measurer = rememberTextMeasurer()
    val amountHeight = with(LocalDensity.current) { measurer.measure("0", huge).size.height.toDp() }
    OnNext {
        Box(
            Modifier.fillMaxWidth().background(DarcyTheme.colors.background)
                .padding(start = PageStart, top = 14.dp, end = PageEnd, bottom = 10.dp)
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(strings.reportReceivedToday, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Row(
                    Modifier.fillMaxWidth().height(amountHeight),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (report == null) {
                        Text(strings.reportLoading)
                    } else {
                        LargeAmount(formatMoney(report.receivedTodayTotal))
                        if (report.receivedTodayTotal.amount <= 0) Text(strings.reportNothingToday)
                    }
                }
            }
            // After the amount, so that the amount is what is read after its name.
            Text(strings.dayAndDate(day), Modifier.align(Alignment.TopEnd))
        }
    }
}

/** As large as it fits on one line, never cut. */
@Composable
private fun LargeAmount(amount: String) {
    val type = DarcyTheme.pixelType
    val styles = listOf(type.huge, type.huge.copy(fontSize = 96.sp), type.big, type.title)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints {
        val style = styles.firstOrNull {
            measurer.measure(amount, it, softWrap = false, maxLines = 1).size.width <= constraints.maxWidth
        } ?: styles.last()
        Text(amount, style = style, softWrap = false, maxLines = 1)
    }
}

private val MethodWidth = 150.dp
private val AmountWidth = 180.dp
private val BarHeight = 32.dp

/** A bar of blocks for each way of paying, in the order they are offered in. */
@Composable
private fun Bars(report: ClinicOverviewReport) {
    val strings = LocalStrings.current
    val received = report.receivedToday
    val zero = Money.zero(report.receivedTodayTotal.currency)
    val methods = PaymentMethod.entries.map { strings.paymentMethod(it) to (received[it] ?: zero) } +
        // Only when it has money.
        listOfNotNull(received[null]?.takeIf { it.amount > 0 }?.let { strings.methodNotRecorded to it })
    val blocks = barBlocks(methods.map { it.second })

    Column(
        Modifier.fillMaxWidth().padding(start = PageStart, top = 14.dp, end = PageEnd),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(strings.paymentMethodLabel, style = DarcyTheme.pixelType.heading)
        methods.forEachIndexed { index, (method, amount) ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(method, Modifier.width(MethodWidth), fontWeight = FontWeight.Bold)
                Bar(blocks[index], Modifier.weight(1f))
                Text(
                    tabular(formatMoney(amount)), Modifier.width(AmountWidth),
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.End
                )
            }
        }
    }
}

/** [filled] blocks of 28, in whole pixels, or a thin grey mark for none. The amount beside it says the same. */
@Composable
private fun Bar(filled: Int, modifier: Modifier) {
    val colors = DarcyTheme.colors
    Spacer(
        modifier.height(BarHeight).drawBehind {
            if (filled == 0) {
                drawRect(colors.border, size = Size(4.dp.roundToPx().toFloat(), size.height))
                return@drawBehind
            }
            val step = (size.width.toInt() / 28).coerceAtLeast(2)
            val gap = (step / 5).coerceAtLeast(1)
            repeat(filled) {
                drawRect(colors.strong, Offset((it * step).toFloat(), 0f), Size((step - gap).toFloat(), size.height))
            }
        }
    )
}

/** Every other number, today's and since the start. */
@Composable
private fun Lists(report: ClinicOverviewReport) {
    val strings = LocalStrings.current
    val allTime = allTimeFigures(report, strings)
    val half = (allTime.size + 1) / 2

    Column(Modifier.fillMaxWidth().padding(start = PageStart, top = 16.dp, end = PageEnd, bottom = 12.dp)) {
        Text(strings.reportToday, style = DarcyTheme.pixelType.heading)
        // The visits only, side by side: the money of today is what is above.
        Row(horizontalArrangement = Arrangement.spacedBy(ListGap)) {
            todayFigures(report, strings).take(2).forEach { Figures(listOf(it), Modifier.weight(1f)) }
        }
        Text(strings.reportAllTime, Modifier.padding(top = 14.dp), style = DarcyTheme.pixelType.heading)
        Row(horizontalArrangement = Arrangement.spacedBy(ListGap)) {
            Figures(allTime.take(half), Modifier.weight(1f))
            Figures(allTime.drop(half), Modifier.weight(1f))
        }
    }
}

private val ListGap = 36.dp

@Composable
private fun Figures(figures: List<ReportFigure>, modifier: Modifier) {
    Column(modifier) {
        figures.forEach {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(it.label, Modifier.weight(1f))
                Text(tabular(it.value), style = DarcyTheme.pixelType.small)
            }
            Box(Modifier.fillMaxWidth().height(2.dp).background(DarcyTheme.colors.border))
        }
    }
}
