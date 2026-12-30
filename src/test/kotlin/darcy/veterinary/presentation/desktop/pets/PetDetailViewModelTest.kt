package darcy.veterinary.presentation.desktop.pets

import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService.CONSULTATION
import darcy.veterinary.domain.model.ClinicService.GROOMING
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.Pet
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.today.TodayFixture
import darcy.veterinary.repository.InvoiceRepository
import darcy.veterinary.repository.PetRepository
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FaultyBills(private val real: InvoiceRepository) : InvoiceRepository by real {
    var refuses = false
    override fun save(invoice: Invoice): Invoice {
        check(!refuses) { "disk full" }
        return real.save(invoice)
    }
}

class PetDetailViewModelTest {
    private lateinit var storedPets: FaultyPets
    private lateinit var storedBills: FaultyBills
    private val fixture = TodayFixture(
        wrapBills = { real -> FaultyBills(real).also { storedBills = it } },
        wrapPets = { real -> FaultyPets(real).also { storedPets = it } }
    )

    private fun open(petId: String = fixture.milo.id) = PetDetailViewModel(
        petId, fixture.workspace, fixture.owners, fixture.patients, fixture.records, fixture.billing,
        fixture.visits, fixture.clock
    )

    private fun milo() = fixture.patients.getPet(fixture.milo.id)

    private fun budi() = fixture.owners.getOwner(fixture.milo.ownerId)

    private fun record(vet: String? = "drh. Andi") = fixture.records.createRecord(
        fixture.milo.id, "Flu", "Istirahat", "Minum", veterinarianName = vet
    )

    private fun oldBill() = fixture.billing.createInvoice(fixture.milo.id, listOf(CONSULTATION.toItem(), GROOMING.toItem()))

    private fun payments(billId: String) =
        fixture.billing.listStatusHistory(billId).count { it.toStatus == PaymentStatus.PAID }

    // What is shown

    @Test
    fun `the page lists every visit, record and bill`() {
        repeat(7) {
            fixture.visit("2026-12-2${it}T08:00")
            record()
            oldBill()
        }

        val chart = assertNotNull(open().chart)

        assertEquals(listOf(7, 7, 7), listOf(chart.appointments.size, chart.records.size, chart.invoices.size))
    }

    @Test
    fun `the page opens on Catatan dokter`() {
        assertEquals(PetTab.NOTES, open().tab)
    }

    @Test
    fun `the tab stays after a payment and after a correction`() {
        val recordId = record().id
        val billId = oldBill().id
        val viewModel = open()

        viewModel.showTab(PetTab.BILLS)
        viewModel.ask(billId, BillAction.PAY)
        viewModel.chooseMethod(PaymentMethod.CASH)
        viewModel.confirm()
        assertEquals(PetTab.BILLS, viewModel.tab)

        viewModel.showTab(PetTab.NOTES)
        viewModel.correct(recordId)
        viewModel.changeRecord(viewModel.recordForm.copy(diagnosis = "Pilek"))
        viewModel.save()
        assertEquals(PetTab.NOTES, viewModel.tab)
    }

    @Test
    fun `the owner's other pets are listed`() {
        val coco = fixture.patients.registerPet(fixture.milo.ownerId, "Coco", "DOG")

        assertEquals(listOf(coco), open().otherPets)
    }

    @Test
    fun `a pet that cannot be opened says so`() {
        val viewModel = open("PET-gone")

        assertNull(viewModel.chart)
        assertEquals(UiMessage.LOAD_FAILED, viewModel.message)
    }

    @Test
    fun `opening the page again shows what changed elsewhere`() {
        assertEquals(0, open().chart!!.appointments.size)

        fixture.visit("2026-12-24T09:00")

        assertEquals(1, open().chart!!.appointments.size)
    }

    @Test
    fun `the age comes from the birth date when there is one`() {
        fun age(born: LocalDate?, stored: Int? = null): PetAge? {
            fixture.patients.updatePet(fixture.milo.id, "Milo", "CAT", age = stored, dateOfBirth = born)
            return open().age
        }

        assertEquals(PetAge.Years(2), age(LocalDate.of(2024, 12, 24), stored = 9))
        assertEquals(PetAge.Years(1), age(LocalDate.of(2024, 12, 25)))
        assertEquals(PetAge.Months(5), age(LocalDate.of(2026, 7, 1)))
        assertEquals(PetAge.Years(9), age(null, stored = 9))
        assertNull(age(null))
    }

    // The owner

    @Test
    fun `the owner can be corrected`() {
        val viewModel = open()
        viewModel.editOwner()
        assertFalse(viewModel.hasUnsavedChanges)

        viewModel.changeOwner(viewModel.ownerForm.copy(name = "Budi S.", phone = "0811222333", email = "b@x.id"))
        assertTrue(viewModel.hasUnsavedChanges)
        viewModel.save()

        assertEquals("Budi S." to "0811222333", budi().fullName to budi().phoneNumber)
        assertEquals("b@x.id", budi().email)
        assertEquals(PetPage.VIEW, viewModel.page)
        assertEquals(UiMessage.SAVED, viewModel.message)
        assertEquals("Budi S.", viewModel.chart!!.owner.fullName)
        assertFalse(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `another owner's phone number is refused however it is written`() {
        fixture.owners.registerOwner("Sari", "0813-999-888")

        listOf("0813999888", "+62 813 999 888", "62813999888", "0813 999 888").forEach { phone ->
            val viewModel = open()
            viewModel.editOwner()
            viewModel.changeOwner(viewModel.ownerForm.copy(name = "Changed", phone = phone))

            viewModel.save()

            assertEquals(UiMessage.PHONE_TAKEN, viewModel.message, phone)
            assertEquals(PetPage.EDIT_OWNER, viewModel.page)
            assertEquals(phone, viewModel.ownerForm.phone)
            assertEquals("Budi Santoso" to "0812345678", budi().fullName to budi().phoneNumber)
        }
    }

    @Test
    fun `an owner's own number can be written another way`() {
        val viewModel = open()
        viewModel.editOwner()
        viewModel.changeOwner(viewModel.ownerForm.copy(phone = "+62 812-345-678"))

        viewModel.save()

        assertEquals("+62 812-345-678", budi().phoneNumber)
    }

    @Test
    fun `a name can be corrected when an older entry already shares the number`() {
        fixture.owners.registerOwner("Budi lagi", "+62812345678")
        val viewModel = open()
        viewModel.editOwner()
        viewModel.changeOwner(viewModel.ownerForm.copy(name = "Budi S."))

        viewModel.save()

        assertEquals("Budi S.", budi().fullName)
    }

    @Test
    fun `a number that stays the same is not checked, even without a digit in it`() {
        fixture.owners.updateOwner(fixture.milo.ownerId, "Budi Santoso", "belum ada")
        val viewModel = open()
        viewModel.editOwner()
        viewModel.changeOwner(viewModel.ownerForm.copy(name = "Budi S."))

        viewModel.save()

        assertEquals(UiMessage.SAVED, viewModel.message)
        assertEquals("Budi S." to "belum ada", budi().fullName to budi().phoneNumber)
    }

    @Test
    fun `retyping a number into an older double of it says it is taken`() {
        fixture.owners.registerOwner("Budi lagi", "+62812345678")
        val viewModel = open()
        viewModel.editOwner()
        viewModel.changeOwner(viewModel.ownerForm.copy(phone = "+62812345678"))

        viewModel.save()

        assertEquals(UiMessage.PHONE_TAKEN, viewModel.message)
        assertEquals("0812345678", budi().phoneNumber)
    }

    @Test
    fun `an owner needs a name and a phone number`() {
        val viewModel = open()
        viewModel.editOwner()

        viewModel.changeOwner(viewModel.ownerForm.copy(name = " "))
        viewModel.save()
        assertEquals(UiMessage.OWNER_NAME_REQUIRED, viewModel.message)

        viewModel.changeOwner(viewModel.ownerForm.copy(name = "Budi", phone = "-"))
        viewModel.save()
        assertEquals(UiMessage.PHONE_REQUIRED, viewModel.message)
        assertEquals("Budi Santoso", budi().fullName)
    }

    // The pet

    @Test
    fun `editing a pet keeps an old free-text species and the stored age`() {
        fixture.patients.updatePet(fixture.milo.id, "Milo", "Dog", age = 7, allergies = listOf("Ayam", "Debu"))
        val viewModel = open()
        viewModel.editPet()
        assertFalse(viewModel.hasUnsavedChanges)

        viewModel.changePet(viewModel.petForm.copy(breed = "Kampung", weight = "4,25"))
        viewModel.save()

        with(milo()) {
            assertEquals("Dog", species)
            assertEquals(7, age)
            assertEquals("Kampung", breed)
            assertEquals(4.25, weightKg)
            assertEquals(listOf("Ayam", "Debu"), allergies)
        }
        assertEquals(PetPage.VIEW, viewModel.page)
    }

    @Test
    fun `an invalid pet is not saved`() {
        val viewModel = open()
        viewModel.editPet()
        viewModel.changePet(viewModel.petForm.copy(weight = "nol", showDetails = false))

        viewModel.save()

        assertEquals(UiMessage.WEIGHT_INVALID, viewModel.message)
        assertTrue(viewModel.petForm.showDetails)
        assertNull(milo().weightKg)
    }

    @Test
    fun `opening or closing the details alone is not an unsaved change`() {
        val viewModel = open()
        viewModel.editPet()

        viewModel.changePet(viewModel.petForm.copy(showDetails = !viewModel.petForm.showDetails))

        assertFalse(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `a failed save keeps what was typed`() {
        val viewModel = open()
        viewModel.editPet()
        viewModel.changePet(viewModel.petForm.copy(name = "Miko"))
        storedPets.refuses = true

        viewModel.save()

        assertEquals(UiMessage.UNEXPECTED, viewModel.message)
        assertEquals(PetPage.EDIT_PET, viewModel.page)
        assertEquals("Miko", viewModel.petForm.name)
        assertEquals("Milo", milo().name)
    }

    @Test
    fun `leaving an edited form asks first`() {
        val viewModel = open()
        viewModel.editPet()
        viewModel.changePet(viewModel.petForm.copy(name = "Miko"))

        viewModel.closeForm()
        assertTrue(viewModel.pendingDiscard)
        viewModel.keepTyping()
        assertEquals(PetPage.EDIT_PET, viewModel.page)

        viewModel.closeForm()
        viewModel.discard()
        assertEquals(PetPage.VIEW, viewModel.page)
        assertFalse(viewModel.hasUnsavedChanges)
        assertEquals("Milo", milo().name)
    }

    // Records

    @Test
    fun `correcting a record saves the new text and lists the previous version`() {
        val id = record().id
        val viewModel = open()
        viewModel.correct(id)

        viewModel.changeRecord(viewModel.recordForm.copy(diagnosis = "Pilek"))
        viewModel.save()

        assertEquals("Pilek", fixture.records.getRecord(id).diagnosis)
        assertEquals("drh. Andi", fixture.records.getRecord(id).veterinarianName)
        assertEquals("Pilek", viewModel.chart!!.records.single().diagnosis)
        assertEquals(listOf("Flu"), viewModel.revisions.getValue(id).map { it.diagnosis })
    }

    @Test
    fun `emptying the vet's name clears it`() {
        val id = record().id
        val viewModel = open()
        viewModel.correct(id)

        viewModel.changeRecord(viewModel.recordForm.copy(vet = ""))
        viewModel.save()

        assertNull(fixture.records.getRecord(id).veterinarianName)
    }

    @Test
    fun `correcting only the vet keeps the earlier vet's name with the earlier version`() {
        val id = record().id
        val viewModel = open()

        viewModel.correct(id)
        viewModel.changeRecord(viewModel.recordForm.copy(vet = "drh. Sinta"))
        viewModel.save()

        assertEquals(listOf<String?>("drh. Andi"), viewModel.revisions.getValue(id).map { it.veterinarianName })
        assertEquals("drh. Sinta", viewModel.chart!!.records.single().veterinarianName)
    }

    @Test
    fun `a visit is shown with the record's vet when it has a record`() {
        val visit = fixture.visit("2026-12-24T09:00")
        fixture.records.createRecord(
            fixture.milo.id, "Flu", "Istirahat", "", appointmentId = visit, veterinarianName = "drh. Sinta"
        )
        val bare = fixture.visit("2026-12-24T10:00")
        val viewModel = open()
        val rows = viewModel.chart!!.appointments.associateBy { it.id }

        assertEquals("drh. Sinta", viewModel.vetOf(rows.getValue(visit)))
        assertEquals(rows.getValue(bare).veterinarianName, viewModel.vetOf(rows.getValue(bare)))
    }

    @Test
    fun `saving a record unchanged adds no version`() {
        val id = record().id
        val viewModel = open()
        viewModel.correct(id)

        viewModel.save()

        assertEquals(PetPage.VIEW, viewModel.page)
        assertEquals(emptyList(), fixture.records.listRevisions(id))
    }

    @Test
    fun `a record needs a diagnosis and a treatment`() {
        val id = record().id
        val viewModel = open()
        viewModel.correct(id)

        viewModel.changeRecord(viewModel.recordForm.copy(diagnosis = ""))
        viewModel.save()
        assertEquals(UiMessage.DIAGNOSIS_REQUIRED, viewModel.message)

        viewModel.changeRecord(viewModel.recordForm.copy(diagnosis = "Flu", treatment = " "))
        viewModel.save()
        assertEquals(UiMessage.TREATMENT_REQUIRED, viewModel.message)
        assertEquals("Istirahat", fixture.records.getRecord(id).treatment)
    }

    // Bills

    @Test
    fun `an old unpaid bill is paid only after confirmation, and once`() {
        val id = oldBill().id
        val viewModel = open()

        viewModel.ask(id, BillAction.PAY)
        val question = assertNotNull(viewModel.question)
        assertEquals("Milo", question.petName)
        assertEquals(listOf(CONSULTATION.toItem(), GROOMING.toItem()), question.lines)
        assertEquals(Money(250_000, Currency.IDR), question.total)
        assertEquals(PaymentStatus.UNPAID, fixture.billing.getInvoice(id).paymentStatus)

        viewModel.chooseMethod(PaymentMethod.TRANSFER)
        viewModel.confirm()
        viewModel.confirm()

        assertEquals(PaymentStatus.PAID, fixture.billing.getInvoice(id).paymentStatus)
        assertEquals(1, payments(id))
        assertEquals(PaymentStatus.PAID, viewModel.chart!!.invoices.single().paymentStatus)
        assertNull(viewModel.question)
    }

    @Test
    fun `an old unpaid bill can be cancelled after confirmation`() {
        val id = oldBill().id
        val viewModel = open()

        viewModel.ask(id, BillAction.VOID)
        assertEquals(PaymentStatus.UNPAID, fixture.billing.getInvoice(id).paymentStatus)
        viewModel.confirm()

        assertEquals(PaymentStatus.VOIDED, fixture.billing.getInvoice(id).paymentStatus)
    }

    @Test
    fun `dismissing the question changes nothing`() {
        val id = oldBill().id
        val viewModel = open()

        viewModel.ask(id, BillAction.PAY)
        viewModel.dismiss()
        viewModel.confirm()

        assertEquals(PaymentStatus.UNPAID, fixture.billing.getInvoice(id).paymentStatus)
    }

    @Test
    fun `a bill that belongs to a visit is left to the visit`() {
        val visitId = fixture.visit("2026-12-24T08:00", AppointmentStatus.AWAITING_PAYMENT)
        val id = fixture.visits.saveBill(visitId, listOf(CONSULTATION.toItem())).id
        val viewModel = open()

        assertEquals(visitId, viewModel.chart!!.invoices.single().appointmentId)
        viewModel.ask(id, BillAction.PAY)

        assertNull(viewModel.question)
    }

    @Test
    fun `a bill settled while the question was open is not paid again`() {
        val id = oldBill().id
        val viewModel = open()
        viewModel.ask(id, BillAction.PAY)
        fixture.billing.markAsPaid(id, PaymentMethod.CASH)
        viewModel.chooseMethod(PaymentMethod.QRIS)

        viewModel.confirm()

        assertEquals(1, payments(id))
        assertEquals(UiMessage.UNEXPECTED, viewModel.message)
        assertEquals(PaymentStatus.PAID, viewModel.chart!!.invoices.single().paymentStatus)
    }

    @Test
    fun `a failed payment says so and leaves the bill unpaid`() {
        val id = oldBill().id
        val viewModel = open()
        viewModel.ask(id, BillAction.PAY)
        storedBills.refuses = true
        viewModel.chooseMethod(PaymentMethod.CASH)

        viewModel.confirm()

        assertEquals(UiMessage.UNEXPECTED, viewModel.message)
        assertEquals(PaymentStatus.UNPAID, fixture.billing.getInvoice(id).paymentStatus)
    }

    // How it was paid

    private fun PetDetailViewModel.pay(billId: String, method: PaymentMethod = PaymentMethod.CASH) {
        ask(billId, BillAction.PAY)
        chooseMethod(method)
        confirm()
    }

    private fun status(billId: String) = fixture.billing.getInvoice(billId).paymentStatus

    @Test
    fun `nothing is chosen when the question opens, also the second time`() {
        val id = oldBill().id
        val viewModel = open()
        viewModel.chooseMethod(PaymentMethod.CARD)
        assertNull(viewModel.method, "There is no question yet")

        viewModel.ask(id, BillAction.PAY)
        assertNull(viewModel.method)
        viewModel.chooseMethod(PaymentMethod.QRIS)
        assertEquals(PaymentMethod.QRIS, viewModel.method)

        viewModel.dismiss()
        viewModel.ask(id, BillAction.PAY)
        assertNull(viewModel.method)
    }

    @Test
    fun `confirming without a method pays nothing and gives METHOD_REQUIRED`() {
        val id = oldBill().id
        val viewModel = open()
        viewModel.ask(id, BillAction.PAY)

        viewModel.confirm()

        assertEquals(UiMessage.METHOD_REQUIRED, viewModel.message)
        assertNotNull(viewModel.question)
        assertEquals(PaymentStatus.UNPAID, status(id))
    }

    @Test
    fun `confirming stores the chosen method`() {
        val id = oldBill().id
        val viewModel = open()

        viewModel.pay(id, PaymentMethod.CARD)

        assertEquals(PaymentMethod.CARD, fixture.billing.getInvoice(id).paymentMethod)
        assertEquals(PaymentMethod.CARD, viewModel.chart!!.invoices.single().paymentMethod)
    }

    @Test
    fun `a bill with a total of zero is not asked about, only cancelled`() {
        val id = fixture.billing.createInvoice(fixture.milo.id, listOf(CONSULTATION.toItem().copy(price = 0))).id
        val viewModel = open()

        viewModel.ask(id, BillAction.PAY)

        assertNull(viewModel.question)
        assertEquals(UiMessage.BILL_TOTAL_ZERO, viewModel.message)
        viewModel.ask(id, BillAction.VOID)
        assertNotNull(viewModel.question)
    }

    // Undoing

    @Test
    fun `an old bill paid today can be undone with a reason`() {
        val id = oldBill().id
        val viewModel = open()
        viewModel.pay(id)
        assertEquals(setOf(id), viewModel.undoableBills)

        viewModel.ask(id, BillAction.UNDO)
        viewModel.confirm()
        assertEquals(UiMessage.UNDO_REASON_REQUIRED, viewModel.message)
        assertNotNull(viewModel.question)
        assertEquals(PaymentStatus.PAID, status(id))

        viewModel.changeUndoReason("Salah pilih")
        viewModel.confirm()

        assertEquals(PaymentStatus.UNPAID, status(id))
        assertEquals("Salah pilih", fixture.billing.listStatusHistory(id).last().reason)
        assertEquals("", viewModel.undoReason)
        assertNull(viewModel.question)
        assertEquals(emptySet(), viewModel.undoableBills)
        assertEquals(UiMessage.SAVED, viewModel.message)
    }

    @Test
    fun `yesterday's cannot`() {
        val id = oldBill().id
        open().pay(id)
        fixture.clock.set("2026-12-25T08:00")
        val viewModel = open()

        assertEquals(emptySet(), viewModel.undoableBills)
        viewModel.ask(id, BillAction.UNDO)

        assertNull(viewModel.question)
        assertEquals(PaymentStatus.PAID, status(id))
    }

    @Test
    fun `a question left open past midnight undoes nothing`() {
        val id = oldBill().id
        val viewModel = open()
        viewModel.pay(id)
        viewModel.ask(id, BillAction.UNDO)
        viewModel.changeUndoReason("Salah pilih")
        fixture.clock.set("2026-12-25T00:01")

        viewModel.confirm()

        assertEquals(PaymentStatus.PAID, status(id))
        assertEquals(UiMessage.UNEXPECTED, viewModel.message)
        assertEquals(emptySet(), viewModel.undoableBills)
    }

    @Test
    fun `a bill with a visit is undone from the visit only`() {
        val visitId = fixture.visit("2026-12-24T08:00", AppointmentStatus.AWAITING_PAYMENT)
        val id = fixture.visits.saveBill(visitId, listOf(CONSULTATION.toItem())).id
        fixture.visits.pay(visitId, PaymentMethod.CASH)
        val viewModel = open()

        assertEquals(emptySet(), viewModel.undoableBills)
        viewModel.ask(id, BillAction.UNDO)

        assertNull(viewModel.question)
        assertEquals(PaymentStatus.PAID, status(id))
    }

    @Test
    fun `a typed undo reason asks before it is dropped`() {
        val id = oldBill().id
        val viewModel = open()
        viewModel.pay(id)
        viewModel.ask(id, BillAction.UNDO)
        viewModel.changeUndoReason("Salah tekan")
        assertTrue(viewModel.hasUnsavedChanges)

        viewModel.dismiss()
        assertTrue(viewModel.pendingDiscard)
        viewModel.keepTyping()
        assertEquals("Salah tekan", viewModel.undoReason)
        assertNotNull(viewModel.question)

        viewModel.dismiss()
        viewModel.discard()
        assertNull(viewModel.question)
        assertEquals("", viewModel.undoReason)
        assertFalse(viewModel.hasUnsavedChanges)
        assertEquals(PaymentStatus.PAID, status(id))
    }
}
