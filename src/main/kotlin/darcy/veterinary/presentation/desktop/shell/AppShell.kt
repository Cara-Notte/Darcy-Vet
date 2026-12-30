package darcy.veterinary.presentation.desktop.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.DesktopRuntime
import darcy.veterinary.presentation.desktop.access.LocalLocked
import darcy.veterinary.presentation.desktop.backup.BackupNotice
import darcy.veterinary.presentation.desktop.backup.BackupScreen
import darcy.veterinary.presentation.desktop.backup.RestoreFrom
import darcy.veterinary.presentation.desktop.backup.RestoreScreen
import darcy.veterinary.presentation.desktop.components.DiscardDialog
import darcy.veterinary.presentation.desktop.components.ignoreSecondClick
import darcy.veterinary.presentation.desktop.newvisit.NewVisitScreen
import darcy.veterinary.presentation.desktop.newvisit.NewVisitViewModel
import darcy.veterinary.presentation.desktop.pets.PetDetailScreen
import darcy.veterinary.presentation.desktop.pets.PetDetailViewModel
import darcy.veterinary.presentation.desktop.pets.PetPlace
import darcy.veterinary.presentation.desktop.pets.PetsScreen
import darcy.veterinary.presentation.desktop.pets.PetsViewModel
import darcy.veterinary.presentation.desktop.reports.ReportsScreen
import darcy.veterinary.presentation.desktop.settings.AppearanceScreen
import darcy.veterinary.presentation.desktop.settings.HelpScreen
import darcy.veterinary.presentation.desktop.settings.PriceListScreen
import darcy.veterinary.presentation.desktop.settings.PriceListViewModel
import darcy.veterinary.presentation.desktop.settings.ReceiptSettingsScreen
import darcy.veterinary.presentation.desktop.settings.ReceiptSettingsViewModel
import darcy.veterinary.presentation.desktop.settings.SecurityScreen
import darcy.veterinary.presentation.desktop.settings.SecurityViewModel
import darcy.veterinary.presentation.desktop.settings.SettingsScreen
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.today.TodayScreen
import darcy.veterinary.presentation.desktop.visit.VisitScreen
import darcy.veterinary.presentation.desktop.visit.VisitViewModel
import java.time.LocalDate

/** The side menu, the current screen, and the question about unsaved typing. */
@Composable
fun AppShell(
    runtime: DesktopRuntime,
    pets: () -> PetsViewModel = { runtime.pets },
    petDetail: (petId: String) -> PetDetailViewModel = runtime::petDetail,
    visit: (visitId: String) -> VisitViewModel = runtime::visit,
    addPet: (ownerId: String) -> PetsViewModel = runtime::addPet,
    priceList: () -> PriceListViewModel = runtime::priceList,
    receiptSettings: (notice: UiMessage?) -> ReceiptSettingsViewModel = runtime::receiptSettings,
    security: () -> SecurityViewModel = runtime::security,
    // Last, as tests pass it as a trailing block.
    newVisit: (petId: String?) -> NewVisitViewModel = runtime::newVisit
) {
    val shell = runtime.shell
    val strings = LocalStrings.current
    // Also on coming back from the locked page, which was the page meanwhile.
    if (!LocalLocked.current) SideEffect { Errors.log?.page = shell.screen.pageName }

    // A new one for each page, so that what one said can't show beside another.
    val page = remember(shell.screen) { PageFactsHolder() }

    Row(Modifier.fillMaxSize()) {
        SideMenu(
            clinicName = runtime.settings.clinicName,
            current = shell.screen.menuItem,
            sentence = strings.pomeranianSays(page.facts),
            onOpen = {
                // The menu always means today. Code that wants another day uses showDate, then opens the screen.
                if (it == MenuItem.TODAY) runtime.today.backToToday()
                // Going to the page that is open does nothing, and someone who presses Laporan wants it counted.
                if (it == MenuItem.REPORTS && shell.screen == Screen.Reports) runtime.reports.recount()
                shell.openFromMenu(it.target)
            },
            onLock = runtime::lock
        )
        Box(Modifier.weight(1f).fillMaxHeight().ignoreSecondClick { shell.screen }) {
            // Keyed, so that nothing a screen remembers carries over to the next one.
            key(shell.screen) {
                CompositionLocalProvider(LocalPageFacts provides page) {
                    CurrentScreen(
                        shell.screen, runtime, newVisit, visit, pets, petDetail, addPet, priceList, receiptSettings,
                        security
                    )
                }
            }
        }
    }

    if (shell.pendingLeave) {
        // The only question shown while locked: locking drops one that is waiting, so there it is always about
        // closing the app, and it names no record.
        CompositionLocalProvider(LocalLocked provides false) {
            DiscardDialog(shell::discardAndLeave, shell::stay)
        }
    }
}

/** Where each screen is plugged in. A branch may `remember` a view model built from [runtime]. */
@Composable
private fun CurrentScreen(
    screen: Screen,
    runtime: DesktopRuntime,
    newVisit: (String?) -> NewVisitViewModel,
    visit: (String) -> VisitViewModel,
    pets: () -> PetsViewModel,
    petDetail: (String) -> PetDetailViewModel,
    addPet: (String) -> PetsViewModel,
    priceList: () -> PriceListViewModel,
    receiptSettings: (UiMessage?) -> ReceiptSettingsViewModel,
    security: () -> SecurityViewModel
) {
    when (screen) {
        Screen.Today -> {
            DisposableEffect(Unit) { onDispose(runtime.access::restoredSeen) }
            TodayScreen(
                runtime.today,
                runtime.backup.notice,
                runtime.access.restored,
                onOpenBackup = { notice ->
                    // By way of Pengaturan, which is where its back button says it leads.
                    runtime.shell.openFromMenu(Screen.Settings)
                    runtime.shell.open(Screen.Backup)
                    if (notice == BackupNotice.DATA_DAMAGED) runtime.shell.open(Screen.Restore())
                },
                onOpen = runtime.shell::open
            )
        }
        is Screen.NewVisit -> {
            val viewModel = remember { newVisit(screen.petId) }
            SideEffect { runtime.shell.hasUnsavedChanges = { viewModel.hasUnsavedChanges } }
            NewVisitScreen(viewModel, onLeave = runtime.shell::back, onSaved = runtime::openSaved)
        }
        is Screen.VisitDetail -> {
            val viewModel = remember { visit(screen.visitId) }
            SideEffect { runtime.shell.hasUnsavedChanges = { viewModel.hasUnsavedChanges } }
            VisitScreen(
                viewModel, runtime.printing,
                onSetup = { runtime.shell.open(Screen.ReceiptSettings(it)) },
                onPayLater = {
                    // Also when the visit was opened from the pet page: the next customer is on Hari Ini.
                    runtime.today.backToToday()
                    runtime.shell.openFromMenu(Screen.Today)
                },
                onLeave = runtime.shell::back
            )
        }
        Screen.Pets -> {
            val viewModel = remember { pets().also { it.refresh() } }
            // Only the search is kept: a form that was left, or saved, is not come back to.
            DisposableEffect(Unit) { onDispose { runtime.pets.discard() } }
            SideEffect { runtime.shell.hasUnsavedChanges = { viewModel.hasUnsavedChanges } }
            PetsScreen(viewModel, typeAtOnce = !runtime.shell.cameBack, onOpen = runtime.shell::open)
        }
        is Screen.PetDetail -> {
            val viewModel = remember { petDetail(screen.petId) }
            SideEffect { runtime.shell.hasUnsavedChanges = { viewModel.hasUnsavedChanges } }
            PetDetailScreen(viewModel, runtime.printing, onBack = runtime.shell::back, onOpen = runtime.shell::open)
        }
        is Screen.AddPet -> {
            val viewModel = remember { addPet(screen.ownerId) }
            SideEffect { runtime.shell.hasUnsavedChanges = { viewModel.hasUnsavedChanges } }
            // Saving leads to the new pet in place of the form, so that back doesn't return to it.
            PetsScreen(viewModel, onBack = runtime.shell::back, onOpen = runtime.shell::replace)
        }
        Screen.Reports -> ReportsScreen(runtime.reports)
        Screen.Settings -> {
            val securityViewModel = remember { security() }
            SettingsScreen(
                runtime.settings, securityViewModel, runtime.backupPage, runtime.shell.cameFrom,
                onOpen = runtime.shell::open
            )
        }
        Screen.PriceList -> {
            val viewModel = remember { priceList() }
            // The currency and its lock, as a bill may have been saved since the last time.
            remember { runtime.settings.refresh() }
            SideEffect { runtime.shell.hasUnsavedChanges = { viewModel.hasUnsavedChanges } }
            PriceListScreen(viewModel, runtime.settings, onBack = runtime.shell::back)
        }
        Screen.Appearance -> {
            remember { runtime.settings.clearMessage() }
            AppearanceScreen(runtime.settings, onBack = runtime.shell::back)
        }
        Screen.Security -> {
            val viewModel = remember { security() }
            SecurityScreen(viewModel, onBack = runtime.shell::back)
        }
        Screen.Help -> HelpScreen(runtime.help, onBack = runtime.shell::back)
        is Screen.ReceiptSettings -> {
            val viewModel = remember { receiptSettings(screen.notice) }
            SideEffect { runtime.shell.hasUnsavedChanges = { viewModel.hasUnsavedChanges } }
            ReceiptSettingsScreen(viewModel, onBack = runtime.shell::back)
        }
        Screen.Backup -> {
            DisposableEffect(Unit) { onDispose(runtime.backupPage::left) }
            BackupScreen(
                runtime.backupPage,
                onRestore = { runtime.shell.open(Screen.Restore(it)) },
                onBack = runtime.shell::back
            )
        }
        is Screen.Restore -> {
            val viewModel = remember {
                runtime.restores.page(RestoreFrom.SETTINGS, runtime.appRuntime.accessService, screen.folder)
            }
            RestoreScreen(viewModel, onBack = runtime.shell::back)
        }
    }
}

private fun DesktopRuntime.priceList(): PriceListViewModel = PriceListViewModel(appRuntime.priceListService)

private fun DesktopRuntime.security(): SecurityViewModel =
    SecurityViewModel(
        appRuntime.accessService, work, onNewCode = access::replaceCode, onPasswordKnown = access::passwordKnown
    )

private fun DesktopRuntime.receiptSettings(notice: UiMessage?): ReceiptSettingsViewModel = ReceiptSettingsViewModel(
    appRuntime.settingsRepository, printer, printing, { appRuntime.priceListService.currency }, notice,
    onSaved = settings::reload
)

private fun DesktopRuntime.newVisit(petId: String?): NewVisitViewModel = with(appRuntime) {
    NewVisitViewModel(petFinder, ownerService, patientService, visitService, petId, clock, searching)
}

private fun DesktopRuntime.visit(visitId: String): VisitViewModel =
    VisitViewModel(
        visitId, appRuntime.visitService, appRuntime.clinicWorkspaceFacade, appRuntime.priceListService, clock
    )

/** The add-pet form of its own, already for this owner. */
private fun DesktopRuntime.addPet(ownerId: String): PetsViewModel =
    PetsViewModel(appRuntime.petFinder, appRuntime.ownerService, appRuntime.patientService, clock).also { viewModel ->
    runCatching { appRuntime.ownerService.getOwner(ownerId) }
        .onSuccess(viewModel::startPetFor).onFailure { Errors.note(it) }
}

private fun DesktopRuntime.petDetail(petId: String): PetDetailViewModel = with(appRuntime) {
    val place = petPlaces[petId]?.takeIf { shell.cameBack } ?: PetPlace().also { petPlaces[petId] = it }
    PetDetailViewModel(
        petId, clinicWorkspaceFacade, ownerService, patientService, medicalRecordService, billingService,
        visitService, clock, place
    )
}

/** Where a new visit leads: a pet that is here to its visit, a booking to the list of its day. */
internal fun DesktopRuntime.openSaved(visitId: String, bookedDay: LocalDate?) {
    if (bookedDay == null) {
        shell.replace(Screen.VisitDetail(visitId))
    } else {
        today.showDate(bookedDay)
        shell.openFromMenu(Screen.Today)
    }
}
