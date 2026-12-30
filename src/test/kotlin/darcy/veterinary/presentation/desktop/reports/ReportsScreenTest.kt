package darcy.veterinary.presentation.desktop.reports

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.Density
import darcy.veterinary.application.ClinicOverviewReport
import darcy.veterinary.application.ClinicReportService
import darcy.veterinary.application.SettableTime
import darcy.veterinary.domain.model.Appointment
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.Owner
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.memory.InMemoryAppointmentRepository
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository
import darcy.veterinary.infrastructure.memory.InMemoryPetRepository
import darcy.veterinary.presentation.desktop.AtOnce
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.access.LockedContent
import darcy.veterinary.presentation.desktop.renderGallery
import darcy.veterinary.presentation.desktop.shell.AppShell
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.dayAndDate
import darcy.veterinary.presentation.desktop.text.formatMoney
import darcy.veterinary.presentation.desktop.theme.LightPalette
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import darcy.veterinary.repository.OwnerRepository
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReportsScreenTest {
    @TempDir
    lateinit var tempDir: Path

    private val owners = InMemoryOwnerRepository()
    private val invoices = InMemoryInvoiceRepository()
    private val clock = Clock.fixed(Instant.parse("2026-12-24T09:00:00Z"), ZoneOffset.UTC)

    private fun viewModel(ownerRepository: OwnerRepository = owners) = ReportsViewModel(
        ClinicReportService(
            ownerRepository,
            InMemoryPetRepository(),
            InMemoryAppointmentRepository(),
            invoices,
            { Currency.IDR }
        ),
        clock
    )

    private val report = ClinicOverviewReport(
        reportDate = LocalDate.of(2026, 12, 24),
        totalOwners = 1,
        totalPets = 2,
        totalAppointments = 3,
        todayAppointments = 4,
        completedToday = 3,
        completedAppointments = 5,
        cancelledAppointments = 6,
        unpaidInvoices = 7,
        paidInvoices = 8,
        voidedInvoices = 9,
        paidRevenue = Money(1_250_000, Currency.IDR),
        receivedToday = emptyMap(),
        receivedTodayTotal = Money(0, Currency.IDR)
    )

    private fun rupiah(amount: Long) = Money(amount, Currency.IDR)

    private val received = mapOf<PaymentMethod?, Money>(
        PaymentMethod.CASH to rupiah(100_000),
        PaymentMethod.QRIS to rupiah(200_000),
        PaymentMethod.TRANSFER to rupiah(0),
        PaymentMethod.CARD to rupiah(50_000)
    )

    @Test
    fun `today shows the visits, what came in by each method, and the total`() {
        val today = report.copy(receivedToday = received, receivedTodayTotal = rupiah(350_000))

        assertEquals(
            listOf(
                ReportFigure("Kunjungan hari ini", "4"),
                ReportFigure("Kunjungan selesai hari ini", "3"),
                ReportFigure("Tunai", "Rp 100.000"),
                ReportFigure("QRIS", "Rp 200.000"),
                ReportFigure("Transfer", "Rp 0"),
                ReportFigure("Kartu", "Rp 50.000"),
                ReportFigure("Uang diterima hari ini", "Rp 350.000")
            ),
            todayFigures(today, IndonesianStrings)
        )
        assertEquals(
            listOf("Visits today", "Visits done today", "Cash", "QRIS", "Transfer", "Card", "Money received today"),
            todayFigures(today, EnglishStrings).map { it.label }
        )
    }

    @Test
    fun `payments without a method are shown only when there are some`() {
        val today = report.copy(
            receivedToday = received + (null to rupiah(75_000)), receivedTodayTotal = rupiah(425_000)
        )

        val figures = todayFigures(today, IndonesianStrings)

        assertEquals(ReportFigure("Cara bayar tidak dicatat", "Rp 75.000"), figures[figures.lastIndex - 1])
        assertEquals("Rp 425.000", figures.last().value)
        assertEquals(
            "Payment method not recorded",
            todayFigures(today, EnglishStrings).let { it[it.lastIndex - 1] }.label
        )
    }

    @Test
    fun `every other figure is all-time and money is in rupiah`() {
        val figures = allTimeFigures(report, IndonesianStrings)

        assertEquals(listOf("1", "2", "3", "5", "6", "7", "8", "9", "Rp 1.250.000"), figures.map { it.value })
        assertEquals("Uang diterima", figures.last().label)
        assertEquals("Money received", allTimeFigures(report, EnglishStrings).last().label)
    }

    @Test
    fun `the numbers are loaded again each time the screen is opened`() {
        val viewModel = viewModel()
        assertNull(viewModel.report)

        show(viewModel)
        assertEquals(0, viewModel.report?.totalOwners)
        assertEquals(LocalDate.of(2026, 12, 24), viewModel.report?.reportDate)

        owners.save(Owner("OWN-1", "Nadia", "0811111111"))
        show(viewModel)
        assertEquals(1, viewModel.report?.totalOwners)
    }

    @Test
    fun `a failed load says so without the exception text`() {
        val viewModel = viewModel(object : OwnerRepository by owners {
            override fun findAll(): List<Owner> = error("Failed to read owners.")
        })

        viewModel.refresh()

        assertNull(viewModel.report)
        assertEquals(UiMessage.LOAD_FAILED, viewModel.message)
    }

    @Test
    fun `reports are drawn in both languages and modes`() {
        owners.save(Owner("OWN-1", "Nadia", "0811111111"))
        // As in the drawing.
        paid("INV-1", PaymentMethod.QRIS, 700_000)
        paid("INV-2", PaymentMethod.CASH, 500_000)
        paid("INV-3", PaymentMethod.TRANSFER, 250_000)
        val viewModel = viewModel()

        renderGallery("reports", width = 798, height = 700) { ReportsScreen(viewModel) }
        val nothing = ReportsViewModel(
            ClinicReportService(
                owners, InMemoryPetRepository(), InMemoryAppointmentRepository(), InMemoryInvoiceRepository(),
                { Currency.IDR }
            ),
            clock
        )
        renderGallery("reports-empty", width = 798, height = 700) { ReportsScreen(nothing) }
        paid("INV-4", null, 1_000_000_000)
        renderGallery("reports-large", width = 798, height = 660) { ReportsScreen(viewModel) }

        listOf("id-light", "id-dark", "en-light", "en-dark").forEach {
            assertTrue(File("build/screens/reports-$it.png").length() > 0)
        }
    }

    private fun paid(id: String, method: PaymentMethod?, price: Long, currency: Currency = Currency.IDR) = invoices.save(
        Invoice(
            id, "PET-1", listOf(ClinicService.CONSULTATION.toItem().copy(normalPrice = price, price = price)),
            LocalDateTime.parse("2026-12-24T09:00"), PaymentStatus.PAID,
            currency = currency, paymentMethod = method, paidAt = LocalDateTime.parse("2026-12-24T09:00")
        )
    )

    private fun page(viewModel: ReportsViewModel) = TestScreen(798, 660) { ReportsScreen(viewModel) }

    @Test
    fun `every number of today's Laporan is still there, in view at once in the smallest window`() {
        owners.save(Owner("OWN-1", "Nadia", "0811111111"))
        paid("INV-1", PaymentMethod.CASH, 500_000)
        paid("INV-2", PaymentMethod.QRIS, 700_000)
        val viewModel = viewModel()

        page(viewModel).use { screen ->
            val report = viewModel.report!!
            val figures = todayFigures(report, IndonesianStrings) + allTimeFigures(report, IndonesianStrings)
            val texts = screen.texts()
            figures.forEach {
                // The total is on top under its own words, and each method beside its bar.
                assertTrue(it.label in texts, "${it.label} in $texts")
                assertTrue(it.value in texts, "${it.value} in $texts")
                assertTrue(screen.whole(it.label).all { whole -> whole }, "${it.label} is cut")
                assertTrue(screen.whole(it.value).all { whole -> whole }, "${it.value} is cut")
            }
            assertTrue(IndonesianStrings.paymentMethodLabel in texts)
            assertFalse(IndonesianStrings.methodNotRecorded in texts, "Only when it has money")
        }
    }

    @Test
    fun `a payment without a method gets its own bar`() {
        paid("INV-1", null, 75_000)

        page(viewModel()).use { screen ->
            assertTrue(IndonesianStrings.methodNotRecorded in screen.texts())
        }
    }

    @Test
    fun `without money today it says Rp 0 in one sentence and shows no bars`() {
        page(viewModel()).use { screen ->
            val texts = screen.texts()
            assertTrue("Rp 0" in texts)
            assertTrue(IndonesianStrings.reportNothingToday in texts)
            assertFalse(IndonesianStrings.paymentMethodLabel in texts)
            assertFalse(IndonesianStrings.paymentMethod(PaymentMethod.CASH) in texts)
            assertTrue(IndonesianStrings.reportVisitsToday in texts && IndonesianStrings.reportAllTime in texts)
        }
    }

    @Test
    fun `an amount of 1_000_000_000 fits on top at 1024 x 700`() {
        for (currency in Currency.entries) {
            val price = if (currency == Currency.IDR) 1_000_000_000L else 100_000_000_000L
            paid("INV-1", PaymentMethod.TRANSFER, price, currency)
            val viewModel = ReportsViewModel(
                ClinicReportService(owners, InMemoryPetRepository(), InMemoryAppointmentRepository(), invoices, { currency }),
                clock
            )
            val amount = formatMoney(Money(price, currency))

            page(viewModel).use { screen ->
                assertEquals(1, screen.lines(amount), amount)
                // On top, beside the bar and in the list below.
                assertEquals(3, screen.whole(amount).size)
                assertTrue(screen.whole(amount).all { it }, "$amount is cut")
            }
        }
    }

    @Test
    fun `the bars' longest is 28 blocks, any amount above zero has at least one, and zero has none`() {
        assertEquals(listOf(20, 28, 10, 0, 1), barBlocks(listOf(500_000, 700_000, 250_000, 0, 1).map { rupiah(it.toLong()) }))
        assertEquals(listOf(0, 0), barBlocks(listOf(rupiah(0), rupiah(0))))
        assertEquals(listOf(28, 28), barBlocks(listOf(rupiah(999_999_999), rupiah(1_000_000_000))))
        // To the nearest block: 19.46 and 19.54 of 28.
        assertEquals(listOf(28, 19, 20), barBlocks(listOf(1000, 695, 698).map { rupiah(it.toLong()) }))
        assertEquals(listOf(10, 5), barBlocks(listOf(rupiah(10), rupiah(5)), most = 10))
    }

    @Test
    fun `old numbers are never shown as new while they are counted again`() {
        val waiting = mutableListOf<() -> Unit>()
        owners.save(Owner("OWN-1", "Nadia", "0811111111"))
        val viewModel = ReportsViewModel(
            ClinicReportService(owners, InMemoryPetRepository(), InMemoryAppointmentRepository(), invoices, { Currency.IDR }),
            clock, SlowWork({ waiting += it }, { it() })
        )
        viewModel.refresh()
        waiting.removeFirst()()
        assertEquals(1, viewModel.report?.totalOwners)

        page(viewModel).use { screen ->
            assertNull(viewModel.report)
            assertTrue(IndonesianStrings.reportLoading in screen.texts())
            assertFalse(IndonesianStrings.reportOwners in screen.texts())

            waiting.removeFirst()()
            screen.settle()

            assertTrue(IndonesianStrings.reportOwners in screen.texts())
            assertFalse(IndonesianStrings.reportLoading in screen.texts())
        }
    }

    private val time = SettableTime(Instant.parse("2026-12-24T09:00:00Z"))
    private val waiting = mutableListOf<() -> Unit>()

    /** Counted only when the test says so, at a time the test moves. */
    private fun held() = ReportsViewModel(
        ClinicReportService(owners, InMemoryPetRepository(), InMemoryAppointmentRepository(), invoices, { Currency.IDR }),
        time, SlowWork({ waiting += it }, { it() })
    )

    private fun count() {
        while (waiting.isNotEmpty()) waiting.removeFirst()()
    }

    private fun TestScreen.shows(text: String) = text in texts()

    /** Waits for the page to look at the date again. */
    private fun TestScreen.aWhile() {
        Thread.sleep(100)
        settle()
    }

    @Test
    fun `Laporan left open over midnight drops yesterday's money and counts the new day`() {
        paid("INV-1", PaymentMethod.CASH, 700_000)
        val viewModel = held()

        TestScreen(798, 660) { ReportsScreen(viewModel, checkEveryMillis = 20) }.use { screen ->
            count()
            screen.settle()
            assertTrue(screen.shows("Rp 700.000"))

            time.advance(Duration.ofDays(1))
            screen.aWhile()

            assertNull(viewModel.report)
            assertTrue(screen.shows(IndonesianStrings.reportLoading))
            assertTrue(screen.shows(IndonesianStrings.dayAndDate(LocalDate.of(2026, 12, 25))))
            count()
            screen.settle()
            assertEquals(LocalDate.of(2026, 12, 25), viewModel.report?.reportDate)
            assertTrue(screen.shows(IndonesianStrings.reportNothingToday))
        }
    }

    @Test
    fun `unlocking counts again, keeping the same day's numbers until the new ones are in`() {
        paid("INV-1", PaymentMethod.CASH, 700_000)
        val viewModel = held()
        var locked by mutableStateOf(false)

        TestScreen(798, 660) { LockedContent(locked) { ReportsScreen(viewModel) } }.use { screen ->
            count()
            screen.settle()

            locked = true
            screen.settle()
            paid("INV-2", PaymentMethod.CASH, 50_000)
            locked = false
            screen.settle()

            assertTrue(screen.shows("Rp 700.000"), "Nothing flickers")
            assertFalse(screen.shows(IndonesianStrings.reportLoading))
            count()
            screen.settle()
            assertTrue(screen.shows("Rp 750.000"))

            locked = true
            screen.settle()
            time.advance(Duration.ofDays(1))
            locked = false
            screen.settle()

            assertFalse(screen.shows("Rp 750.000"), "Yesterday's money")
            assertTrue(screen.shows(IndonesianStrings.reportLoading))
            count()
            screen.settle()
            assertTrue(screen.shows("Rp 0"))
        }
    }

    @Test
    fun `pressing Laporan in the menu while it is open counts again`() {
        val runtime = DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")), time,
            FakeReceiptPrinter(), AtOnce
        )
        runtime.shell.openFromMenu(Screen.Reports)

        TestScreen(1024, 700) { AppShell(runtime) }.use { screen ->
            time.advance(Duration.ofDays(1))
            screen.pass(600)

            screen.click(IndonesianStrings.menuReports)

            assertEquals(LocalDate.of(2026, 12, 25), runtime.reports.report?.reportDate)
        }
    }

    @Test
    fun `the amber block stands in its place while counting`() {
        paid("INV-1", PaymentMethod.CASH, 700_000)
        val viewModel = held()

        page(viewModel).use { screen ->
            val words = IndonesianStrings.reportReceivedToday
            val date = IndonesianStrings.dayAndDate(LocalDate.of(2026, 12, 24))
            val before = screen.places(words) + screen.places(date)
            assertEquals(2, before.size)
            assertTrue(screen.shows(IndonesianStrings.reportLoading))
            val pixels = screen.picture()
            assertEquals(LightPalette.next.toArgb(), pixels[400, 100].toArgb(), "Amber where the amount will be")

            count()
            screen.settle()

            assertEquals(before, screen.places(words) + screen.places(date))
            assertEquals(LightPalette.next.toArgb(), screen.picture()[700, 100].toArgb())
        }
    }

    @Test
    fun `today's finished visits are counted`() {
        val visits = InMemoryAppointmentRepository()
        listOf(
            "2026-12-24T09:00" to AppointmentStatus.COMPLETED, "2026-12-24T10:00" to AppointmentStatus.WAITING,
            "2026-12-23T10:00" to AppointmentStatus.COMPLETED
        ).forEachIndexed { index, (at, status) ->
            visits.save(Appointment("A$index", "PET-1", LocalDateTime.parse(at), "Periksa", status))
        }
        val report = ClinicReportService(owners, InMemoryPetRepository(), visits, invoices, { Currency.IDR })
            .generateOverview(LocalDate.of(2026, 12, 24))

        assertEquals(1, report.completedToday)
        assertEquals(2, report.completedAppointments)
    }

    private fun show(viewModel: ReportsViewModel) {
        val scene = ImageComposeScene(1200, 760, Density(1f)) { ReportsScreen(viewModel) }
        try {
            scene.render(0)
            scene.render(16_000_000)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `what is below the window is reached with the keyboard`() {
        val model = viewModel()
        TestScreen(824, 240) { ReportsScreen(model) }.use { screen ->
            val last = allTimeFigures(model.report!!, IndonesianStrings).last().label
            assertFalse(screen.whole(last).single())

            screen.press(Key.Tab)
            screen.press(Key.MoveEnd)

            assertTrue(screen.whole(last).single())
        }
    }

    @Test
    fun `the date is looked at every second`() {
        val viewModel = held()

        TestScreen(798, 660) { ReportsScreen(viewModel) }.use { screen ->
            count()
            time.advance(Duration.ofDays(1))
            Thread.sleep(1_500)
            screen.settle()

            assertTrue(screen.shows(IndonesianStrings.dayAndDate(LocalDate.of(2026, 12, 25))))
        }
    }

    @Test
    fun `a count begun before midnight that comes back after it is not shown as today's`() {
        paid("INV-1", PaymentMethod.CASH, 700_000)
        val viewModel = held()
        viewModel.refresh()

        time.advance(Duration.ofDays(1))
        waiting.removeFirst()()

        assertNull(viewModel.report, "Yesterday's money")
        assertEquals(LocalDate.of(2026, 12, 25), viewModel.day)
        count()
        assertEquals(LocalDate.of(2026, 12, 25), viewModel.report?.reportDate)
    }
}
