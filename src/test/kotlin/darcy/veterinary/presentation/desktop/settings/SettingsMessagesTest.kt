package darcy.veterinary.presentation.desktop.settings

import darcy.veterinary.application.PriceListService
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryPriceListRepository
import darcy.veterinary.infrastructure.memory.InMemorySettingsRepository
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.repository.SettingsRepository
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** What the price page's own actions do with a message that stands from before. */
class SettingsMessagesTest {
    private val s = IndonesianStrings
    private val prices = PriceListService(InMemoryPriceListRepository(), InMemoryInvoiceRepository())
    private val failing = object : SettingsRepository by InMemorySettingsRepository() {
        override fun save(settings: AppSettings): Unit = error("Failed to save settings.")
    }
    private val settings = SettingsViewModel(failing, prices)
    private val viewModel = PriceListViewModel(prices)

    private fun said() {
        settings.setLanguage(AppLanguage.ENGLISH)
        assertNotNull(settings.message)
    }

    @Test
    fun `every action of a row takes away what was said before it`() {
        val first = viewModel.rows(s).first()
        prices.setHidden(first.id, true)
        viewModel.reload()
        viewModel.showHidden = true

        TestScreen(1024, 1400) { PriceListScreen(viewModel, settings) {} }.use { screen ->
            fun press(label: String) {
                said()
                screen.settle()
                screen.click(label)
                assertNull(settings.message, label)
            }
            press(s.showService)
            press(s.editService)
            press(s.save)
            screen.click(s.editService)
            press(s.hideService)
        }
    }

    @Test
    fun `on Keamanan each sentence stands nearer its own button than the one before it`() {
        val runtime = darcy.veterinary.presentation.desktop.DesktopRuntimeFactory.sqlite(
            darcy.veterinary.infrastructure.database.DatabaseConfig(tempDir.resolve("a.db"), tempDir.resolve("backups")),
            printer = darcy.veterinary.presentation.print.FakeReceiptPrinter()
        )
        val security = SecurityViewModel(runtime.appRuntime.accessService, runtime.work, {})
        TestScreen(1024, 700) { SecurityScreen(security) {} }.use { screen ->
            fun top(text: String) = screen.places(text).last().y
            val own = top(s.changePassword) - top(s.changePasswordAbout)
            val next = top(s.makeNewCodeAbout) - top(s.changePassword)

            kotlin.test.assertTrue(next - own >= 12f, "own $own, next $next")
        }
    }

    @org.junit.jupiter.api.io.TempDir
    lateinit var tempDir: java.nio.file.Path
}
