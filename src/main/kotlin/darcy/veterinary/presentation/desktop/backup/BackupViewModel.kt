package darcy.veterinary.presentation.desktop.backup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.infrastructure.backup.CopyResult
import darcy.veterinary.infrastructure.backup.PlaceWarning
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.text.UiMessage
import java.nio.file.Path
import java.time.LocalDateTime

/** Asked before [folder] is tried. With [canRestore], its copies can be brought back instead. */
class PlaceQuestion(val folder: Path, val sameDrive: Boolean, val otherClinic: Boolean, val canRestore: Boolean = false)

/**
 * "Cadangan data" in Pengaturan, and choosing the second place at the first start. Lives as long as the app, so that
 * what became of a slow folder is still told. Used from the UI thread only.
 */
class BackupViewModel(
    private val runner: BackupRunner,
    private val picker: FolderPicker,
    private val work: SlowWork,
    /** Whether the clinic has an owner or a pet. May be slow, and may throw. */
    private val hasRecords: () -> Boolean = { true }
) {
    /** From pressing the button until the folder was tried, dropped or didn't answer, except while [question] is up. */
    var choosing: Boolean by mutableStateOf(false)
        private set

    /** The part of [choosing] after a folder was picked. */
    var trying: Boolean by mutableStateOf(false)
        private set

    /** The number of the choice that [choosing] is about. What an earlier one still has to say comes late. */
    private var choice = 0

    var question: PlaceQuestion? by mutableStateOf(null)
        private set

    /** What became of a folder. Stays until it was seen, also when the page was left meanwhile. */
    var message: UiMessage? by mutableStateOf(null)
        private set
    private var messageSeen = false

    /** "Cadangkan sekarang" was pressed on this visit to the page. */
    private var asked by mutableStateOf(false)

    val busy: Boolean get() = runner.busy
    val now: LocalDateTime get() = runner.now
    val lastOnPc: LocalDateTime? get() = runner.lastOnPc
    val lastInPlace: LocalDateTime? get() = runner.lastInPlace
    val placeFolder: String? get() = runner.placeFolder

    /** Which place there was can't be read, so it has to be picked again. */
    val placeForgotten: Boolean get() = runner.placeForgotten

    /** What the clinic has to do something about, as Hari ini says it. */
    val notice: BackupNotice? get() = runner.notice

    val dataDamaged: Boolean get() = runner.notice == BackupNotice.DATA_DAMAGED

    /** Not beside [dataDamaged], which is why they failed then. */
    val pcFailed: Boolean get() = !busy && !dataDamaged && runner.pcFailed
    val placeFailed: Boolean get() = !busy && !dataDamaged && runner.placeFailed

    /** Whether "Cadangkan sekarang" has worked, in every place there is. Not known while a place was forgotten. */
    val finished: Boolean
        get() = asked && !busy && !placeForgotten && runner.pcResult == CopyResult.DONE &&
            !runner.pcFailed && !runner.placeFailed && runner.placeResult != CopyResult.DATA_DAMAGED

    /** [message] is on screen. */
    fun messageShown() {
        messageSeen = true
    }

    /** The page is left. */
    fun left() {
        asked = false
        if (messageSeen) tell(null)
    }

    fun copyNow() {
        if (busy) return
        tell(null)
        asked = true
        runner.now()
    }

    fun skipPlace() {
        left()
        runner.skipPlace()
    }

    /** Asks for a folder. [title] is what the window that does so is called. */
    fun choosePlace(title: String) {
        if (choosing) return
        question = null
        tell(null)
        asked = false
        choosing = true
        val mine = ++choice
        // Only after the click has been dealt with, because the picker keeps the UI thread until it is closed.
        work.run({}) {
            val folder = try {
                picker.pickFolder(title)
            } catch (error: Exception) {
                refuse(error)
                return@run
            }
            if (folder == null) choosing = false else check(folder, mine)
        }
    }

    private fun check(folder: Path, mine: Int) {
        waitForFolder(mine)
        work.run({
            val found = runner.checkPlace(folder)
            val hasRecords = runCatching(hasRecords).onFailure { Errors.note(it, "backup") }.getOrDefault(true)
            found to (found.hasOtherClinic && !hasRecords)
        }) { result ->
            // Too late to ask or try anything: the user has been told to pick another one.
            if (isLate(mine)) return@run
            result.onFailure(::refuse).onSuccess { (found, canRestore) ->
                when {
                    found.warning == PlaceWarning.INSIDE_DATA -> end(UiMessage.PLACE_INSIDE_DATA)
                    found.warning != null || found.hasOtherClinic -> {
                        end(null)
                        question = PlaceQuestion(
                            folder, found.warning == PlaceWarning.SAME_DRIVE, found.hasOtherClinic, canRestore
                        )
                    }
                    else -> tryPlace(folder, mine)
                }
            }
        }
    }

    /** The answer to [question] is yes. */
    fun usePlace() {
        val folder = question?.folder ?: return
        question = null
        choosing = true
        val mine = ++choice
        waitForFolder(mine)
        tryPlace(folder, mine)
    }

    fun dropPlace() {
        question = null
    }

    /** Gives up on a folder that doesn't answer, so that another one can be picked. */
    private fun waitForFolder(mine: Int) {
        trying = true
        runner.after(SILENT_MILLIS) { if (!isLate(mine)) end(UiMessage.PLACE_SILENT) }
    }

    private fun isLate(mine: Int): Boolean = mine != choice || !choosing

    private fun tryPlace(folder: Path, mine: Int) = runner.choosePlace(folder) { result ->
        if (isLate(mine)) {
            // It is in use from now on, whatever was said about it. Any other late answer changes nothing.
            if (result == CopyResult.DONE) tell(UiMessage.PLACE_ANSWERED)
        } else {
            end(
                when (result) {
                    CopyResult.DONE, CopyResult.NOT_NEEDED -> null
                    CopyResult.DATA_DAMAGED -> UiMessage.BACKUP_DATA_DAMAGED
                    CopyResult.FAILED -> UiMessage.PLACE_UNUSABLE
                }
            )
        }
    }

    private fun refuse(error: Throwable) {
        Errors.note(error, "backup")
        end(UiMessage.PLACE_UNUSABLE)
    }

    private fun end(message: UiMessage?) {
        choosing = false
        trying = false
        tell(message)
    }

    private fun tell(message: UiMessage?) {
        this.message = message
        messageSeen = false
    }
}
