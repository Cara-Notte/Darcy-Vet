package darcy.veterinary.presentation.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.application.IdleTimer
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.infrastructure.backup.RestoreResult
import darcy.veterinary.infrastructure.backup.ThisPc
import darcy.veterinary.infrastructure.backup.finishPendingRestore
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.diagnostics.ErrorLog
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.infrastructure.diagnostics.ProblemReport
import darcy.veterinary.infrastructure.diagnostics.userDesktop
import darcy.veterinary.presentation.desktop.access.AccessStage
import darcy.veterinary.presentation.desktop.access.Restored
import darcy.veterinary.presentation.desktop.backup.CLOSING_MILLIS
import darcy.veterinary.presentation.desktop.backup.FolderPicker
import darcy.veterinary.presentation.desktop.backup.PickerUntilClosed
import darcy.veterinary.presentation.desktop.backup.RestoreFrom
import darcy.veterinary.presentation.desktop.backup.RestorePages
import darcy.veterinary.presentation.desktop.backup.SILENT_MILLIS
import darcy.veterinary.presentation.desktop.backup.SwingFolderPicker
import darcy.veterinary.presentation.desktop.backup.afterMillis
import darcy.veterinary.presentation.desktop.backup.backupRunner
import darcy.veterinary.presentation.desktop.backup.daemonThread
import darcy.veterinary.presentation.desktop.settings.HelpViewModel
import darcy.veterinary.presentation.desktop.settings.openFolder
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.print.ReceiptPrinter
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.LocalDateTime
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/** Startup option for local password recovery. */
private const val RESET_PASSWORD = "--reset-password"

internal fun asksToResetPassword(arguments: Array<String>): Boolean = RESET_PASSWORD in arguments

/** For the notes, when the check of the data file found damage without running into an error. */
private class DataFileDamagedException : Exception()

/** A restore that failed and left no data file. [done] still wants to know when it turns out to have worked. */
private class FailedRestore(val done: (RestoreResult) -> Unit) {
    /** Whether the data from before is there again. Null until the files of the restore were settled. */
    @Volatile
    var isOldDataBack: Boolean? = null
}

/** What the window waits for. Nothing can be done in it meanwhile, and nothing is saved. */
enum class Waiting { OPENING, RESTORING }

/** What is added while the window is [Waiting] for a restore. */
enum class WaitingNote {
    /** It takes long, such as with a USB drive that hangs. */
    LONG,

    /** The window was closed, and closes once the restore ends, or soon. */
    CLOSING
}

/**
 * What the window shows. Lives as long as the window, and is used from the UI thread only. [hold] keeps other
 * windows out, and is asked before anything touches the data. Unless it gives null, the data isn't opened.
 * [resetPassword] forgets the password and the code first.
 */
class DesktopSession(
    private val config: DatabaseConfig,
    private val printer: ReceiptPrinter,
    private val clock: Clock = Clock.systemDefaultZone(),
    background: (() -> Unit) -> Unit = ::onNewThread,
    onUi: (() -> Unit) -> Unit = ::onUiThread,
    private var resetPassword: Boolean = false,
    picker: FolderPicker = SwingFolderPicker(),
    onPc: Executor = daemonThread("backup-pc"),
    onPlace: Executor = daemonThread("backup-place"),
    later: (millis: Long, task: () -> Unit) -> Unit = ::afterMillis,
    desktop: () -> Path = ::userDesktop,
    openFolder: (Path) -> Unit = ::openFolder,
    private val hold: () -> Startup.Stopped? = { null }
) {
    /** The only one that pages may use. Named apart from the plain one, which would work on after locking. */
    private val pickerUntilLocked = PickerUntilClosed(picker)

    /** One for as long as the window, also when the data is opened anew. */
    private val backup by lazy { backupRunner(config, clock, onPc, onPlace, onUi, background, later) }
    private val work = SlowWork(background, onUi)
    private val restoreService by lazy { backup.restoreService(config) }

    /** For a window that says why the data can't be opened. The app itself has them in its runtime. */
    val restores: RestorePages by lazy {
        RestorePages(restoreService, backup, pickerUntilLocked, work, clock, ::restore, ::openRestored)
    }

    /** For every page and window that offers it, also when the data can't be opened. */
    val report: ProblemReport by lazy {
        ProblemReport(Errors.log ?: ErrorLog(config.logDirectory, clock), desktop, clock) { backup.reportFacts(config) }
    }
    val help: HelpViewModel by lazy { HelpViewModel(report, openFolder, work) }
    private var timer = IdleTimer({ 0 }, clock)

    var startup: Startup by mutableStateOf(open())
        private set

    private val runtime: DesktopRuntime?
        get() = (startup as? Startup.Ready)?.runtime

    /** Null while [startup] is stopped, as then it isn't known. */
    val language: AppLanguage?
        get() = runtime?.settings?.settings?.language

    /** Null while the clinic has no name, or it can't be read. */
    val clinicName: String?
        get() = runtime?.settings?.clinicName?.takeIf { it.isNotEmpty() }

    val appearance: AppAppearance
        get() = runtime?.settings?.settings?.appearance ?: AppAppearance.LIGHT

    private val crashed = AtomicBoolean()

    /** An error the window can't go on after. True only the first time. */
    fun crash(): Boolean = crashed.compareAndSet(false, true)

    /** Means nothing while [startup] is stopped. */
    val stage: AccessStage
        get() = runtime?.access?.stage ?: AccessStage.ENTER_PASSWORD

    var waiting: Waiting? by mutableStateOf(null)
        private set

    var waitingNote: WaitingNote? by mutableStateOf(null)
        private set

    /** Kept until the data opens, because only then the user can be told what became of it. */
    private var failedRestore: FailedRestore? = null

    /** For the window that says why the data can't be opened: a restore was tried, and failed. */
    val restoreFailed: Boolean get() = failedRestore != null

    /** Counts the restores, to tell whether one still runs. */
    private var restoreNumber = 0

    /** True from the moment nothing more can be done but wait for the last copy. */
    var closing: Boolean by mutableStateOf(false)
        private set

    /** What closes the window, when that was asked for during a restore. */
    private var exitAfterRestore: (() -> Unit)? = null

    /** The stage in the last picture drawn. */
    private var drawn: AccessStage? = null

    /** Opens the data anew. With [unlocked], the password isn't asked for again. */
    fun restart(unlocked: Boolean) = reopen(unlocked, restoredTo = null)

    /** "Coba lagi" in a window that says why the data can't be opened. */
    fun retry() {
        if (waiting == null && startup is Startup.Stopped) restart(unlocked = false)
    }

    /**
     * Any key, click, wheel or mouse movement. False when it must be dropped: it woke an app that was left alone
     * too long, or it came before the page was hidden, and would still do something to it.
     */
    fun touched(): Boolean {
        // It is meant for the window that says so, which has nothing to lock.
        if (crashed.get()) return true
        if (closing || waiting != null) return false
        val runtime = runtime ?: return true
        if (!runtime.access.canLock) timer.restart() else if (timer.touched()) lock()
        backup.atFirstUseOfDay()
        return stage != AccessStage.ENTER_PASSWORD || drawn == null || drawn == AccessStage.ENTER_PASSWORD
    }

    /** Every 5 seconds. */
    fun tick() {
        if (closing || waiting != null || crashed.get()) return
        val runtime = runtime ?: return
        if (!runtime.access.canLock) timer.restart() else if (timer.isOver()) lock()
    }

    fun lock() {
        runtime?.lock()
    }

    /**
     * Asks about unsaved typing, then copies what isn't copied yet, and calls [exit]. A restore is waited for,
     * though not for longer than a copy: when it is cut off, the next start finishes or drops it.
     */
    fun close(exit: () -> Unit) {
        when (waiting) {
            Waiting.OPENING -> return exit()
            Waiting.RESTORING -> {
                if (exitAfterRestore != null) return
                exitAfterRestore = exit
                waitingNote = WaitingNote.CLOSING
                backup.after(CLOSING_MILLIS) { closeIfAsked() }
                return
            }
            null -> Unit
        }
        val runtime = runtime ?: return exit()
        if (closing) return
        runtime.shell.requestExit {
            closing = true
            backup.atClosing(exit)
        }
    }

    /** Closes the window if that was asked for meanwhile. */
    private fun closeIfAsked(): Boolean {
        val exit = exitAfterRestore ?: return false
        exitAfterRestore = null
        closing = true
        exit()
        return true
    }

    /** Called each time the window has drawn [stage]. */
    internal fun drew(stage: AccessStage) {
        drawn = stage
    }

    /** Replaces the data with [copy]. Until [done] is called, or the data was opened anew, nothing else happens. */
    private fun restore(copy: Path, thisPc: ThisPc, done: (RestoreResult) -> Unit) {
        if (closing || waiting != null) return
        waiting = Waiting.RESTORING
        waitingNote = null
        failedRestore = null
        val mine = ++restoreNumber
        backup.after(SILENT_MILLIS) {
            if (mine == restoreNumber && waiting == Waiting.RESTORING && waitingNote == null) waitingNote = WaitingNote.LONG
        }
        var dataGone = false
        backup.restore({
            try {
                restoreService.restore(copy, thisPc)
            } finally {
                dataGone = isDataGone()
            }
        }) { result ->
            waiting = null
            waitingNote = null
            when {
                closing || closeIfAsked() -> Unit
                // What was saved now would go into a new, empty file. Opening anew first puts the old one back.
                result != RestoreResult.DONE && dataGone -> {
                    failedRestore = FailedRestore(done)
                    restart(unlocked = false)
                }
                else -> done(result)
            }
        }
    }

    /** True as well when it can't be told. */
    private fun isDataGone(): Boolean = try {
        Files.size(config.databasePath) == 0L
    } catch (error: IOException) {
        Errors.note(error, "restore")
        true
    }

    private fun openRestored(from: RestoreFrom, to: LocalDateTime) {
        if (from == RestoreFrom.FIRST_START) backup.askPlaceAgain()
        // When it only worked at a later try, anyone may have pressed "Coba lagi".
        val unlocked = from == RestoreFrom.SETTINGS && failedRestore == null
        failedRestore = null
        reopen(unlocked, restoredTo = to)
    }

    /** Finishes or undoes [failed]. True when it has worked after all. Throws when the files still can't be moved. */
    private fun worksNow(failed: FailedRestore): Boolean {
        // Once is enough, and after that opening the data may have made a new file.
        if (failed.isOldDataBack != null) return false
        if (finishPendingRestore(config, clock)) return true
        failed.isOldDataBack = !isDataGone()
        return false
    }

    /** As [open], but without holding up the window. */
    private fun reopen(unlocked: Boolean, restoredTo: LocalDateTime?) {
        waiting = Waiting.OPENING
        val failed = failedRestore
        // Null when there is something else to do first.
        work.run({ if (failed != null && worksNow(failed)) null else load() }) { result ->
            val loaded = result.getOrElse { Startup.Failed(null, it) }
            if (loaded == null) {
                waiting = null
                failed?.done?.invoke(RestoreResult.DONE)
                return@run
            }
            fun show() {
                startup = prepared(loaded, unlocked)
                if (failed != null) runtime?.access?.run {
                    val isBack = failed.isOldDataBack == true
                    tellRestoreFailed(if (isBack) UiMessage.RESTORE_FAILED_DATA_BACK else UiMessage.RESTORE_FAILED_DATA_GONE)
                    failedRestore = null
                }
                if (restoredTo != null) runtime?.access?.run {
                    // The data says itself whether its password came with the copy.
                    val withItsPassword = restored?.withItsPassword ?: false
                    tellRestored(Restored(restoredTo, LocalDateTime.now(clock), withItsPassword))
                }
                waiting = null
            }
            when {
                loaded !is Startup.Ready -> show()
                loaded.dataDamaged -> {
                    backup.atOpeningDamaged()
                    show()
                }
                // The copy on the PC first: until then the newest one known is from before a restore.
                else -> backup.atReopening(::show)
            }
        }
    }

    /** For the first picture of the window. */
    private fun open(): Startup {
        val loaded = load()
        if (loaded is Startup.Ready) if (loaded.dataDamaged) backup.atOpeningDamaged() else backup.atOpening()
        return prepared(loaded, unlocked = false)
    }

    /** The slow part, for any thread. */
    private fun load(): Startup = hold()
        ?: startDesktop(config, printer, clock, work, backup, pickerUntilLocked, restores, help)

    private fun prepared(loaded: Startup, unlocked: Boolean): Startup {
        val startup = if (loaded is Startup.Ready) begun(loaded, unlocked) else loaded
        when (startup) {
            is Startup.Failed -> Errors.note(startup.error, "startup")
            is Startup.Damaged -> Errors.note(startup.error ?: DataFileDamagedException(), "startup")
            is Startup.Ready -> if (startup.dataDamaged) Errors.note(DataFileDamagedException(), "startup")
            else -> Unit
        }
        return startup
    }

    private fun begun(loaded: Startup.Ready, unlocked: Boolean): Startup {
        return try {
            val service = loaded.runtime.appRuntime.accessService
            val reset = resetPassword
            if (reset) service.removePassword()
            resetPassword = false
            // Read here once, as after this it is asked for at every mouse movement.
            service.lockMinutes
            timer = IdleTimer({ service.lockMinutes }, clock)
            if (unlocked || reset) loaded.runtime.access.startUnlocked()
            loaded
        } catch (error: Throwable) {
            Startup.Failed(null, error)
        }
    }
}
