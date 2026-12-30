package darcy.veterinary.presentation.desktop.reports

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.application.ClinicOverviewReport
import darcy.veterinary.application.ClinicReportService
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.AtOnce
import darcy.veterinary.presentation.desktop.LatestOnly
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.text.UiMessage
import java.time.Clock
import java.time.LocalDate

/** The numbers of Laporan, counted beside the window, as a clinic of some years has many. */
class ReportsViewModel(
    private val reports: ClinicReportService,
    private val clock: Clock = Clock.systemDefaultZone(),
    work: SlowWork = AtOnce
) {
    private val counting = LatestOnly(work)

    /** Null while it is counted, and when it can't be read. */
    var report: ClinicOverviewReport? by mutableStateOf(null)
        private set

    var message: UiMessage? by mutableStateOf(null)
        private set

    /** The day that was last counted, or is being counted. */
    var day: LocalDate by mutableStateOf(LocalDate.now(clock))
        private set

    /** For a page that opens. */
    fun refresh() {
        // Gone at once, so that the numbers of an earlier visit are never shown as those of now.
        report = null
        recount()
    }

    /**
     * For the page that is open. Numbers of today stay until the new ones are in, so that nothing flickers. Those of
     * another day are gone at once.
     */
    fun recount() {
        val today = LocalDate.now(clock)
        day = today
        if (report?.reportDate != today) report = null
        message = null
        counting.run({ reports.generateOverview(today) }) { result ->
            // Counted before midnight and back after it: these are not today's numbers.
            if (LocalDate.now(clock) != today) return@run recount()
            result.onSuccess { report = it }.onFailure {
                Errors.note(it)
                report = null
                message = UiMessage.LOAD_FAILED
            }
        }
    }

    /** Counts again once it is another day than the one counted. */
    fun recountOnNewDay() {
        if (LocalDate.now(clock) != day) recount()
    }
}
