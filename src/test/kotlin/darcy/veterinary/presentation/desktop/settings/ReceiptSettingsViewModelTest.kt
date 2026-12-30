package darcy.veterinary.presentation.desktop.settings

import darcy.veterinary.application.BillingService
import darcy.veterinary.application.OwnerService
import darcy.veterinary.application.PatientService
import darcy.veterinary.application.ReceiptService
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PaperSize
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository
import darcy.veterinary.infrastructure.memory.InMemoryPetRepository
import darcy.veterinary.infrastructure.memory.InMemorySettingsRepository
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.domain.model.clinicName
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import darcy.veterinary.presentation.print.ReceiptPrinter
import darcy.veterinary.presentation.print.ReceiptPrinting
import darcy.veterinary.presentation.print.text
import darcy.veterinary.repository.SettingsRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReceiptSettingsViewModelTest {
    private val repository = InMemorySettingsRepository()
    private val printer = FakeReceiptPrinter()
    private val pets = InMemoryPetRepository()
    private val owners = InMemoryOwnerRepository()
    private val invoices = InMemoryInvoiceRepository()
    private val receipts = ReceiptService(
        BillingService(invoices, pets),
        PatientService(pets, owners),
        OwnerService(owners)
    )
    private val printing = ReceiptPrinting(receipts, printer, repository::load, background = { it() })

    private fun viewModel(
        settings: SettingsRepository = repository,
        windows: ReceiptPrinter = printer,
        notice: UiMessage? = null,
        background: (() -> Unit) -> Unit = { it() },
        printingWith: ReceiptPrinting = printing
    ) = ReceiptSettingsViewModel(settings, windows, printingWith, { Currency.IDR }, notice, background = background)
        .apply { findPrinters() }

    private fun ReceiptSettingsViewModel.type(typing: ReceiptForm.() -> ReceiptForm) = change(form!!.typing())

    @Test
    fun `fields are saved and read back`() {
        val viewModel = viewModel()
        viewModel.type {
            copy(
                name = " Klinik Melati ", address = "Jl. Mawar 1\nBandung", phone = "022123",
                closing = "Sampai jumpa", printerName = "Kasir", paper = PaperSize.A5
            )
        }

        viewModel.save()

        assertEquals(UiMessage.SAVED, viewModel.message)
        assertFalse(viewModel.hasUnsavedChanges)
        val saved = repository.load()
        assertEquals(ClinicDetails("Klinik Melati", "Jl. Mawar 1\nBandung", "022123", "Sampai jumpa"), saved.clinic)
        assertEquals("Kasir", saved.printerName)
        assertEquals(PaperSize.A5, saved.paper)
        val again = viewModel().form!!
        assertEquals("Klinik Melati", again.name)
        assertEquals("Sampai jumpa", again.closing)
        assertEquals("Kasir", again.printerName)
        assertEquals(PaperSize.A5, again.paper)
    }

    @Test
    fun `a fresh clinic has 80 mm and no printer`() {
        val form = viewModel().form!!

        assertEquals(PaperSize.MM80, form.paper)
        assertNull(form.printerName)
    }

    @Test
    fun `an untouched closing line stays the default and a cleared one stays blank`() {
        val viewModel = viewModel()
        viewModel.type { copy(name = "Klinik") }
        viewModel.save()
        assertNull(repository.load().clinic.closing)

        viewModel.type { copy(closing = "") }
        viewModel.save()

        assertEquals("", repository.load().clinic.closing)
        assertEquals("", viewModel().form!!.closing)
    }

    @Test
    fun `saving keeps what other pages have saved since the page opened`() {
        val viewModel = viewModel()
        repository.save(AppSettings(appearance = AppAppearance.DARK))

        viewModel.type { copy(name = "Klinik") }
        viewModel.save()

        assertEquals(AppAppearance.DARK, repository.load().appearance)
    }

    @Test
    fun `the name can't be emptied in Pengaturan`() {
        repository.save(AppSettings(clinic = ClinicDetails(name = "Klinik Melati"), printerName = "Kantor"))
        var told = 0
        val viewModel = ReceiptSettingsViewModel(
            repository, printer, printing, { Currency.IDR }, onSaved = { told++ }, background = { it() }
        )
        viewModel.type { copy(name = " \u00a0 ", phone = "022123") }

        viewModel.save()

        assertEquals(UiMessage.CLINIC_NAME_EMPTY, viewModel.message)
        assertEquals(ClinicDetails(name = "Klinik Melati"), repository.load().clinic, "nothing is saved")
        assertTrue(viewModel.hasUnsavedChanges)
        assertEquals(0, told)

        viewModel.type { copy(name = "  Klinik    Mawar ") }
        viewModel.save()
        assertEquals("Klinik Mawar", repository.load().clinic.name)
        assertEquals(1, told)
    }

    @Test
    fun `sample uses what is typed, not what was saved`() {
        repository.save(AppSettings(clinic = ClinicDetails(name = "Nama Lama"), printerName = "Kantor"))
        val viewModel = viewModel()
        viewModel.type { copy(name = "Nama Baru", printerName = "Kasir") }

        viewModel.printSample(IndonesianStrings)

        val (printable, name) = printer.sent.single()
        assertEquals("Kasir", name)
        val written = printable.text()
        assertTrue("Nama Baru" in written)
        assertFalse("Nama Lama" in written)
        assertEquals(UiMessage.SENT_TO_PRINTER, viewModel.printMessage)
        assertNull(viewModel.message)
        assertEquals("Nama Lama", repository.load().clinic.name)
    }

    @Test
    fun `a sample without a name says so`() {
        val viewModel = viewModel()

        viewModel.printSample(IndonesianStrings)

        assertEquals(UiMessage.CLINIC_NAME_MISSING, viewModel.printMessage)
        assertTrue(printer.sent.isEmpty())

        // Typing is what puts this right, so it goes.
        viewModel.type { copy(name = "K") }
        assertNull(viewModel.printMessage)
    }

    @Test
    fun `saving while a sample is out does not hide that it failed`() {
        repository.save(AppSettings(clinic = ClinicDetails(name = "Klinik"), printerName = "Kasir"))
        val jobs = mutableListOf<() -> Unit>()
        val held = ReceiptPrinting(receipts, printer, repository::load, background = { jobs += it })
        val viewModel = viewModel(printingWith = held)
        viewModel.printSample(IndonesianStrings)
        viewModel.type { copy(phone = "1") }
        viewModel.save()
        printer.names = emptyList()

        jobs.single()()

        assertEquals(UiMessage.PRINTER_MISSING, viewModel.printMessage)
        assertEquals(UiMessage.SAVED, viewModel.message)

        // Typing or saving as the result arrives must not take it away.
        viewModel.type { copy(phone = "12") }
        viewModel.save()
        assertEquals(UiMessage.PRINTER_MISSING, viewModel.printMessage)
    }

    @Test
    fun `a bill being printed says nothing on this page, but holds the sample back`() {
        repository.save(AppSettings(clinic = ClinicDetails(name = "Klinik"), printerName = "Kasir"))
        val owner = OwnerService(owners).registerOwner("Ibu Sari", "0812")
        val pet = PatientService(pets, owners).registerPet(owner.id, "Mochi", "CAT")
        val billing = BillingService(invoices, pets)
        val bill = billing.createInvoice(pet.id, listOf(ClinicService.CONSULTATION.toItem()))
        billing.markAsPaid(bill.id, PaymentMethod.CASH)
        val jobs = mutableListOf<() -> Unit>()
        val held = ReceiptPrinting(receipts, printer, repository::load, background = { jobs += it })
        held.print(bill.id, IndonesianStrings)

        val viewModel = viewModel(printingWith = held)

        assertFalse(viewModel.sending)
        assertTrue(viewModel.printerBusy)

        jobs.single()()

        assertNull(viewModel.printMessage)
        assertFalse(viewModel.printerBusy)
    }

    @Test
    fun `a chosen printer that is gone stays shown and is marked not found`() {
        repository.save(AppSettings(printerName = "Printer Lama"))

        val viewModel = viewModel()

        assertEquals(listOf("Kasir", "Kantor", "Printer Lama"), viewModel.printerChoices)
        assertTrue(viewModel.isNotFound("Printer Lama"))
        assertFalse(viewModel.isNotFound("Kasir"))
    }

    @Test
    fun `printers load in the background and a failure shows an empty list with a message`() {
        repository.save(AppSettings(printerName = "Kasir"))
        val jobs = mutableListOf<() -> Unit>()
        val broken = object : ReceiptPrinter by printer {
            override fun printers(): List<String> = error("spooler stopped")
        }

        val viewModel = viewModel(windows = broken, background = { jobs += it })

        assertTrue(viewModel.searching)
        // Not marked as missing before the list is there, and the page can be saved meanwhile.
        assertFalse(viewModel.isNotFound("Kasir"))
        viewModel.type { copy(name = "Klinik") }
        viewModel.save()
        assertEquals("Klinik", repository.load().clinic.name)

        jobs.single()()

        assertFalse(viewModel.searching)
        assertTrue(viewModel.printersFailed)
        assertEquals(listOf("Kasir"), viewModel.printerChoices)
    }

    @Test
    fun `typing counts as unsaved`() {
        val viewModel = viewModel()
        assertFalse(viewModel.hasUnsavedChanges)

        viewModel.type { copy(name = "K") }
        assertTrue(viewModel.hasUnsavedChanges)

        viewModel.type { copy(name = "") }
        assertFalse(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `settings that cannot be read are never overwritten`() {
        var saves = 0
        val broken = object : SettingsRepository {
            override fun load(): AppSettings = error("locked")
            override fun save(settings: AppSettings) {
                saves++
            }
        }

        val viewModel = viewModel(settings = broken)
        viewModel.save()

        assertNull(viewModel.form)
        assertEquals(UiMessage.LOAD_FAILED, viewModel.message)
        assertEquals(0, saves)
    }

    @Test
    fun `a notice gives way to what printing a sample says`() {
        val viewModel = viewModel(notice = UiMessage.CLINIC_NAME_MISSING)

        viewModel.printSample(IndonesianStrings)

        assertNull(viewModel.notice)
        assertEquals(UiMessage.CLINIC_NAME_MISSING, viewModel.printMessage)
    }

    @Test
    fun `a notice is shown until the page is saved`() {
        val viewModel = viewModel(notice = UiMessage.CLINIC_NAME_MISSING)
        assertNotNull(viewModel.notice)

        viewModel.type { copy(name = "Klinik") }
        viewModel.save()

        assertNull(viewModel.notice)
    }

    @Test
    fun `a stored name over 80 characters is kept when something else is changed, and cut when it is`() {
        val long = "Klinik ".repeat(20).trim()
        repository.save(repository.load().let { it.copy(clinic = it.clinic.copy(name = long)) })
        val viewModel = viewModel()

        viewModel.type { copy(address = "Jl. Mawar 1") }
        assertEquals(long, viewModel.form!!.name)
        viewModel.save()
        assertEquals(long, repository.load().clinic.name)
        assertEquals("Jl. Mawar 1", repository.load().clinic.address)

        viewModel.type { copy(name = "$long!") }
        viewModel.save()
        assertEquals(clinicName(long), repository.load().clinic.name)
    }
}
