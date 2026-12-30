package darcy.veterinary.presentation.desktop

import darcy.veterinary.application.AppRuntime
import darcy.veterinary.application.AppRuntimeFactory
import darcy.veterinary.infrastructure.backup.finishPendingRestore
import darcy.veterinary.infrastructure.database.DataFileState
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.database.DatabaseMigrator
import darcy.veterinary.infrastructure.database.DatabaseUpgradeException
import darcy.veterinary.infrastructure.database.checkDataFile
import darcy.veterinary.infrastructure.diagnostics.ErrorLog
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.infrastructure.diagnostics.ProblemReport
import darcy.veterinary.presentation.desktop.access.AccessViewModel
import darcy.veterinary.presentation.desktop.access.CodePrinter
import darcy.veterinary.presentation.desktop.access.RestoreOffer
import darcy.veterinary.presentation.desktop.backup.BackupRunner
import darcy.veterinary.presentation.desktop.backup.BackupViewModel
import darcy.veterinary.presentation.desktop.backup.FolderPicker
import darcy.veterinary.presentation.desktop.backup.RestorePages
import darcy.veterinary.presentation.desktop.backup.SwingFolderPicker
import darcy.veterinary.presentation.desktop.backup.backupRunner
import darcy.veterinary.presentation.desktop.pets.PetPlace
import darcy.veterinary.presentation.desktop.pets.PetsViewModel
import darcy.veterinary.presentation.desktop.reports.ReportsViewModel
import darcy.veterinary.presentation.desktop.settings.HelpViewModel
import darcy.veterinary.presentation.desktop.settings.SettingsViewModel
import darcy.veterinary.presentation.desktop.shell.AppShellViewModel
import darcy.veterinary.presentation.desktop.today.TodayViewModel
import darcy.veterinary.presentation.print.ReceiptPrinter
import darcy.veterinary.presentation.print.ReceiptPrinting
import darcy.veterinary.presentation.print.WindowsReceiptPrinter
import java.nio.file.Path
import java.sql.SQLException
import java.time.Clock
import java.time.LocalDateTime

/**
 * Everything the window needs. A view model that lives as long as the app is added here.
 * One that belongs to a single visit or pet is built from [appRuntime] where its screen is shown, in AppShell.
 */
class DesktopRuntime(
    val appRuntime: AppRuntime,
    val shell: AppShellViewModel,
    val today: TodayViewModel,
    val settings: SettingsViewModel,
    /** Lives as long as the app, so the search is still there on coming back. */
    val pets: PetsViewModel,
    val reports: ReportsViewModel,
    val printer: ReceiptPrinter,
    /** Lives as long as the app, so a job still being sent is known on every page. */
    val printing: ReceiptPrinting,
    /** The password, and whether the app is locked. */
    val access: AccessViewModel,
    /** The copies of the data. */
    val backup: BackupRunner,
    /** Lives as long as the app, so what became of a slow folder is told on coming back. */
    val backupPage: BackupViewModel,
    /** For bringing a copy back. */
    val restores: RestorePages,
    /** The one that [backupPage] and [restores] use. */
    private val picker: FolderPicker,
    /** "Simpan laporan masalah". */
    val help: HelpViewModel,
    /** For what would hold up the window. */
    val work: SlowWork,
    /** For the searches, which run as they are typed. */
    val searching: SlowWork,
    /** What the screens take for now. A test sets its own. */
    val clock: Clock
) {
    /** Where on each pet's page one was, by the pet's ID. */
    val petPlaces = mutableMapOf<String, PetPlace>()

    /**
     * Hides everything until the password is given. A waiting question about unsaved typing is dropped with it, and so
     * is what is picked in a window for a folder or file.
     */
    fun lock() {
        if (!access.canLock) return
        shell.stay()
        access.lock()
        picker.close()
    }
}

object DesktopRuntimeFactory {
    fun sqlite(
        config: DatabaseConfig = DatabaseConfig(),
        clock: Clock = Clock.systemDefaultZone(),
        printer: ReceiptPrinter = WindowsReceiptPrinter(),
        work: SlowWork = SlowWork(),
        backup: BackupRunner = backupRunner(config, clock),
        picker: FolderPicker = SwingFolderPicker(),
        restores: RestorePages = restorePages(config, clock, work, backup, picker),
        dataMissing: Boolean = false,
        dataDamaged: Boolean = false,
        help: HelpViewModel = helpFor(config, clock, work, backup),
        searching: SlowWork = work
    ): DesktopRuntime {
        val appRuntime = AppRuntimeFactory.sqlite(config, clock)
        fun hasRecords() =
            appRuntime.ownerService.listOwners().isNotEmpty() || appRuntime.patientService.listPets().isNotEmpty()
        // Damage can hide the records, and then nothing may say that there are none.
        val isEmpty = runCatching { !hasRecords() }.onFailure { Errors.note(it, "startup") }.getOrDefault(false)
        // Looked for at every start, as the first one makes a new data file, and then none is missing any more.
        val restoreOffer = when {
            !isEmpty -> RestoreOffer.NONE
            dataMissing || backup.restoreService(config).hasRecordsOnPc() -> RestoreOffer.DATA_MISSING
            else -> RestoreOffer.OFFERED
        }
        val settings = appRuntime.settingsRepository
        val printing = ReceiptPrinting(appRuntime.receiptService, printer, settings::load)
        val settingsPage = SettingsViewModel(settings, appRuntime.priceListService)

        return DesktopRuntime(
            appRuntime = appRuntime,
            shell = AppShellViewModel(),
            today = TodayViewModel(appRuntime.visitBoardFacade, appRuntime.visitService, appRuntime.reportService, clock),
            settings = settingsPage,
            pets = PetsViewModel(appRuntime.petFinder, appRuntime.ownerService, appRuntime.patientService, clock, searching),
            reports = ReportsViewModel(appRuntime.reportService, clock, work),
            printer = printer,
            printing = printing,
            access = AccessViewModel(
                appRuntime.accessService, work, CodePrinter(settings, printer, printing, work),
                readClinicName = { settingsPage.clinicName }, writeClinicName = settingsPage::saveClinicName,
                placeAsked = { backup.placeAsked }, dataDamaged = dataDamaged, restoreOffer = restoreOffer,
                now = { LocalDateTime.now(clock) }
            ),
            backup = backup,
            backupPage = BackupViewModel(backup, picker, work, ::hasRecords),
            restores = restores,
            picker = picker,
            help = help,
            work = work,
            searching = searching,
            clock = clock
        )
    }
}

/** Without a window around it, nothing is opened anew after a restore. */
private fun restorePages(
    config: DatabaseConfig, clock: Clock, work: SlowWork, backup: BackupRunner, picker: FolderPicker
): RestorePages {
    val service = backup.restoreService(config)
    return RestorePages(
        service, backup, picker, work, clock,
        restore = { copy, thisPc, done -> backup.restore({ service.restore(copy, thisPc) }, done) },
        onRestored = { _, _ -> }
    )
}

private fun helpFor(config: DatabaseConfig, clock: Clock, work: SlowWork, backup: BackupRunner): HelpViewModel {
    val log = Errors.log ?: ErrorLog(config.logDirectory, clock)
    return HelpViewModel(ProblemReport(log, clock = clock) { backup.reportFacts(config) }, work = work)
}

sealed interface Startup {
    /**
     * [dataMissing] means there is no data file although a copy on the PC has records.
     * [dataDamaged] means the data file is damaged but the app could still open it.
     */
    class Ready(val runtime: DesktopRuntime, val dataMissing: Boolean, val dataDamaged: Boolean) : Startup

    /** The app can't be used, and a window says why. */
    sealed interface Stopped : Startup

    data object AlreadyOpen : Stopped

    /** The data was written by a newer version of the app. */
    data object NewerData : Stopped

    /** The data file is damaged and can't be opened. [error] is what opening it ran into, if it got that far. */
    class Damaged(val error: Throwable?) : Stopped

    /** [backupPath] is the copy made before a failed upgrade, when one was made. */
    class Failed(val backupPath: Path?, val error: Throwable) : Stopped {
        val upgradeFailed: Boolean get() = error is DatabaseUpgradeException
    }
}

/**
 * Finishes a restore that was cut off, checks the data file, brings it up to date and builds the
 * app. Never throws, so there is always a window to show.
 */
fun startDesktop(
    config: DatabaseConfig = DatabaseConfig(),
    printer: ReceiptPrinter = WindowsReceiptPrinter(),
    clock: Clock = Clock.systemDefaultZone(),
    work: SlowWork = SlowWork(),
    backup: BackupRunner = backupRunner(config, clock),
    picker: FolderPicker = SwingFolderPicker(),
    restores: RestorePages = restorePages(config, clock, work, backup, picker),
    help: HelpViewModel = helpFor(config, clock, work, backup)
): Startup {
    fun ready(dataMissing: Boolean = false, dataDamaged: Boolean = false) =
        Startup.Ready(
            DesktopRuntimeFactory.sqlite(
                config, clock, printer, work, backup, picker, restores, dataMissing, dataDamaged, help
            ),
            dataMissing, dataDamaged
        )

    return try {
        // First, because until then there may be no data file, and opening one would make it.
        finishPendingRestore(config, clock)
        when (checkDataFile(config.databasePath)) {
            DataFileState.MISSING -> ready(dataMissing = backup.restoreService(config).hasRecordsOnPc())
            DataFileState.WHOLE -> ready()
            DataFileState.NEWER -> Startup.NewerData
            DataFileState.DAMAGED -> try {
                // An upgrade rewrites the data, which could lose more of a damaged file.
                if (DatabaseMigrator(DatabaseConnectionFactory(config)).hasPendingMigrations()) {
                    Startup.Damaged(null)
                } else {
                    ready(dataDamaged = true)
                }
            } catch (error: Exception) {
                // Anything that isn't from the database says nothing about the file.
                if (generateSequence<Throwable>(error) { it.cause }.none { it is SQLException }) throw error
                Startup.Damaged(error)
            }
        }
    } catch (error: Throwable) {
        // Throwable, because a damaged installation fails with an Error, not an Exception.
        val backup = (error as? DatabaseUpgradeException)?.backupPath
        Startup.Failed(backup?.toAbsolutePath(), error)
    }
}
