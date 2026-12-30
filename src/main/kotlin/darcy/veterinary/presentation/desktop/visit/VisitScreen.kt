package darcy.veterinary.presentation.desktop.visit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import darcy.veterinary.application.PatientChartViewData
import darcy.veterinary.application.RecordTimelineRow
import darcy.veterinary.application.Visit
import darcy.veterinary.domain.model.MedicalRecord
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.presentation.desktop.components.AlertBlock
import darcy.veterinary.presentation.desktop.components.ConfirmDialog
import darcy.veterinary.presentation.desktop.components.DiscardDialog
import darcy.veterinary.presentation.desktop.components.LabeledField
import darcy.veterinary.presentation.desktop.components.MainButton
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.ScrollArea
import darcy.veterinary.presentation.desktop.components.ignoreSecondClick
import darcy.veterinary.presentation.desktop.shell.ShowPageFacts
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.date
import darcy.veterinary.presentation.desktop.text.dayAndDate
import darcy.veterinary.presentation.desktop.text.listTime
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.OnSoft
import darcy.veterinary.presentation.desktop.today.PageEnd
import darcy.veterinary.presentation.desktop.today.PageStart
import darcy.veterinary.presentation.print.ReceiptPrinting

/** Beside the step. Next to the bill it takes the place of the services instead, as there is no room for three. */
private val HistoryWidth = 320.dp

private val LabelWidth = 170.dp

/** Narrower than this, the label of a [Fact] stands above it. */
private val WideFact = 420.dp

/** Below this the header is lower, to leave room for the step. */
private val TallPage = 760.dp

/**
 * One visit on the step it has reached. Who it is for stays at the top, and the step's buttons at the bottom, outside
 * what scrolls. From Bayar on the bill is on the right. [onLeave] goes back to where the visit was opened, [onPayLater]
 * to the next customer. [onSetup] opens the page where printing is set up.
 */
@Composable
fun VisitScreen(
    viewModel: VisitViewModel,
    printing: ReceiptPrinting,
    onSetup: (UiMessage) -> Unit,
    onPayLater: (() -> Unit)? = null,
    onLeave: () -> Unit
) {
    val visit = viewModel.visit
    val chart = viewModel.chart
    ShowPageFacts(viewModel.facts)

    // Each new number puts the keyboard at the start of the step.
    var starts by remember { mutableIntStateOf(0) }
    var started by remember { mutableStateOf(viewModel.page) }
    LaunchedEffect(viewModel.page) {
        if (started != viewModel.page) starts++
        started = viewModel.page
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().ignoreSecondClick {
            listOf(
                viewModel.page, viewModel.pendingConfirm, viewModel.pendingDiscard, viewModel.priceChange == null,
                viewModel.historyOpen
            )
        }
    ) {
        val low = maxHeight < TallPage
        Column(Modifier.fillMaxSize()) {
            if (visit == null || chart == null) {
                Spacer(Modifier.weight(1f))
                Footer(viewModel, onLeave)
                return@Column
            }
            VisitHeader(
                chart, visit.appointment.status, visit.bill?.paymentStatus == PaymentStatus.PAID, low,
                viewModel.pastRecords.isNotEmpty(), viewModel.historyOpen,
                onToggleHistory = { viewModel.historyOpen = !viewModel.historyOpen },
                onShowHistory = {
                    viewModel.historyOpen = true
                    // Its button goes away.
                    starts++
                }
            )
            val history: @Composable (Modifier, Dp) -> Unit = { modifier, start ->
                History(chart, viewModel.pastRecords, modifier, start) {
                    viewModel.historyOpen = false
                    starts++
                }
            }
            StepStart(starts)
            if (visit.showsBill(viewModel.page)) {
                Row(Modifier.weight(1f)) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        if (viewModel.historyOpen) history(Modifier.weight(1f).fillMaxWidth(), PageStart)
                        else Step(viewModel, visit, Modifier.weight(1f).fillMaxWidth())
                        Footer(viewModel, onLeave)
                    }
                    BillPanel(viewModel, visit, printing, low, onSetup, onPayLater ?: onLeave)
                }
            } else {
                Row(Modifier.weight(1f)) {
                    Step(viewModel, visit, Modifier.weight(1f).fillMaxHeight())
                    if (viewModel.historyOpen) {
                        OnSoft {
                            history(
                                Modifier.width(HistoryWidth).fillMaxHeight().background(DarcyTheme.colors.background), 18.dp
                            )
                        }
                    }
                }
                Footer(viewModel, onLeave)
            }
        }
    }

    Questions(viewModel, printing)
}

/**
 * Where the keyboard goes when what had it is gone, so that Tab leads to the first thing of the step. Not a button, so
 * that Enter pressed once too often does nothing. Tab itself never stops here.
 */
@Composable
private fun StepStart(starts: Int) {
    val focus = remember { FocusRequester() }
    var isOpen by remember { mutableStateOf(false) }
    Spacer(
        Modifier.focusRequester(focus).onFocusChanged { if (!it.isFocused) isOpen = false }
            .focusProperties { canFocus = isOpen }.focusable()
    )
    LaunchedEffect(starts) {
        if (starts == 0) return@LaunchedEffect
        isOpen = true
        focus.requestFocus()
    }
}

/** What there is to read and to fill in on this step. */
@Composable
private fun Step(viewModel: VisitViewModel, visit: Visit, modifier: Modifier) {
    // Keyed, so each step starts at its top.
    key(viewModel.page) {
        if (viewModel.page == VisitPage.PAY) {
            ServiceList(viewModel, modifier) { Page(viewModel, visit) }
        } else {
            // A visit that is over is mostly to read, and its notes can be longer than the window.
            val isOver = viewModel.page == VisitPage.DONE || viewModel.page == VisitPage.CANCELLED
            ScrollArea(modifier.padding(start = PageStart - 6.dp, top = 6.dp), keys = isOver) { Page(viewModel, visit) }
        }
    }
}

@Composable
private fun Page(viewModel: VisitViewModel, visit: Visit) {
    val strings = LocalStrings.current

    when (viewModel.page) {
        VisitPage.ARRIVE -> {
            Facts(visit)
            Actions {
                QuietButton(strings.reschedule, viewModel::startReschedule)
                CancelVisit(viewModel)
            }
        }
        VisitPage.RESCHEDULE -> {
            Title(strings.reschedule)
            viewModel.newTime?.let { VisitTimePicker(it, viewModel::changeDate, viewModel::changeTime) }
        }
        VisitPage.NOTES -> {
            Reason(visit)
            Notes(viewModel)
            Actions {
                CloseFree(viewModel)
                CancelVisit(viewModel)
            }
        }
        VisitPage.EDIT_NOTES -> {
            Title(strings.vetNotes)
            Notes(viewModel)
        }
        VisitPage.PAY -> {
            Reason(visit)
            Actions {
                EditNotes(viewModel, visit)
                CloseFree(viewModel)
                CancelVisit(viewModel)
            }
        }
        VisitPage.FINISH -> {
            Text(strings.alreadyPaid)
            Actions { EditNotes(viewModel, visit) }
        }
        VisitPage.DONE -> {
            Facts(visit)
            SavedNotes(visit.record)
            Actions { EditNotes(viewModel, visit) }
            if (visit.bill != null) {
                // One that is paid is on the right.
                if (!visit.showsBill(viewModel.page)) BillLines(viewModel.lines, viewModel.total)
            } else if (visit.appointment.closedAt != null) {
                // Visits finished before bills were linked have no closing time: what was paid is not known here.
                Title(strings.noCharge)
            }
            if (viewModel.canUndoClose && !visit.showsBill(viewModel.page)) {
                Actions { QuietButton(strings.reopenVisit, { viewModel.ask(VisitConfirm.UNDO) }) }
            }
        }
        VisitPage.CANCELLED -> {
            Text(strings.visitCancelled)
            Facts(visit)
            visit.record?.let { SavedNotes(it) }
        }
        null -> Unit
    }
}

@Composable
private fun Notes(viewModel: VisitViewModel) {
    NotesFields(viewModel.notes, viewModel.knownVets, viewModel.message, viewModel::changeNotes)
}

@Composable
private fun CloseFree(viewModel: VisitViewModel) {
    QuietButton(LocalStrings.current.closeFree, { viewModel.ask(VisitConfirm.CLOSE_FREE) })
}

@Composable
private fun CancelVisit(viewModel: VisitViewModel) {
    QuietButton(LocalStrings.current.cancelVisit, { viewModel.ask(VisitConfirm.CANCEL) })
}

@Composable
private fun EditNotes(viewModel: VisitViewModel, visit: Visit) {
    val strings = LocalStrings.current
    QuietButton(if (visit.record == null) strings.enterNotes else strings.changeNotes, viewModel::editNotes)
}

/** The less common things that can be done, below the step itself. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(buttons: @Composable () -> Unit) {
    FlowRow(
        Modifier.padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) { buttons() }
}

/** When the visit is, and what for. */
@Composable
private fun Facts(visit: Visit) {
    val strings = LocalStrings.current
    val booking = visit.appointment
    val day = strings.dayAndDate(booking.scheduledAt.toLocalDate())
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Fact(strings.stepWhen, "$day, ${strings.listTime(booking.scheduledAt.toLocalTime())}")
        Fact(strings.visitTypeLabel, strings.visitType(booking.visitType))
        Fact(strings.reasonLabel, booking.reason)
        // Once there are notes, the vet is shown with them.
        if (visit.record == null) booking.veterinarianName?.let { Fact(strings.vet, it) }
    }
}

@Composable
private fun Reason(visit: Visit) {
    val strings = LocalStrings.current
    with(visit.appointment) {
        Text("${strings.visitType(visitType)} · $reason", color = DarcyTheme.colors.textSecondary)
    }
}

@Composable
private fun SavedNotes(record: MedicalRecord?) {
    val strings = LocalStrings.current
    Title(strings.vetNotes)
    if (record == null) {
        Text(strings.noNotes, color = DarcyTheme.colors.textSecondary)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Fact(strings.diagnosis, record.diagnosis)
        Fact(strings.treatment, record.treatment)
        if (record.notes.isNotBlank()) Fact(strings.notes, record.notes)
        record.veterinarianName?.let { Fact(strings.vet, it) }
    }
}

@Composable
internal fun Fact(label: String, value: String) {
    BoxWithConstraints {
        if (maxWidth < WideFact) {
            Column {
                Text(label, color = DarcyTheme.colors.textSecondary, style = DarcyTheme.caption)
                Text(value)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(label, Modifier.width(LabelWidth), color = DarcyTheme.colors.textSecondary)
                Text(value, Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun Title(text: String) {
    Text(text, style = DarcyTheme.pixelType.heading)
}

/** All warnings in full, then the other records. Beside the step, so the notes can be written while reading. */
@Composable
private fun History(
    chart: PatientChartViewData,
    records: List<RecordTimelineRow>,
    modifier: Modifier,
    start: Dp,
    onClose: () -> Unit
) {
    val strings = LocalStrings.current

    Column(
        modifier.padding(top = 6.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Nothing in it takes the keyboard.
        ScrollArea(Modifier.weight(1f).padding(start = start - 6.dp), keys = true) {
            with(chart.patient) {
                if (allergies.isNotEmpty()) AlertBlock(strings.allergyList(allergies))
                if (medicalConditions.isNotEmpty()) AlertBlock(strings.conditionList(medicalConditions))
            }
            if (records.isNotEmpty()) Title(strings.pastRecords)
            records.forEach { RecordEntry(it) }
        }
        QuietButton(strings.close, onClose, modifier = Modifier.fillMaxWidth().padding(start = start, end = PageEnd))
    }
}

/** One past record to read. */
@Composable
internal fun RecordEntry(record: RecordTimelineRow) {
    val colors = DarcyTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(LocalStrings.current.date(record.recordedAt.toLocalDate()), color = colors.textSecondary)
        Text(record.diagnosis, fontWeight = FontWeight.Bold)
        Text(record.treatment)
        if (record.notes.isNotBlank()) Text(record.notes)
        record.veterinarianName?.let { Text(it, color = colors.textSecondary) }
    }
}

/** What is wrong or was saved, then the way back and the step's one main button, unless that is under the bill. */
@Composable
private fun Footer(viewModel: VisitViewModel, onLeave: () -> Unit) {
    val strings = LocalStrings.current
    val colors = DarcyTheme.colors
    val page = viewModel.page

    // What is cut off above it then reads as going on further.
    Spacer(Modifier.fillMaxWidth().height(2.dp).background(colors.border))
    Column(
        Modifier.padding(start = PageStart, top = 8.dp, end = PageEnd, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // A question shows its own message, and what is wrong with the bill is said there.
        val message = (viewModel.message ?: viewModel.warning)
            ?.takeIf { it == UiMessage.SAVED || viewModel.visit?.showsBill(page) != true }
        if (message != null && viewModel.pendingConfirm == null && viewModel.priceChange == null) {
            Text(
                strings.message(message),
                color = if (message == UiMessage.SAVED) colors.textPrimary else colors.warning
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (page) {
                VisitPage.RESCHEDULE, VisitPage.EDIT_NOTES -> QuietButton(strings.back, viewModel::closeForm)
                // Nothing is left to do here, so going back is the main button.
                VisitPage.DONE, VisitPage.CANCELLED -> MainButton(strings.back, onLeave)
                else -> QuietButton(strings.back, onLeave)
            }
            if (page == VisitPage.NOTES) QuietButton(strings.skip, viewModel::skipNotes)
            Spacer(Modifier.weight(1f))
            when (page) {
                VisitPage.ARRIVE -> MainButton(strings.arrive, viewModel::arrive)
                VisitPage.RESCHEDULE -> MainButton(strings.save, viewModel::saveReschedule)
                VisitPage.NOTES -> MainButton(strings.saveAndContinue, viewModel::saveNotes)
                VisitPage.EDIT_NOTES -> MainButton(strings.save, viewModel::saveNotes)
                else -> Unit
            }
        }
    }
}

@Composable
private fun Questions(viewModel: VisitViewModel, printing: ReceiptPrinting) {
    val strings = LocalStrings.current
    // Closing or cancelling also loses what was typed, so the question says so.
    val lost = if (viewModel.hasUnsavedChanges) " ${strings.discardBody}" else ""
    val petName = viewModel.chart?.patient?.name.orEmpty()

    when (viewModel.pendingConfirm) {
        VisitConfirm.CLOSE_FREE ->
            Question(viewModel, strings.closeFreeTitle, strings.closeFreeBody + lost, strings.closeFree) {
                Text(petName, fontWeight = FontWeight.Bold)
            }
        VisitConfirm.CANCEL ->
            Question(viewModel, strings.cancelTitle, strings.cancelBody + lost, strings.cancelVisit) {
                Text(petName, fontWeight = FontWeight.Bold)
            }
        VisitConfirm.UNDO -> {
            val free = viewModel.closedFree
            val title = if (free) strings.reopenTitle else strings.undoTitle
            val body = if (free) {
                strings.reopenBody
            } else {
                "${strings.undoBody} ${strings.undoMoney} ${strings.receiptTakeBack}"
            }
            val undo = {
                // What was said about the receipt of this payment must not stand beside the next one.
                if (viewModel.undoReason.isNotBlank()) viewModel.visit?.bill?.let { printing.forget(it.id) }
                viewModel.confirm()
            }
            Question(viewModel, title, body, if (free) strings.reopenVisit else strings.undoPayment, onConfirm = undo) {
                Text(petName, fontWeight = FontWeight.Bold)
                LabeledField(
                    strings.undoReason, viewModel.undoReason, viewModel::changeUndoReason,
                    error = viewModel.message?.let(strings::message)
                )
            }
        }
        VisitConfirm.ARRIVE_EARLY -> viewModel.visit?.appointment?.scheduledAt?.let { at ->
            val booked = "${strings.dayAndDate(at.toLocalDate())}, ${strings.listTime(at.toLocalTime())}"
            Question(viewModel, strings.arriveEarlyTitle, strings.arriveEarlyBody(booked), strings.arriveEarlyConfirm) {
                Text(petName, fontWeight = FontWeight.Bold)
            }
        }
        null -> Unit
    }

    viewModel.priceChange?.let { PriceDialog(viewModel, it) }

    if (viewModel.pendingDiscard) {
        DiscardDialog(viewModel::discard, viewModel::keepTyping)
    }
}

@Composable
private fun Question(
    viewModel: VisitViewModel,
    title: String,
    body: String,
    confirm: String,
    onConfirm: () -> Unit = viewModel::confirm,
    details: @Composable () -> Unit
) {
    ConfirmDialog(title, body, confirm, LocalStrings.current.back, onConfirm, viewModel::dismiss) { details() }
}
