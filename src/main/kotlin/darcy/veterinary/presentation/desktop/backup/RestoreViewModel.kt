package darcy.veterinary.presentation.desktop.backup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.application.AccessService
import darcy.veterinary.application.Attempt
import darcy.veterinary.infrastructure.backup.RestorableCopy
import darcy.veterinary.infrastructure.backup.RestoreResult
import darcy.veterinary.infrastructure.backup.RestoreService
import darcy.veterinary.infrastructure.backup.ThisPc
import darcy.veterinary.infrastructure.backup.UnreadCopy
import darcy.veterinary.infrastructure.backup.asOneList
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.access.TryWait
import darcy.veterinary.presentation.desktop.access.accessProblem
import darcy.veterinary.presentation.desktop.text.UiMessage
import java.nio.file.Path
import java.time.Clock
import java.time.LocalDateTime

/** Where a copy is brought back from, which decides whose password applies afterwards. */
enum class RestoreFrom(val thisPc: ThisPc) {
    /** From within the app. The password and the code stay. */
    SETTINGS(ThisPc.KEEP),

    /** On a PC without records. A new password is made afterwards. */
    FIRST_START(ThisPc.CLEAR),

    /** The data can't be opened, so its password can't be read either, and that of the copy applies. */
    DAMAGED(ThisPc.FROM_COPY)
}

/** What becomes of the data that is replaced. */
enum class OldData { SAVED_AS_COPY, FILE_KEPT, NOTHING_THERE }

/** Replaces the data with a copy and tells what came of it. Nothing else can be done in the app meanwhile. */
typealias Restore = (copy: Path, thisPc: ThisPc, done: (RestoreResult) -> Unit) -> Unit

/** A copy that takes longer to read, such as one that is still online only, doesn't hold up the next one any more. */
internal const val SLOW_COPY_MILLIS = 10_000L

/** Makes the page that brings a copy back, for wherever it is needed. */
class RestorePages(
    private val service: RestoreService,
    private val runner: BackupRunner,
    private val picker: FolderPicker,
    private val work: SlowWork,
    private val clock: Clock,
    private val restore: Restore,
    /** The data is that of a copy from this time, and has to be opened anew. */
    private val onRestored: (RestoreFrom, LocalDateTime) -> Unit
) {
    /** Without [access] the password isn't asked for: there is none, or it was given a moment ago. */
    fun page(from: RestoreFrom, access: AccessService? = null, folder: Path? = null) = RestoreViewModel(
        service, access, picker, from, work, clock, restore, runner::after, runner.dataDamaged, folder
    ) { onRestored(from, it) }
}

/**
 * The list of copies, and bringing one back. Belongs to one visit to the page. Used from the UI thread only.
 * [folder] is one the user picked before, which is looked in as well.
 */
class RestoreViewModel(
    private val service: RestoreService,
    private val access: AccessService?,
    private val picker: FolderPicker,
    val from: RestoreFrom,
    private val work: SlowWork,
    private val clock: Clock,
    private val restore: Restore,
    /** Runs a task on the UI thread after some time. */
    private val later: (millis: Long, task: () -> Unit) -> Unit,
    dataDamaged: Boolean = false,
    folder: Path? = null,
    /** The service counts wrong tries here together with those at the locked screen. */
    val wait: TryWait = TryWait(),
    private val onRestored: (LocalDateTime) -> Unit
) {
    /** Looks in one place, and then reads the copies there one after another, the newest first. */
    private inner class Search(look: () -> List<UnreadCopy>, private val done: (Search) -> Unit = {}) {
        var found: List<RestorableCopy> by mutableStateOf(emptyList())
            private set
        var isRunning: Boolean by mutableStateOf(true)
            private set
        private var isStopped = false
        private val unread = ArrayDeque<UnreadCopy>()

        /** More than one when the earlier ones were too slow. */
        private var reading = 0

        init {
            work.run(look) { result ->
                unread += result.orNoted().orEmpty()
                next()
            }
        }

        /** What is still being read then is dropped. */
        fun stop() {
            isStopped = true
        }

        private fun next() {
            if (isStopped) return
            val read = unread.removeFirstOrNull()
            if (read == null) {
                if (reading == 0 && isRunning) {
                    isRunning = false
                    done(this)
                }
                return
            }
            reading++
            var isWaitedFor = true
            fun goOn() {
                if (!isWaitedFor) return
                isWaitedFor = false
                next()
            }
            later(SLOW_COPY_MILLIS, ::goOn)
            work.run(read) { result ->
                reading--
                if (isStopped) return@run
                result.orNoted()?.let { found = found + it }
                if (isWaitedFor) goOn() else if (unread.isEmpty()) next()
            }
        }

        /** The service notes and leaves out what can't be read. Only an Error, such as too little memory, gets here. */
        private fun <T> Result<T>.orNoted(): T? = onFailure { Errors.note(it, "restore") }.getOrNull()
    }

    private val onPc = Search(service::onPc)
    private val inPlace = Search(service::inPlace)
    private var inFolder: Search? by mutableStateOf(folder?.let { Search({ service.inFolder(it) }) })
    private val searches: List<Search> get() = listOfNotNull(onPc, inPlace, inFolder)

    /** Newest first. Grows while [searching], also in the middle. */
    val copies: List<RestorableCopy>
        get() = asOneList(*searches.map { it.found }.toTypedArray())

    /** A file that was picked is being read. */
    private var readingFiles by mutableIntStateOf(0)

    /** A place is still being looked in, which can take as long as it likes: what was found can be used already. */
    val searching: Boolean get() = readingFiles > 0 || searches.any { it.isRunning }

    /** A new PC doesn't know yet where the second place is. */
    val canPickFolder: Boolean = from != RestoreFrom.SETTINGS

    val oldData: OldData = when {
        from == RestoreFrom.FIRST_START -> OldData.NOTHING_THERE
        from == RestoreFrom.DAMAGED || dataDamaged -> OldData.FILE_KEPT
        else -> OldData.SAVED_AS_COPY
    }

    val now: LocalDateTime get() = LocalDateTime.now(clock)

    /** The copy that was picked, while the password is asked for or [question] is up. */
    private var picked: RestorableCopy? by mutableStateOf(null)
    private var allowed by mutableStateOf(access == null)

    /** The password is asked for. */
    val asksPassword: Boolean get() = picked != null && !allowed

    /** "Pulihkan data?" about this copy. */
    val question: RestorableCopy? get() = picked?.takeIf { allowed }

    var password: String by mutableStateOf("")
        private set

    /** What is wrong with the password. */
    var passwordMessage: UiMessage? by mutableStateOf(null)
        private set

    /** The password is being checked. */
    var busy: Boolean by mutableStateOf(false)
        private set
    val canTry: Boolean get() = !busy && wait.seconds == null && password.isNotEmpty()

    /** Why nothing was brought back, or why what was picked can't be used. */
    var message: UiMessage? by mutableStateOf(null)
        private set

    /** The window with the folders or files is open. */
    private var picking = false

    /** The last one picked. What an earlier one that was slow still says is dropped. */
    private var lastFile: Path? = null

    /** The restore before this page has failed, and the data had to be opened anew. */
    fun tellFailed() {
        message = UiMessage.RESTORE_FAILED
    }

    /** The page is left for good: no other copy is read any more. */
    fun left() = searches.forEach { it.stop() }

    /**
     * "Pilih folder cadangan". [title] is what the window that asks is called. What is in the folder takes the place of
     * what was in an earlier one.
     */
    fun pickFolder(title: String) = pick({ picker.pickFolder(title) }) { folder ->
        inFolder?.stop()
        inFolder = Search({ service.inFolder(folder) }) { if (it.found.isEmpty()) message = UiMessage.FOLDER_WITHOUT_COPIES }
    }

    /** "Pilih file lain". */
    fun pickFile(title: String) = pick({ picker.pickFile(title) }) { file ->
        lastFile = file
        readingFiles++
        work.run({ service.describe(file) }) { result ->
            readingFiles--
            result.onFailure { Errors.note(it, "restore") }
            // Nor may a slow one take the place of a copy that was chosen since.
            if (file !== lastFile || picked != null) return@run
            result.onFailure { message = UiMessage.RESTORE_FAILED }.onSuccess { copy ->
                if (copy == null) message = UiMessage.COPY_DAMAGED else choose(copy)
            }
        }
    }

    private fun pick(ask: () -> Path?, then: (Path) -> Unit) {
        if (picking || picked != null) return
        picking = true
        message = null
        // Only after the click has been dealt with, because the picker keeps the UI thread until it is closed.
        work.run({}) {
            val path = try {
                ask()
            } catch (error: Exception) {
                Errors.note(error, "restore")
                message = UiMessage.RESTORE_FAILED
                null
            }
            picking = false
            if (path != null) then(path)
        }
    }

    /** "Pulihkan" beside a copy. Asks for the password first, once for as long as the page is open. */
    fun choose(copy: RestorableCopy) {
        if (picked != null) return
        message = null
        password = ""
        passwordMessage = null
        wait.update()
        picked = copy
    }

    fun changePassword(text: String) {
        if (busy) return
        passwordMessage = null
        password = text
    }

    fun checkPassword() {
        val service = access ?: return
        wait.update()
        if (!asksPassword || !canTry) return
        val typed = password
        busy = true
        passwordMessage = null
        work.run({ service.tryPassword(typed) }) { result ->
            busy = false
            password = ""
            result.onFailure { passwordMessage = accessProblem(it) }.onSuccess { attempt ->
                when (attempt) {
                    Attempt.Right -> allowed = true
                    Attempt.Wrong -> passwordMessage = UiMessage.PASSWORD_WRONG
                    is Attempt.Wait -> wait.start(attempt.seconds)
                }
            }
        }
    }

    /** Neither the password nor the yes is given. */
    fun drop() {
        if (busy) return
        picked = null
        password = ""
    }

    /** The answer to [question] is yes. */
    fun confirm() {
        val copy = question ?: return
        // Gone at once, so that a second click finds nothing to say yes to.
        picked = null
        restore(copy.path, from.thisPc) { result ->
            when (result) {
                RestoreResult.DONE -> onRestored(copy.takenAt)
                RestoreResult.COPY_DAMAGED -> message = UiMessage.COPY_DAMAGED
                RestoreResult.COPY_NEWER -> message = UiMessage.COPY_NEWER
                RestoreResult.SAVING_TODAY_FAILED -> message = UiMessage.SAVING_TODAY_FAILED
                RestoreResult.FAILED -> message = UiMessage.RESTORE_FAILED
            }
        }
    }
}
