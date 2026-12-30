package darcy.veterinary.presentation.desktop.pets

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.application.AppointmentTimelineRow
import darcy.veterinary.application.BillingService
import darcy.veterinary.application.ClinicWorkspaceFacade
import darcy.veterinary.application.MedicalRecordService
import darcy.veterinary.application.OwnerService
import darcy.veterinary.application.PatientChartViewData
import darcy.veterinary.application.PatientService
import darcy.veterinary.application.VisitService
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.MedicalRecordRevision
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.Pet
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.newvisit.OwnerFormState
import darcy.veterinary.presentation.desktop.newvisit.PetFormState
import darcy.veterinary.presentation.desktop.newvisit.breedsToSuggest
import darcy.veterinary.presentation.desktop.newvisit.showing
import darcy.veterinary.presentation.desktop.newvisit.toFormState
import darcy.veterinary.presentation.desktop.newvisit.update
import darcy.veterinary.presentation.desktop.newvisit.validate
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.visit.NotesForm
import java.time.Clock
import java.time.LocalDate
import java.time.Period

/** The pet's page, or a form opened from it. */
enum class PetPage { VIEW, EDIT_OWNER, EDIT_PET, EDIT_RECORD }

/** The three lists of a pet's page. */
enum class PetTab { NOTES, VISITS, BILLS }

/** Where on a pet's page one was: the open tab, how far down each, and the records whose earlier versions show. */
class PetPlace {
    var tab by mutableStateOf(PetTab.NOTES)
    val scroll: Map<PetTab, LazyListState> = PetTab.entries.associateWith { LazyListState() }
    val showsEarlier = mutableStateMapOf<String, Boolean>()
}

/** What can be done here with a bill that has no visit: pay or cancel it, or undo today's payment. */
enum class BillAction { PAY, VOID, UNDO }

/** What the question about a bill shows. */
data class BillQuestion(
    val billId: String,
    val action: BillAction,
    val petName: String,
    val lines: List<InvoiceItem>,
    val total: Money
)

sealed interface PetAge {
    data class Years(val count: Int) : PetAge
    data class Months(val count: Int) : PetAge
}

/** Everything about one pet: its owner, visits, records and bills, and the corrections that can be made. */
class PetDetailViewModel(
    private val petId: String,
    private val workspace: ClinicWorkspaceFacade,
    private val owners: OwnerService,
    private val patients: PatientService,
    private val records: MedicalRecordService,
    private val billing: BillingService,
    visits: VisitService,
    private val clock: Clock = Clock.systemDefaultZone(),
    /** Given when coming back to the page, so that it is as it was left. */
    val place: PetPlace = PetPlace()
) {
    val tab: PetTab get() = place.tab

    fun showTab(tab: PetTab) {
        place.tab = tab
    }

    /** Null when the pet could not be opened. */
    var chart: PatientChartViewData? by mutableStateOf(null)
        private set

    var otherPets: List<Pet> by mutableStateOf(emptyList())
        private set

    /** The earlier versions of each record that has been corrected, newest first. */
    var revisions: Map<String, List<MedicalRecordRevision>> by mutableStateOf(emptyMap())
        private set

    var page by mutableStateOf(PetPage.VIEW)
        private set

    var message: UiMessage? by mutableStateOf(null)
        private set

    var ownerForm by mutableStateOf(OwnerFormState())
        private set

    var petForm by mutableStateOf(PetFormState())
        private set

    var recordForm by mutableStateOf(NotesForm())
        private set

    var question: BillQuestion? by mutableStateOf(null)
        private set

    var pendingDiscard by mutableStateOf(false)
        private set

    /** How the bill in the payment question was paid. Null until the user picks one. */
    var method: PaymentMethod? by mutableStateOf(null)
        private set

    var undoReason by mutableStateOf("")
        private set

    /** The bills whose payment can be undone here. */
    var undoableBills: Set<String> by mutableStateOf(emptySet())
        private set

    /** The bills that have a receipt. */
    val paidBills: List<String>
        get() = chart?.invoices.orEmpty().filter { it.paymentStatus == PaymentStatus.PAID }.map { it.id }

    /** The forms as they were opened, to tell whether anything was typed. */
    private var openedOwner = OwnerFormState()
    private var openedPet = PetFormState()
    private var openedRecord = NotesForm()
    private var recordId: String? = null

    val knownVets: List<String> = runCatching { visits.knownVets() }.getOrDefault(emptyList())

    /** The clinic's breeds of one kind, to suggest. */
    fun breedsUsed(species: String): List<String> = patients.breedsToSuggest(species)

    /** From the birth date when there is one, otherwise the age that was stored. */
    val age: PetAge?
        get() {
            val pet = chart?.patient ?: return null
            val born = pet.dateOfBirth ?: return pet.age?.let(PetAge::Years)
            val lived = Period.between(born, LocalDate.now(clock))
            return if (lived.years > 0) PetAge.Years(lived.years) else PetAge.Months(maxOf(lived.months, 0))
        }

    val hasUnsavedChanges: Boolean
        get() = when (page) {
            PetPage.VIEW -> undoReason.isNotBlank()
            PetPage.EDIT_OWNER -> ownerForm != openedOwner
            // Opening or closing the details is not typing.
            PetPage.EDIT_PET -> petForm.copy(showDetails = openedPet.showDetails) != openedPet
            PetPage.EDIT_RECORD -> recordForm != openedRecord
        }

    init {
        try {
            load()
        } catch (error: Exception) {
            Errors.note(error)
            message = UiMessage.LOAD_FAILED
        }
    }

    /** The vet on the visit's record when it has one, as that is where a correction is made. */
    fun vetOf(visit: AppointmentTimelineRow): String? {
        val record = chart?.records?.firstOrNull { it.appointmentId == visit.id }
        return if (record == null) visit.veterinarianName else record.veterinarianName
    }

    fun editOwner() {
        val owner = chart?.owner ?: return
        openedOwner = OwnerFormState(owner.fullName, owner.phoneNumber, owner.email.orEmpty())
        ownerForm = openedOwner
        open(PetPage.EDIT_OWNER)
    }

    /** [strings] gives the decimal mark the weight is filled in with. */
    fun editPet(strings: Strings = IndonesianStrings) {
        if (chart == null) return
        try {
            openedPet = patients.getPet(petId).toFormState(strings).copy(showDetails = true)
        } catch (error: Exception) {
            Errors.note(error)
            message = UiMessage.LOAD_FAILED
            return
        }
        petForm = openedPet
        open(PetPage.EDIT_PET)
    }

    fun correct(recordId: String) {
        val record = chart?.records?.firstOrNull { it.id == recordId } ?: return
        this.recordId = recordId
        openedRecord = NotesForm(record.diagnosis, record.treatment, record.notes, record.veterinarianName.orEmpty())
        recordForm = openedRecord
        open(PetPage.EDIT_RECORD)
    }

    fun changeOwner(form: OwnerFormState) {
        message = null
        ownerForm = form
    }

    fun changePet(form: PetFormState) {
        message = null
        petForm = form
    }

    fun changeRecord(form: NotesForm) {
        message = null
        recordForm = form
    }

    /** Saves the open form and returns to the page. A form nothing was typed into is only closed. */
    fun save() {
        if (page == PetPage.VIEW) return
        message = null
        if (!hasUnsavedChanges) {
            page = PetPage.VIEW
            return
        }
        try {
            message = when (page) {
                PetPage.EDIT_OWNER -> saveOwner()
                PetPage.EDIT_PET -> savePet()
                PetPage.EDIT_RECORD -> saveRecord()
                PetPage.VIEW -> null
            }
        } catch (error: Exception) {
            Errors.note(error)
            message = UiMessage.UNEXPECTED
        }
        if (message == null) {
            page = PetPage.VIEW
            showSaved()
        }
    }

    /** Back from a form to the page, asking first when something was typed. */
    fun closeForm() {
        if (hasUnsavedChanges) pendingDiscard = true else discard()
    }

    /** Drops what was typed: the reason in the question, or else the open form. */
    fun discard() {
        pendingDiscard = false
        if (question != null) {
            closeQuestion()
        } else {
            page = PetPage.VIEW
            message = null
        }
    }

    fun keepTyping() {
        pendingDiscard = false
    }

    /** Puts the question about a bill that has no visit. A bill with a visit is handled there. */
    fun ask(billId: String, action: BillAction) {
        if (page != PetPage.VIEW) return
        message = null
        try {
            val bill = billing.getInvoice(billId)
            val petName = chart?.patient?.name ?: return
            val applies = bill.petId == petId && if (action == BillAction.UNDO) {
                billing.canUndoOwnPayment(bill)
            } else {
                bill.appointmentId == null && bill.paymentStatus == PaymentStatus.UNPAID
            }
            if (!applies) {
                load()
                return
            }
            if (action == BillAction.PAY && bill.total().amount == 0L) {
                message = UiMessage.BILL_TOTAL_ZERO
                return
            }
            question = BillQuestion(bill.id, action, petName, bill.items, bill.total())
        } catch (error: Exception) {
            Errors.note(error)
            message = UiMessage.UNEXPECTED
        }
    }

    fun chooseMethod(method: PaymentMethod) {
        if (question?.action != BillAction.PAY) return
        message = null
        this.method = method
    }

    fun changeUndoReason(text: String) {
        message = null
        undoReason = text
    }

    /** Takes the question back, asking first when a reason was typed into it. */
    fun dismiss() {
        if (undoReason.isBlank()) closeQuestion() else pendingDiscard = true
    }

    private fun closeQuestion() {
        question = null
        method = null
        undoReason = ""
        message = null
    }

    fun confirm() {
        val asked = question ?: return
        val chosen = method
        val reason = undoReason
        if (asked.action == BillAction.PAY && chosen == null) {
            message = UiMessage.METHOD_REQUIRED
            return
        }
        if (asked.action == BillAction.UNDO && reason.isBlank()) {
            message = UiMessage.UNDO_REASON_REQUIRED
            return
        }
        // Closed before anything is done, so a second press finds no question to answer.
        closeQuestion()
        try {
            when (asked.action) {
                BillAction.PAY -> {
                    checkStillUnpaid(asked.billId)
                    billing.markAsPaid(asked.billId, checkNotNull(chosen))
                }
                BillAction.VOID -> {
                    checkStillUnpaid(asked.billId)
                    billing.voidInvoice(asked.billId)
                }
                // Checks for itself that it is still the day of the payment.
                BillAction.UNDO -> billing.undoOwnPayment(asked.billId, reason)
            }
        } catch (error: Exception) {
            Errors.note(error)
            runCatching { load() }
            message = UiMessage.UNEXPECTED
            return
        }
        showSaved()
    }

    private fun checkStillUnpaid(billId: String) {
        check(billing.getInvoice(billId).paymentStatus == PaymentStatus.UNPAID) { "The bill is no longer unpaid." }
    }

    private fun open(form: PetPage) {
        message = null
        page = form
    }

    /** Reads the page again after a save. */
    private fun showSaved() {
        message = try {
            load()
            UiMessage.SAVED
        } catch (error: Exception) {
            Errors.note(error)
            // It was saved, so don't show the old page as if it wasn't.
            chart = null
            UiMessage.LOAD_FAILED
        }
    }

    /** The reason the owner was not saved, or null when they were. */
    private fun saveOwner(): UiMessage? {
        return owners.correct(owners.getOwner(chart!!.owner.id), ownerForm)
    }

    private fun savePet(): UiMessage? {
        petForm.validate(LocalDate.now(clock))?.let {
            petForm = petForm.showing(it)
            return it
        }
        patients.update(patients.getPet(petId), petForm)
        return null
    }

    private fun saveRecord(): UiMessage? {
        val form = recordForm
        if (form.diagnosis.isBlank()) return UiMessage.DIAGNOSIS_REQUIRED
        if (form.treatment.isBlank()) return UiMessage.TREATMENT_REQUIRED
        records.updateRecord(recordId!!, form.diagnosis, form.treatment, form.notes, form.vet)
        return null
    }

    private fun load() {
        val loaded = workspace.patientChart(petId)
        otherPets = patients.listPetsByOwner(loaded.owner.id)
            .filter { it.id != petId }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        revisions = records.listRevisionsOf(loaded.records.map { it.id })
            .mapValues { (_, versions) -> versions.sortedByDescending { it.changedAt } }
        undoableBills = billing.listInvoicesByPet(petId)
            .filter(billing::canUndoOwnPayment)
            .mapTo(HashSet()) { it.id }
        chart = loaded
    }
}
