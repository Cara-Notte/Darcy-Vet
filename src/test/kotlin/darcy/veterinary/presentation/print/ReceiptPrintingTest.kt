package darcy.veterinary.presentation.print

import darcy.veterinary.application.BillingService
import darcy.veterinary.application.OwnerService
import darcy.veterinary.application.PatientService
import darcy.veterinary.application.ReceiptService
import darcy.veterinary.application.SequenceIdGenerator
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.ClinicService.CONSULTATION
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PaymentMethod.CASH
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository
import darcy.veterinary.infrastructure.memory.InMemoryPetRepository
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Timeout

class ReceiptPrintingTest {
    private val ids = SequenceIdGenerator()
    private val owners = InMemoryOwnerRepository()
    private val pets = InMemoryPetRepository()
    private val ownerService = OwnerService(owners, ids)
    private val patients = PatientService(pets, owners, ids)
    private val invoices = InMemoryInvoiceRepository()
    private val billing = BillingService(invoices, pets, ids)
    private val receipts = ReceiptService(billing, patients, ownerService)
    private val petId = patients.registerPet(
        ownerService.registerOwner("Ibu Sari", "0812000000").id, "Mochi", "CAT"
    ).id

    private val ready = AppSettings(clinic = ClinicDetails(name = "Klinik Melati"), printerName = "Kasir")
    private var settings = ready
    private val printer = FakeReceiptPrinter()

    /** What was handed to the background, run when the test says so. */
    private val jobs = mutableListOf<() -> Unit>()
    private val printing = ReceiptPrinting(receipts, printer, { settings }, background = { jobs += it })

    private fun runJobs() {
        while (jobs.isNotEmpty()) jobs.removeAt(0)()
    }

    private fun paidBill(): String =
        billing.markAsPaid(billing.createInvoice(petId, listOf(CONSULTATION.toItem())).id, CASH).id

    /** Paid before receipts were numbered, so reading its receipt gives it a number. */
    private fun unnumberedBill(): String {
        val bill = billing.createInvoice(petId, listOf(CONSULTATION.toItem()))
        return invoices.save(bill.copy(paymentStatus = PaymentStatus.PAID)).id
    }

    private fun print(id: String) {
        printing.print(id, IndonesianStrings)
        runJobs()
    }

    @Test
    fun `success says SENT_TO_PRINTER`() {
        print(paidBill())

        assertEquals(UiMessage.SENT_TO_PRINTER, printing.message)
        assertFalse(printing.busy)
        val (printable, name) = printer.sent.single()
        assertEquals("Kasir", name)
        assertTrue("Klinik Melati" in printable.text())
    }

    @Test
    fun `the number is taken before the background starts`() {
        val id = unnumberedBill()

        printing.print(id, IndonesianStrings)

        assertEquals(1, billing.getInvoice(id).receiptNumber)
        assertTrue(printing.busy)
        assertTrue(printer.sent.isEmpty())
    }

    @Test
    fun `a second print while busy sends nothing`() {
        val id = paidBill()
        printing.print(id, IndonesianStrings)

        printing.print(id, IndonesianStrings)
        printing.printSample(ready, Currency.IDR, IndonesianStrings)
        runJobs()

        assertEquals(1, printer.sent.size)
    }

    @Test
    fun `a missing printer says PRINTER_MISSING and can be tried again`() {
        val id = paidBill()
        printer.names = emptyList()
        print(id)

        assertEquals(UiMessage.PRINTER_MISSING, printing.message)
        assertFalse(printing.busy)

        printer.names = listOf("Kasir")
        print(id)

        assertEquals(UiMessage.SENT_TO_PRINTER, printing.message)
        assertEquals(1, printer.sent.size)
    }

    @Test
    fun `any other failure says PRINT_FAILED and leaves the bill paid`() {
        val id = paidBill()
        printer.failure = IllegalStateException("jam")

        print(id)

        assertEquals(UiMessage.PRINT_FAILED, printing.message)
        assertFalse(printing.busy)
        assertEquals(PaymentStatus.PAID, billing.getInvoice(id).paymentStatus)
    }

    @Test
    fun `an Error still leaves printing free`() {
        printer.failure = NoClassDefFoundError("gone")
        printing.print(paidBill(), IndonesianStrings)

        assertFailsWith<NoClassDefFoundError> { runJobs() }

        assertFalse(printing.busy)
        assertEquals(UiMessage.PRINT_FAILED, printing.message)
    }

    @Test
    fun `a receipt that cannot be read says PRINT_FAILED`() {
        print("INV-NONE")

        assertEquals(UiMessage.PRINT_FAILED, printing.message)
        assertFalse(printing.busy)
        assertTrue(printer.sent.isEmpty())
    }

    @Test
    @Timeout(20)
    fun `a printer that never answers leaves print returning at once and busy true`() {
        val answer = CountDownLatch(1)
        val asked = CountDownLatch(1)
        val silent = object : ReceiptPrinter {
            override fun printers() = listOf("Kasir")
            override fun print(printable: ReceiptPrintable, printerName: String) {
                asked.countDown()
                answer.await()
            }
        }
        val waiting = ReceiptPrinting(receipts, silent, { ready })
        try {
            waiting.print(paidBill(), IndonesianStrings)

            assertTrue(asked.await(10, TimeUnit.SECONDS))
            assertTrue(waiting.busy)
            assertNull(waiting.message)
        } finally {
            // The print thread is shared, so it is set free again.
            answer.countDown()
        }
    }

    @Test
    fun `missing name is reported before missing printer`() {
        settings = AppSettings()
        assertEquals(UiMessage.CLINIC_NAME_MISSING, printing.missingSetup())
        val id = unnumberedBill()
        print(id)
        assertEquals(UiMessage.CLINIC_NAME_MISSING, printing.message)
        assertNull(billing.getInvoice(id).receiptNumber)

        settings = ready.copy(printerName = null)
        assertEquals(UiMessage.PRINTER_NOT_CHOSEN, printing.missingSetup())
        print(id)
        assertEquals(UiMessage.PRINTER_NOT_CHOSEN, printing.message)

        settings = ready
        assertNull(printing.missingSetup())
        assertTrue(printer.sent.isEmpty())
    }

    @Test
    fun `lines that are no receipt need a printer but no clinic name, and report under their own name`() {
        val lines = recoveryCodeLines("Klinik Melati", "ABCD-EFGH-JKMN-PQRS", IndonesianStrings)
        printing.printLines(lines, AppSettings())
        assertEquals(UiMessage.PRINTER_NOT_CHOSEN, printing.messageFor(ReceiptPrinting.LINES))
        assertTrue(jobs.isEmpty())

        printing.printLines(lines, AppSettings(printerName = "Kantor"))
        assertTrue(printing.isSending(ReceiptPrinting.LINES))
        assertFalse(printing.isSending(null))
        printing.printLines(lines, AppSettings(printerName = "Kantor"))
        runJobs()

        assertEquals("Kantor", printer.sent.single().second)
        assertEquals(UiMessage.SENT_TO_PRINTER, printing.messageFor(ReceiptPrinting.LINES))
        assertNull(printing.messageFor(null))
        assertNull(printing.messageFor("INV-1"))
    }

    @Test
    fun `a sample uses no receipt number`() {
        printing.printSample(ready, Currency.IDR, IndonesianStrings)
        runJobs()

        assertEquals(UiMessage.SENT_TO_PRINTER, printing.message)
        assertTrue(IndonesianStrings.receiptSample in printer.sent.single().first.text())
        val id = unnumberedBill()
        print(id)
        assertEquals(1, billing.getInvoice(id).receiptNumber)
    }

    @Test
    fun `a job and its result belong to the bill it was for, and a sample to none`() {
        val id = paidBill()
        printing.print(id, IndonesianStrings)

        assertTrue(printing.isSending(id))
        assertFalse(printing.isSending("INV-OTHER"))
        assertFalse(printing.isSending(null))

        runJobs()
        assertEquals(UiMessage.SENT_TO_PRINTER, printing.messageFor(id))
        assertNull(printing.messageFor("INV-OTHER"))
        assertNull(printing.messageFor(null))

        printing.printSample(ready, Currency.IDR, IndonesianStrings)
        assertTrue(printing.isSending(null))
        runJobs()
        assertEquals(UiMessage.SENT_TO_PRINTER, printing.messageFor(null))
        assertNull(printing.messageFor(id))
    }

    @Test
    fun `a refused second print does not move the result to another bill`() {
        val id = paidBill()
        printing.print(id, IndonesianStrings)

        printing.print("INV-OTHER", IndonesianStrings)
        runJobs()

        assertEquals(UiMessage.SENT_TO_PRINTER, printing.messageFor(id))
    }

    @Test
    fun `a forgotten bill shows no result, also one that arrives later`() {
        val id = paidBill()
        printing.print(id, IndonesianStrings)

        printing.forget(id)
        assertTrue(printing.busy)
        runJobs()

        assertNull(printing.messageFor(id))
        assertNull(printing.messageFor(null))
    }

    @Test
    fun `a sample needs a name and a printer too`() {
        printing.printSample(AppSettings(), Currency.IDR, IndonesianStrings)

        assertEquals(UiMessage.CLINIC_NAME_MISSING, printing.message)
        assertTrue(jobs.isEmpty())

        printing.clearMessage()
        assertNull(printing.message)
    }
}
