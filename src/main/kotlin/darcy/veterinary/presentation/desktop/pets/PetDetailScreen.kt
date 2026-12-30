package darcy.veterinary.presentation.desktop.pets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import darcy.veterinary.application.AppointmentTimelineRow
import darcy.veterinary.application.InvoiceTimelineRow
import darcy.veterinary.application.PatientChartViewData
import darcy.veterinary.application.RecordTimelineRow
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.presentation.desktop.components.AlertBlock
import darcy.veterinary.presentation.desktop.components.ConfirmDialog
import darcy.veterinary.presentation.desktop.components.CutLine
import darcy.veterinary.presentation.desktop.components.DiscardDialog
import darcy.veterinary.presentation.desktop.components.LabeledField
import darcy.veterinary.presentation.desktop.components.LazyScrollArea
import darcy.veterinary.presentation.desktop.components.MainButton
import darcy.veterinary.presentation.desktop.components.MoreMenu
import darcy.veterinary.presentation.desktop.components.PrintReceiptButton
import darcy.veterinary.presentation.desktop.components.PrintStatus
import darcy.veterinary.presentation.desktop.components.PrinterTaken
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.ScrollArea
import darcy.veterinary.presentation.desktop.components.StrongButton
import darcy.veterinary.presentation.desktop.components.VisitBlocks
import darcy.veterinary.presentation.desktop.components.ignoreSecondClick
import darcy.veterinary.presentation.desktop.components.opensAndCloses
import darcy.veterinary.presentation.desktop.newvisit.OwnerFormState
import darcy.veterinary.presentation.desktop.newvisit.PetFormFields
import darcy.veterinary.presentation.desktop.newvisit.PetFormWidth
import darcy.veterinary.presentation.desktop.pixel.PixelIcon
import darcy.veterinary.presentation.desktop.pixel.PixelImage
import darcy.veterinary.presentation.desktop.pixel.animalPicture
import darcy.veterinary.presentation.desktop.shell.PageFacts
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.shell.ShowPageFacts
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.date
import darcy.veterinary.presentation.desktop.text.formatMoney
import darcy.veterinary.presentation.desktop.text.formatWeight
import darcy.veterinary.presentation.desktop.text.kindAndBreed
import darcy.veterinary.presentation.desktop.text.listTime
import darcy.veterinary.presentation.desktop.text.shortDateWithYear
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.OnSoft
import darcy.veterinary.presentation.desktop.today.PageEnd
import darcy.veterinary.presentation.desktop.today.PageStart
import darcy.veterinary.presentation.desktop.visit.BillLines
import darcy.veterinary.presentation.desktop.visit.HealthAlert
import darcy.veterinary.presentation.desktop.visit.MethodChoice
import darcy.veterinary.presentation.desktop.visit.NotesFields
import darcy.veterinary.presentation.desktop.visit.QuestionLinesHeight
import darcy.veterinary.presentation.desktop.visit.Title
import darcy.veterinary.presentation.desktop.visit.allergyList
import darcy.veterinary.presentation.desktop.visit.conditionList
import darcy.veterinary.presentation.desktop.visit.stepsDone
import darcy.veterinary.presentation.desktop.visit.visitState
import darcy.veterinary.presentation.print.ReceiptPrinting
import java.time.LocalDateTime

/** The undo question has a reason box under the bill, which leaves less room for its lines. */
private val UndoLinesHeight = 120.dp

/** Below this the top of the page is lower, to leave room for the list. */
private val TallPage = 760.dp

/** The date a line of a list begins with. */
private val DateWidth = 150.dp

private val StateWidth = 132.dp

/**
 * One pet. Who it is stays at the top, then its notes, visits and bills, each on a tab of its own. The way back is at
 * the bottom, outside what scrolls.
 */
@Composable
fun PetDetailScreen(
    viewModel: PetDetailViewModel,
    printing: ReceiptPrinting,
    onBack: (() -> Unit)? = null,
    onOpen: (Screen) -> Unit
) {
    val chart = viewModel.chart
    var allergiesCut by remember { mutableStateOf(false) }

    val strings = LocalStrings.current
    val failed = viewModel.message.let { it != null && it != UiMessage.SAVED } ||
        viewModel.paidBills.any { printing.messageFor(it).let { sent -> sent != null && sent != UiMessage.SENT_TO_PRINTER } }
    ShowPageFacts(
        chart?.takeUnless { failed }?.patient?.let { pet ->
            PageFacts.Pet(
                pet.name,
                pet.allergies.map(strings::allergyAlert) + pet.medicalConditions.map(strings::conditionAlert)
            )
        }
    )

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .ignoreSecondClick { listOf(viewModel.page, viewModel.question, viewModel.pendingDiscard, viewModel.tab) }
    ) {
        val low = maxHeight < TallPage
        Column(Modifier.fillMaxSize()) {
            val viewing = viewModel.page == PetPage.VIEW
            if (chart == null) {
                Spacer(Modifier.weight(1f))
            } else {
                Header(viewModel, chart, low, compact = !viewing, onCut = { allergiesCut = it }, onOpen = onOpen)
                if (viewing) {
                    PetTabs({ viewModel.tab }, chart.invoices.count { it.paymentStatus == PaymentStatus.UNPAID }, viewModel::showTab)
                    // Keyed, so that each tab keeps its own place in its list.
                    key(viewModel.tab) {
                        val list = viewModel.place.scroll.getValue(viewModel.tab)
                        LazyScrollArea(
                            Modifier.weight(1f).fillMaxWidth(),
                            list,
                            edgeToEdge = true,
                            // Old bills that were cancelled have no button, so nothing on them can be reached by Tab.
                            keys = viewModel.tab == PetTab.BILLS &&
                                chart.invoices.all { it.appointmentId == null && it.paymentStatus == PaymentStatus.VOIDED }
                        ) {
                            // A warning too long for the top is given in full here. The line is there also when there
                            // is nothing on it: one that came later would be above what the list stays with.
                            item(key = "warnings") {
                                if (allergiesCut) Warnings(chart) else Spacer(Modifier.height(1.dp))
                            }
                            when (viewModel.tab) {
                                PetTab.NOTES -> notes(viewModel, chart)
                                PetTab.VISITS -> visits(viewModel, chart, onOpen)
                                PetTab.BILLS -> bills(viewModel, printing, chart, onOpen)
                            }
                        }
                    }
                } else {
                    // Keyed, so each form starts at its top.
                    key(viewModel.page) {
                        ScrollArea(Modifier.weight(1f).fillMaxWidth().padding(start = PageStart - 6.dp, top = 6.dp)) {
                            OpenForm(viewModel)
                        }
                    }
                }
            }
            Footer(viewModel, printing, onOpen, onBack ?: { onOpen(Screen.Pets) })
        }
    }

    Questions(viewModel, printing)
}

/**
 * The pet large, its facts, its owner and everything to be careful about, with the page's main button. [compact] is
 * for a form, which only needs to say who it is for.
 */
@Composable
private fun Header(
    viewModel: PetDetailViewModel,
    chart: PatientChartViewData,
    low: Boolean,
    compact: Boolean,
    onCut: (Boolean) -> Unit,
    onOpen: (Screen) -> Unit
) = OnSoft {
    val strings = LocalStrings.current
    val pet = chart.patient
    val small = DarcyTheme.caption
    val text = if (low) small else DarcyTheme.body
    val picture = if (compact) 64.dp else if (low) 128.dp else 160.dp

    Row(
        Modifier.fillMaxWidth().background(DarcyTheme.colors.background)
            .padding(start = PageStart, top = if (low) 10.dp else 20.dp, end = PageEnd, bottom = if (low) 10.dp else 20.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PixelImage(animalPicture(pet.species), picture, description = null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (low) 2.dp else 4.dp)) {
            CutLine(pet.name, style = with(DarcyTheme.pixelType) { if (compact) name else if (low) title else big })
            if (!compact) Text(strings.facts(chart, viewModel.age), style = text)
            // The phone number keeps its place; a long name is what gets cut.
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CutLine(chart.owner.fullName, Modifier.weight(1f, fill = false), style = text)
                Text("· ${chart.owner.phoneNumber}", Modifier.widthIn(max = 200.dp), style = text)
            }
            if (!compact) chart.owner.email?.let { CutLine(it, style = small) }
            if (pet.allergies.isNotEmpty() || pet.medicalConditions.isNotEmpty()) {
                Box(Modifier.padding(top = 4.dp)) {
                    HealthAlert(pet.allergies, pet.medicalConditions, maxLines = if (low) 2 else 3, onCut = onCut)
                }
            }
        }
        if (!compact) {
            Column(Modifier.width(IntrinsicSize.Max), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MainButton(
                    strings.newVisit, { onOpen(Screen.NewVisit(pet.id)) },
                    modifier = Modifier.fillMaxWidth(), icon = PixelIcon.PLUS
                )
                MoreMenu(
                    strings.editData,
                    listOf(
                        strings.editPet to { viewModel.editPet(strings) },
                        strings.editOwner to viewModel::editOwner
                    ),
                    Modifier.fillMaxWidth(),
                    strong = true
                )
            }
        }
    }
}

/** Such as "Kelinci, Rex, betina, 2 tahun, 1,8 kg, lahir 3 Mei 2024", with what is known. */
private fun Strings.facts(chart: PatientChartViewData, age: PetAge?): String = with(chart.patient) {
    listOfNotNull(
        kindAndBreed(species, breed),
        sex?.let { sex(it).lowercase() },
        // Neither is parted from its unit at the end of a line.
        age?.let {
            when (it) {
                is PetAge.Years -> ageYears(it.count)
                is PetAge.Months -> ageMonths(it.count)
            }.replace(' ', '\u00A0')
        },
        weightKg?.let { "${formatWeight(it)}\u00A0kg" },
        // Nor is a date broken in two.
        dateOfBirth?.let { bornOn(shortDateWithYear(it).replace(' ', '\u00A0')) }
    ).joinToString(", ")
}

@Composable
private fun Warnings(chart: PatientChartViewData) {
    val strings = LocalStrings.current
    Column(
        Modifier.fillMaxWidth().padding(start = PageStart, top = 12.dp, end = PageEnd),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        with(chart.patient) {
            if (allergies.isNotEmpty()) AlertBlock(strings.allergyList(allergies))
            if (medicalConditions.isNotEmpty()) AlertBlock(strings.conditionList(medicalConditions))
        }
    }
}

private fun LazyListScope.notes(viewModel: PetDetailViewModel, chart: PatientChartViewData) {
    if (chart.records.isEmpty()) return empty { it.noNotes }
    // The bill of the visit a note is from, to show what it came to.
    val billed = chart.invoices.filter { it.paymentStatus != PaymentStatus.VOIDED }.mapNotNull { bill ->
        bill.appointmentId?.let { it to bill }
    }.toMap()
    items(chart.records, key = { it.id }) { record ->
        NoteLine(viewModel, record, record.appointmentId?.let(billed::get))
    }
}

@Composable
private fun NoteLine(viewModel: PetDetailViewModel, record: RecordTimelineRow, bill: InvoiceTimelineRow?) {
    val strings = LocalStrings.current
    val colors = DarcyTheme.colors
    val earlier = viewModel.revisions[record.id].orEmpty()
    val showsEarlier = viewModel.place.showsEarlier[record.id] == true

    ListLine {
        DateColumn(record.recordedAt)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(record.diagnosis, fontWeight = FontWeight.Bold)
            Text(record.treatment)
            if (record.notes.isNotBlank()) Text(record.notes)
            record.veterinarianName?.let { Text(it, color = colors.textSecondary) }
            // Under what it is about, and above where the versions open.
            if (earlier.isNotEmpty()) {
                QuietButton(
                    if (showsEarlier) strings.hidePreviousVersions else strings.showPreviousVersions,
                    opensAndCloses { viewModel.place.showsEarlier[record.id] = !showsEarlier }
                )
            }
            if (showsEarlier) {
                earlier.forEach {
                    Column(Modifier.padding(start = 16.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(strings.replacedOn(strings.moment(it.changedAt)), color = colors.textSecondary)
                        Text(it.diagnosis, fontWeight = FontWeight.Bold)
                        Text(it.treatment)
                        if (it.notes.isNotBlank()) Text(it.notes)
                        // Said even when empty, so a change of only the name can be seen.
                        Text("${strings.vet}: ${it.veterinarianName ?: strings.vetNotRecorded}")
                    }
                }
            }
        }
        // Beside the note rather than under it, so that more of them are in view.
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (bill != null) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(formatMoney(bill.total), fontWeight = FontWeight.Bold)
                    if (bill.paymentStatus == PaymentStatus.UNPAID) {
                        Text(strings.billStatus(bill.paymentStatus), color = colors.textSecondary)
                    }
                }
            }
            QuietButton(strings.correctRecord, { viewModel.correct(record.id) })
        }
    }
}

private fun LazyListScope.visits(viewModel: PetDetailViewModel, chart: PatientChartViewData, onOpen: (Screen) -> Unit) {
    if (chart.appointments.isEmpty()) return empty { it.noVisitsYet }
    // A visit that is paid and not yet finished is a step further.
    val paid = chart.invoices.filter { it.paymentStatus == PaymentStatus.PAID }.mapNotNullTo(HashSet()) { it.appointmentId }
    items(chart.appointments, key = { it.id }) { visit ->
        VisitLine(visit, viewModel.vetOf(visit), isPaid = visit.id in paid) { onOpen(Screen.VisitDetail(visit.id)) }
    }
}

@Composable
private fun VisitLine(visit: AppointmentTimelineRow, vet: String?, isPaid: Boolean, onOpen: () -> Unit) {
    val strings = LocalStrings.current

    ListLine {
        DateColumn(visit.scheduledAt, time = true)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(strings.visitType(visit.visitType), fontWeight = FontWeight.Bold)
            Text(visit.reason)
            vet?.let { Text(it, color = DarcyTheme.colors.textSecondary) }
        }
        // As on Hari Ini. A cancelled visit has no blocks.
        Column(Modifier.width(StateWidth), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            stepsDone(visit.status, isPaid)?.let { VisitBlocks(it) }
            Text(strings.visitState(visit.status, isPaid), style = DarcyTheme.caption)
        }
        StrongButton(strings.openVisit, onOpen)
    }
}

private fun LazyListScope.bills(
    viewModel: PetDetailViewModel,
    printing: ReceiptPrinting,
    chart: PatientChartViewData,
    onOpen: (Screen) -> Unit
) {
    if (chart.invoices.isEmpty()) return empty { it.noBills }
    items(chart.invoices, key = { it.id }) { BillLine(viewModel, printing, it, onOpen) }
}

/** A bill with its services. One that has a visit is dealt with there; an older one is dealt with here. */
@Composable
private fun BillLine(
    viewModel: PetDetailViewModel,
    printing: ReceiptPrinting,
    bill: InvoiceTimelineRow,
    onOpen: (Screen) -> Unit
) {
    val strings = LocalStrings.current
    val visitId = bill.appointmentId
    val paid = bill.paymentStatus == PaymentStatus.PAID

    ListLine {
        Column(Modifier.width(DateWidth)) {
            Text(strings.shortDateWithYear(bill.issuedAt.toLocalDate()), style = DarcyTheme.pixelType.small)
            Text(strings.billStatus(bill.paymentStatus), fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BillLines(bill.items, bill.total)
            if (paid) Text(strings.paidBy(bill.paymentMethod))
            Buttons {
                if (visitId != null) {
                    StrongButton(strings.openVisit, { onOpen(Screen.VisitDetail(visitId)) })
                } else if (bill.paymentStatus == PaymentStatus.UNPAID) {
                    StrongButton(strings.pay, { viewModel.ask(bill.id, BillAction.PAY) })
                }
                if (paid) PrintReceiptButton(bill.id, printing) { onOpen(Screen.ReceiptSettings(it)) }
                if (visitId == null) {
                    if (bill.paymentStatus == PaymentStatus.UNPAID) {
                        Rare(strings.voidBill) { viewModel.ask(bill.id, BillAction.VOID) }
                    } else if (bill.id in viewModel.undoableBills) {
                        Rare(strings.undoPayment) { viewModel.ask(bill.id, BillAction.UNDO) }
                    }
                }
            }
            if (paid) PrintStatus(bill.id, printing)
        }
    }
}

/** What is seldom done with a line, behind a word. */
@Composable
private fun Rare(action: String, onPick: () -> Unit) {
    MoreMenu(LocalStrings.current.moreActions, listOf(action to onPick))
}

/** Nothing on a tab. The next thing to do is the main button above. */
private fun LazyListScope.empty(sentence: (Strings) -> String) {
    item(key = "empty") {
        Text(
            sentence(LocalStrings.current),
            Modifier.fillMaxWidth().padding(start = PageStart, top = 24.dp, end = PageEnd, bottom = 16.dp),
            textAlign = TextAlign.Center
        )
    }
}

/** One line of a tab's list, with a thin line under it and no box around it. */
@Composable
private fun ListLine(content: @Composable RowScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = PageStart, top = 10.dp, end = PageEnd, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            content = content
        )
        Spacer(Modifier.fillMaxWidth().padding(start = PageStart, end = PageEnd).height(2.dp).background(DarcyTheme.colors.border))
    }
}

@Composable
private fun DateColumn(value: LocalDateTime, time: Boolean = false) {
    val strings = LocalStrings.current
    Column(Modifier.width(DateWidth)) {
        Text(strings.shortDateWithYear(value.toLocalDate()), style = DarcyTheme.pixelType.small)
        if (time) Text(strings.listTime(value.toLocalTime()), style = DarcyTheme.pixelType.small)
    }
}

@Composable
private fun OpenForm(viewModel: PetDetailViewModel) {
    val strings = LocalStrings.current
    when (viewModel.page) {
        PetPage.VIEW -> Unit
        PetPage.EDIT_OWNER -> Form(LocalStrings.current.editOwner) {
            OwnerCorrection(viewModel.ownerForm, viewModel.message, viewModel::changeOwner)
        }
        PetPage.EDIT_PET -> Form(strings.editPet) {
            PetFormFields(viewModel.petForm, viewModel::changePet, viewModel::breedsUsed, viewModel.message)
        }
        PetPage.EDIT_RECORD -> Form(strings.correctRecord) {
            NotesFields(viewModel.recordForm, viewModel.knownVets, viewModel.message, viewModel::changeRecord)
        }
    }
}

/** The boxes for an owner, for a column that already has its title. */
@Composable
internal fun OwnerCorrection(form: OwnerFormState, message: UiMessage?, onChange: (OwnerFormState) -> Unit) {
    val strings = LocalStrings.current
    fun problem(vararg fields: UiMessage) = message?.takeIf { it in fields }?.let(strings::message)

    LabeledField(
        strings.ownerName, form.name, { onChange(form.copy(name = it)) },
        error = problem(UiMessage.OWNER_NAME_REQUIRED)
    )
    LabeledField(
        strings.phone, form.phone, { onChange(form.copy(phone = it)) },
        error = problem(UiMessage.PHONE_REQUIRED, UiMessage.PHONE_TAKEN)
    )
    LabeledField(strings.ownerEmail, form.email, { onChange(form.copy(email = it)) })
}

/**
 * What is wrong or was saved, then the way back. Beside it the owner's other pets and one more for them, or the form's
 * main button.
 */
@Composable
private fun Footer(
    viewModel: PetDetailViewModel,
    printing: ReceiptPrinting,
    onOpen: (Screen) -> Unit,
    onBack: () -> Unit
) {
    val strings = LocalStrings.current
    val colors = DarcyTheme.colors
    val viewing = viewModel.page == PetPage.VIEW

    // What is cut off above it then reads as going on further.
    Spacer(Modifier.fillMaxWidth().height(2.dp).background(colors.border))
    Column(
        Modifier.padding(start = PageStart, top = 8.dp, end = PageEnd, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // A question shows its own message.
        viewModel.message?.takeIf { viewModel.question == null }?.let {
            Text(strings.message(it), color = if (it == UiMessage.SAVED) colors.textPrimary else colors.warning)
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            QuietButton(strings.back, { if (viewing) onBack() else viewModel.closeForm() })
            Box(Modifier.weight(1f)) {
                // Said once here and not at each bill, and where it moves nothing as it comes and goes. Only beside
                // the bills, as it is about their buttons.
                if (viewing && viewModel.tab == PetTab.BILLS) PrinterTaken(viewModel.paidBills, printing)
            }
            val chart = viewModel.chart
            if (!viewing) {
                MainButton(strings.save, viewModel::save)
            } else if (chart != null) {
                val others = viewModel.otherPets
                if (others.isNotEmpty()) {
                    MoreMenu(
                        "${strings.otherPets} (${others.size})",
                        others.map { pet ->
                            "${pet.name} (${strings.species(pet.species)})" to { onOpen(Screen.PetDetail(pet.id)) }
                        }
                    )
                }
                QuietButton(strings.addPetTitle, { onOpen(Screen.AddPet(chart.owner.id)) }, icon = PixelIcon.PLUS)
            }
        }
    }
}

@Composable
private fun Questions(viewModel: PetDetailViewModel, printing: ReceiptPrinting) {
    val strings = LocalStrings.current

    viewModel.question?.let { asked ->
        val bill: @Composable (Dp) -> Unit = { linesHeight ->
            Text(asked.petName, fontWeight = FontWeight.Bold)
            BillLines(asked.lines, asked.total, linesHeight)
        }
        when (asked.action) {
            BillAction.PAY -> ConfirmDialog(
                strings.payTitle, strings.payBody, strings.payConfirm, strings.payDismiss,
                viewModel::confirm, viewModel::dismiss, confirmEnabled = viewModel.method != null
            ) {
                bill(QuestionLinesHeight)
                MethodChoice(viewModel.method, viewModel::chooseMethod)
            }
            BillAction.VOID -> ConfirmDialog(
                strings.voidTitle, strings.voidBody, strings.voidBill, strings.back,
                viewModel::confirm, viewModel::dismiss
            ) { bill(QuestionLinesHeight) }
            BillAction.UNDO -> ConfirmDialog(
                strings.undoTitle, "${strings.undoBillBody} ${strings.undoMoney} ${strings.receiptTakeBack}",
                strings.undoPayment, strings.back,
                onConfirm = {
                    // What was said about the receipt of this payment must not stand beside the next one.
                    if (viewModel.undoReason.isNotBlank()) printing.forget(asked.billId)
                    viewModel.confirm()
                },
                onDismiss = viewModel::dismiss
            ) {
                bill(UndoLinesHeight)
                LabeledField(
                    strings.undoReason, viewModel.undoReason, viewModel::changeUndoReason,
                    error = viewModel.message?.let(strings::message)
                )
            }
        }
    }

    if (viewModel.pendingDiscard) {
        DiscardDialog(viewModel::discard, viewModel::keepTyping)
    }
}

@Composable
private fun Form(title: String, fields: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.widthIn(max = PetFormWidth), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Title(title)
        fields()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(buttons: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) { buttons() }
}

private fun Strings.moment(value: LocalDateTime): String =
    "${date(value.toLocalDate())}, ${listTime(value.toLocalTime())}"
