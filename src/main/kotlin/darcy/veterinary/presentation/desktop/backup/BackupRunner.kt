package darcy.veterinary.presentation.desktop.backup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.infrastructure.backup.BackupService
import darcy.veterinary.infrastructure.backup.CopyResult
import darcy.veterinary.infrastructure.backup.LocalState
import darcy.veterinary.infrastructure.backup.LocalStateStore
import darcy.veterinary.infrastructure.backup.PlaceCheck
import darcy.veterinary.infrastructure.backup.RestoreResult
import darcy.veterinary.infrastructure.backup.RestoreService
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.infrastructure.diagnostics.reportFacts
import darcy.veterinary.presentation.desktop.onNewThread
import darcy.veterinary.presentation.desktop.onUiThread
import java.io.IOException
import java.nio.file.Path
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** What the clinic should do something about, most urgent first. */
enum class BackupNotice { DATA_DAMAGED, PC_FAILED, PLACE_OVERDUE }

/** The longest that closing waits. */
internal const val CLOSING_MILLIS = 30_000L

/** A copy that runs for longer counts as failed until it ends, so that waiting for it hides nothing any more. */
internal const val STUCK_MILLIS = 5 * 60_000L

/** How long a folder that is being chosen has to answer. */
internal const val SILENT_MILLIS = 60_000L

private const val OVERDUE_DAYS = 7L

/** One thread, made when it is first needed, that doesn't keep the app open. */
internal fun daemonThread(name: String): Executor =
    Executors.newSingleThreadExecutor { task -> thread(start = false, isDaemon = true, name = name) { task.run() } }

internal fun afterMillis(millis: Long, task: () -> Unit) =
    CompletableFuture.delayedExecutor(millis, TimeUnit.MILLISECONDS).execute(task)

/** For the data of [config]. The app has only one, because only one [LocalStateStore] may be in use for it. */
fun backupRunner(
    config: DatabaseConfig,
    clock: Clock,
    onPc: Executor = daemonThread("backup-pc"),
    onPlace: Executor = daemonThread("backup-place"),
    onUi: (() -> Unit) -> Unit = ::onUiThread,
    background: (() -> Unit) -> Unit = ::onNewThread,
    later: (millis: Long, task: () -> Unit) -> Unit = ::afterMillis
): BackupRunner {
    val state = LocalStateStore(config.dataDirectory.resolve("local-state.json"))
    return BackupRunner(
        BackupService(config, state, clock, Errors.log), state, clock, onPc, onPlace, onUi,
        onChoosing = { background(it::run) }, later = later
    )
}

/**
 * Decides when copies are made, and what to say about them. Used from the UI thread only, and never holds it up,
 * except for [atOpening]. Copies on the PC, and bringing one back, run on [onPc] and those to the second place on [onPlace], each one at a
 * time, so that a place that hangs doesn't stop the copies on the PC. A folder that is being chosen is tried on
 * [onChoosing], which has a thread for each, so that another one can be tried when it hangs.
 */
class BackupRunner(
    private val service: BackupService,
    private val state: LocalStateStore,
    private val clock: Clock,
    private val onPc: Executor,
    onPlace: Executor,
    private val onUi: (() -> Unit) -> Unit = ::onUiThread,
    private val onChoosing: Executor = Executor { onNewThread(it::run) },
    /** For the next place, when the thread of the earlier one still hangs. */
    private val newPlaceThread: () -> Executor = { daemonThread("backup-place") },
    private val later: (millis: Long, task: () -> Unit) -> Unit = ::afterMillis
) {
    /** The copies that go to one place, one after another. */
    private inner class Lane(private val thread: Executor) {
        /** Those that have not ended. */
        var jobs by mutableIntStateOf(0)
            private set

        /** The one that is running takes too long. Those waiting behind it are as good as stuck too. */
        var stuck by mutableStateOf(false)
            private set
        private var asked = 0
        private var ended = 0

        val busy: Boolean get() = jobs > 0 && !stuck

        /** A copy to the place is waiting for its turn. It will take the newest one, so a second one isn't needed. */
        val copyWaits = AtomicBoolean()

        private fun markStuck() {
            stuck = true
            Errors.note(TimeoutException(), "backup")
        }

        fun run(work: () -> CopyResult, done: (CopyResult) -> Unit) {
            val job = ++asked
            jobs++
            thread.execute {
                val result = runCatching {
                    // From here, not from when it was asked for: it may have waited behind one that was stuck.
                    after(STUCK_MILLIS) { if (ended < job) markStuck() }
                    work()
                }
                onUi {
                    ended = job
                    jobs--
                    stuck = false
                    refresh()
                    try {
                        done(result.orFailed())
                    } finally {
                        if (!this@BackupRunner.busy) standing = null
                        endIfIdle()
                    }
                }
            }
        }
    }

    private val pc = Lane(onPc)
    private var place by mutableStateOf(Lane(onPlace))

    /** Folders that are being tried and still have time to answer. */
    private var choosing by mutableIntStateOf(0)

    /**
     * The [notice] while copies are being made. The one that was up before stays until that ends or it is no longer
     * true, so that Hari Ini doesn't jump back and forth, or until the copy on the PC finds something worse.
     */
    private var standing: BackupNotice? by mutableStateOf(null)

    private var stored: LocalState by mutableStateOf(LocalState())

    /** This PC's state couldn't be read, so there may have been a place that has to be picked again. */
    var placeForgotten: Boolean by mutableStateOf(false)
        private set

    /** "Nanti saja" since the app was opened, for when that can't be stored. */
    private var skippedAt: LocalDateTime? = null

    /** How the last copies since the app was opened ended. */
    var pcResult: CopyResult? by mutableStateOf(null)
        private set
    var placeResult: CopyResult? by mutableStateOf(null)
        private set

    var dataDamaged: Boolean by mutableStateOf(false)
        private set

    /** A copy is being brought back, and no other is begun. Also read by the threads of the copies. */
    @Volatile
    private var restoring = false

    /**
     * The data was just replaced and has no copy on the PC yet, so the newest one there is not of this data and must
     * not go to the second place. Also read by the threads of the copies.
     */
    @Volatile
    private var isNew = false

    /** A copy to the second place was left out because of a restore. */
    private var placeSkipped = false

    /** The last day the app was used, and the last day a try for the place ended. */
    private var usedOn: LocalDate? = null
    private var placeTriedOn: LocalDate? by mutableStateOf(null)

    /** What to do once everything has ended, while the app is closing. */
    private var closing: (() -> Unit)? = null
    private var isClosing = false

    /** Whether a place was picked or skipped. Never undone, also when the file that says so is damaged. */
    var placeAsked: Boolean by mutableStateOf(false)
        private set

    init {
        refresh()
    }

    val busy: Boolean
        get() = pc.busy || place.busy

    val notice: BackupNotice?
        get() = when {
            choosing > 0 -> null
            busy -> standing
            dataDamaged -> BackupNotice.DATA_DAMAGED
            pcFailed -> BackupNotice.PC_FAILED
            isPlaceOverdue() -> BackupNotice.PLACE_OVERDUE
            else -> null
        }

    /** The folder the clinic picked, or null. */
    val placeFolder: String?
        get() = stored.placePicked ?: stored.place

    /** When the data in the last good copies was taken. */
    val lastOnPc: LocalDateTime?
        get() = stored.lastOnPc.asTime()
    val lastInPlace: LocalDateTime?
        get() = stored.lastInPlace.asTime()

    val pcFailed: Boolean
        get() = stored.pcFailed || pcResult == CopyResult.FAILED || pc.stuck
    val placeFailed: Boolean
        get() = placeResult == CopyResult.FAILED || (stored.place != null && (stored.placeFailed || place.stuck))
    val now: LocalDateTime
        get() = LocalDateTime.now(clock)

    /**
     * Waits for the copy on the PC, so that it is from before any change, and sends it on in the background.
     * Never throws. Call it after the data was brought up to date.
     */
    fun atOpening(): CopyResult {
        usedOn = today()
        dataDamaged = false
        refresh()
        val result = pcEnded(runCatching { copyOnPc(always = pcFailed) })
        // A thread that can't be made must not stop the app from opening.
        runCatching(::sendToPlace).onFailure { Errors.note(it, "backup") }
        return result
    }

    /**
     * [atOpening] for when the window is there already: the copy on the PC is made on its own thread. [done] is
     * called when that has ended, or after [CLOSING_MILLIS], so that a disk that hangs doesn't keep the clinic out.
     */
    fun atReopening(done: () -> Unit) {
        usedOn = today()
        dataDamaged = false
        refresh()
        var isWaiting = true
        fun goOn() {
            if (!isWaiting) return
            isWaiting = false
            done()
        }
        after(CLOSING_MILLIS, ::goOn)
        copy(always = pcFailed) {
            isNew = false
            goOn()
        }
        // It was about the data from before.
        standing = null
    }

    /** In place of [atOpening] when the data is damaged: nothing is copied. */
    fun atOpeningDamaged() {
        usedOn = today()
        isNew = false
        dataDamaged = true
        refresh()
    }

    /** Called at every use. Does nothing on the same day. */
    fun atFirstUseOfDay() {
        if (restoring) return
        val today = today()
        if (today == usedOn) return
        usedOn = today
        copy(always = pcFailed)
    }

    /** "Cadangkan sekarang". */
    fun now() {
        // At most one waits behind a copy on the PC that hangs.
        if (!busy && pc.jobs <= 1 && !restoring) copy(always = true)
    }

    /** Brings copies of this data back. It has to share the state and the service of this runner. */
    fun restoreService(config: DatabaseConfig) = RestoreService(config, state, service, clock, Errors.log)

    /** For the clinic's report. Reads the data file of [config], so not for the UI thread. */
    fun reportFacts(config: DatabaseConfig): List<String> = reportFacts(config, state)

    /**
     * Runs [work], which brings a copy back, once the copies on the PC that were asked for have ended, and begins no
     * other copy until then. One that is on its way to the second place goes on, as it no longer needs the data.
     * When the PC's copies haven't ended after [SILENT_MILLIS], [work] is never run, and that is FAILED. After DONE,
     * nothing goes to the second place before [atReopening].
     */
    fun restore(work: () -> RestoreResult, done: (RestoreResult) -> Unit) {
        restoring = true
        fun end(result: RestoreResult) {
            if (result == RestoreResult.DONE) isNew = true
            restoring = false
            if (placeSkipped) sendToPlace()
            refresh()
            done(result)
        }
        // Taken by whichever comes first: its turn, or the end of waiting for it.
        val open = AtomicBoolean(true)
        after(SILENT_MILLIS) {
            if (open.compareAndSet(true, false)) {
                Errors.note(TimeoutException(), "restore")
                end(RestoreResult.FAILED)
            }
        }
        onPc.execute {
            if (!open.compareAndSet(true, false)) return@execute
            val result = runCatching(work)
            onUi {
                end(
                    result.getOrElse {
                        Errors.note(it, "restore")
                        RestoreResult.FAILED
                    }
                )
            }
        }
    }

    /** After a restore on a new PC: "Nanti saja" was said before there was anything to copy. */
    fun askPlaceAgain() {
        if (stored.place != null) return
        skippedAt = null
        placeAsked = false
        try {
            state.update { if (it.place == null) it.copy(placeAsked = false, placeSince = null) else it }
        } catch (error: Exception) {
            Errors.note(error, "backup")
        }
        refresh()
    }

    /**
     * Copies what isn't copied yet, then calls [done], at once when there is nothing to do. A place that is known
     * to hang isn't waited for. Whatever goes wrong, [done] is called.
     */
    fun atClosing(done: () -> Unit) {
        if (isClosing) return
        isClosing = true
        closing = done
        try {
            if (isIdle && isAllCopied()) {
                endClosing()
                return
            }
            after(CLOSING_MILLIS, ::endClosing)
            copy(always = pcFailed)
        } catch (error: Throwable) {
            Errors.note(error, "backup")
            endClosing()
        }
    }

    private fun isAllCopied(): Boolean {
        val placeBehind = stored.place != null && !place.stuck &&
            (placeFailed || stored.lastInPlace != stored.lastOnPc)
        return !placeBehind && !pcFailed && !service.isDue()
    }

    /** Nothing is running that is worth waiting for. */
    private val isIdle: Boolean
        get() = pc.jobs == 0 && !place.busy && choosing == 0

    private fun endIfIdle() {
        if (isIdle) endClosing()
    }

    private fun endClosing() {
        val done = closing ?: return
        closing = null
        done()
    }

    /** What to ask about [folder] before it is chosen. Slow, so not for the UI thread. May throw. */
    fun checkPlace(folder: Path): PlaceCheck = service.checkPlace(folder)

    /**
     * Tries [folder] with a real copy. Unless that is DONE, the earlier place stays, and this says nothing about it.
     * [done] can come long after [SILENT_MILLIS], when a folder that hung answers.
     */
    fun choosePlace(folder: Path, done: (CopyResult) -> Unit) {
        // The folder was looked at before, and has only now answered.
        if (restoring) return done(CopyResult.NOT_NEEDED)
        choosing++
        var hasTime = true
        fun stopWaiting() {
            if (!hasTime) return
            hasTime = false
            choosing--
            endIfIdle()
        }
        after(SILENT_MILLIS, ::stopWaiting)
        onChoosing.execute {
            val ended = runCatching { service.choosePlace(folder) }
            onUi {
                refresh()
                val result = ended.orFailed()
                if (result == CopyResult.DONE) {
                    // What still hangs there was meant for the earlier place.
                    if (place.jobs > 0) place = Lane(newPlaceThread())
                    placeEnded(result)
                    if (standing == BackupNotice.PLACE_OVERDUE) standing = null
                }
                done(result)
                stopWaiting()
            }
        }
    }

    /** Runs [task] on the UI thread once [millis] have passed. */
    internal fun after(millis: Long, task: () -> Unit) = later(millis) { onUi(task) }

    /** "Nanti saja". Counts until the app closes even when it can't be stored. */
    fun skipPlace() {
        skippedAt = now
        service.skipPlace()
        refresh()
        placeAsked = true
    }

    private fun copy(always: Boolean, done: () -> Unit = {}) {
        if (!busy) standing = notice
        pc.run({ copyOnPc(always) }) { result ->
            pcEnded(Result.success(result))
            // What this copy found is said at once, as the place may still take long.
            when (result) {
                CopyResult.DATA_DAMAGED -> standing = BackupNotice.DATA_DAMAGED
                CopyResult.FAILED -> standing = if (dataDamaged) BackupNotice.DATA_DAMAGED else BackupNotice.PC_FAILED
                CopyResult.DONE -> if (standing != BackupNotice.PLACE_OVERDUE) standing = null
                else -> Unit
            }
            done()
            sendToPlace()
        }
    }

    private fun copyOnPc(always: Boolean): CopyResult =
        if (always || service.isDue()) service.copyOnPc() else CopyResult.NOT_NEEDED

    private fun pcEnded(ended: Result<CopyResult>): CopyResult {
        val result = ended.orFailed()
        pcResult = result
        if (result == CopyResult.DONE) dataDamaged = false
        refresh()
        return result
    }

    private fun sendToPlace() {
        placeSkipped = restoring || isNew
        if (placeSkipped) return
        val lane = place
        if (!lane.copyWaits.compareAndSet(false, true)) return
        var skipped = false
        lane.run({
            lane.copyWaits.set(false)
            // It may have waited behind another one since.
            skipped = restoring || isNew
            if (skipped) CopyResult.NOT_NEEDED else service.copyToPlace()
        }) { result ->
            when {
                lane !== place -> Unit
                // At once if the restore has ended meanwhile, otherwise when it ends.
                skipped -> sendToPlace()
                else -> placeEnded(result)
            }
        }
    }

    private fun placeEnded(result: CopyResult) {
        placeResult = result
        placeTriedOn = today()
    }

    /** The service notes and returns what goes wrong. Only an Error, such as too little memory, gets here. */
    private fun Result<CopyResult>.orFailed(): CopyResult {
        val result = getOrElse {
            Errors.note(it, "backup")
            CopyResult.FAILED
        }
        if (result == CopyResult.DATA_DAMAGED) dataDamaged = true
        return result
    }

    private fun refresh() {
        try {
            stored = state.loadOrThrow()
            if (stored.place != null || (stored.placeAsked && skippedAt == null)) placeForgotten = false
        } catch (error: IOException) {
            // The report would otherwise not say why the place has to be picked again.
            Errors.note(error, "backup")
            placeForgotten = true
        }
        if (stored.placeAsked) placeAsked = true
    }

    /** A date in the future, from a wrong clock, doesn't end the reminder. */
    private fun isPlaceOverdue(): Boolean {
        if (!placeAsked) return false
        val today = today()
        if (stored.place != null && placeTriedOn != today && !place.stuck) return false
        val now = now
        val since = listOfNotNull(stored.lastInPlace.asTime(), stored.placeSince.asTime(), skippedAt)
            .filter { it <= now }.maxOrNull()
        return since == null || ChronoUnit.DAYS.between(since.toLocalDate(), today) >= OVERDUE_DAYS
    }

    private fun today(): LocalDate = LocalDate.now(clock)

    private fun String?.asTime(): LocalDateTime? = try {
        this?.let(LocalDateTime::parse)
    } catch (_: DateTimeParseException) {
        null
    }
}
