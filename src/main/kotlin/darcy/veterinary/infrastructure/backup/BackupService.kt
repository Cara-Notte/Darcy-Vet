package darcy.veterinary.infrastructure.backup

import darcy.veterinary.infrastructure.database.DataFileState
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.checkDataFile
import darcy.veterinary.infrastructure.database.openReadOnly
import darcy.veterinary.infrastructure.diagnostics.ErrorLog
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.sql.Connection
import java.time.Clock
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class CopyResult { DONE, NOT_NEEDED, FAILED, DATA_DAMAGED }

/** What to tell the clinic about a folder it picked. */
data class PlaceCheck(val warning: PlaceWarning?, val hasOtherClinic: Boolean)

/**
 * Copies the clinic's data to the PC and to a second place. A copy gets its name only after it was
 * opened and found whole, and never replaces another one.
 *
 * Copies on the PC and in different places can run at the same time, on different threads. Only one
 * runs per place. Failures are noted and returned, not thrown.
 */
class BackupService internal constructor(
    private val config: DatabaseConfig,
    private val state: LocalStateStore,
    private val clock: Clock,
    private val log: ErrorLog?,
    private val openForWriting: (Path) -> OutputStream = { Files.newOutputStream(it) },
    private val checkCopy: (Path) -> DataFileState
) {
    constructor(config: DatabaseConfig, state: LocalStateStore, clock: Clock, log: ErrorLog?) :
        this(config, state, clock, log, checkCopy = ::checkDataFile)

    private val pcLock = Any()

    /** One for each place, so that a place that hangs doesn't hold up the one picked instead of it. */
    private val placeLocks = ConcurrentHashMap<Path, Any>()

    /** Counts the calls of [choosePlace], to tell which folder was picked last. */
    private val choices = AtomicInteger()

    /** The number of the choice in use. Guarded by [choices]. */
    private var choiceInUse = 0

    /**
     * True unless the last copy the app made is of this clinic, from today, still on the PC, and the
     * data hasn't changed since. Also true when that can't be told, so that the copy is tried and
     * its failure is known.
     */
    fun isDue(): Boolean = try {
        val now = now()
        val stored = state.load()
        val clinicId = openReadOnly(config.databasePath).use(::clinicIdIn)
        val copiedToday = copiesIn(config.backupDirectory).any { copy ->
            copy.clinicId == clinicId && copy.takenAt.toString() == stored.lastOnPc &&
                copy.takenAt <= now && copy.takenAt.toLocalDate() == now.toLocalDate()
        }
        !copiedToday || changeCounter() != stored.copiedCounter
    } catch (_: Exception) {
        true
    }

    /** Always makes a copy, also when nothing changed. */
    fun copyOnPc(): CopyResult = synchronized(pcLock) {
        val now = now()
        // Read before the copy: a save during the copy then makes another one due.
        var counter = 0L
        val attempt = attempt {
            Files.createDirectories(config.backupDirectory)
            counter = changeCounter()
            Attempt(CopyResult.DONE, copyDatabase(now))
        }
        val copy = attempt.copy
        if (copy == null) {
            remember { it.copy(pcFailed = true) }
        } else {
            remember { it.copy(lastOnPc = copy.takenAt.toString(), pcFailed = false, copiedCounter = counter) }
            deleteOldCopies(copy, now)
        }
        attempt.result
    }

    /**
     * Brings the newest copy on the PC to the second place, or makes one there when the PC has none
     * or its last one failed. NOT_NEEDED without a place, when that copy is there already, or when
     * another place was chosen meanwhile. With DATA_DAMAGED, the last good copy on the PC is still
     * sent if it wasn't there yet.
     */
    fun copyToPlace(): CopyResult {
        val place = try {
            state.loadOrThrow().place ?: return CopyResult.NOT_NEEDED
        } catch (error: IOException) {
            // Whether there is a place isn't known, so this must not look like there is none.
            log?.note(error, "backup")
            return CopyResult.FAILED
        }
        return synchronized(lockOf(Path.of(place))) { copyTo(place) }
    }

    private fun copyTo(place: String): CopyResult {
        val now = now()
        val attempt = attempt { copyTo(Path.of(place), now, always = false) }
        val copy = attempt.copy
        // Of a place that isn't in use any more, nothing is worth knowing.
        fun rememberOfPlace(change: (LocalState) -> LocalState) = remember { if (it.place == place) change(it) else it }
        if (copy == null) {
            rememberOfPlace { it.copy(placeFailed = true) }
        } else if (attempt.result == CopyResult.DATA_DAMAGED) {
            // The place can already have a later copy than the last one on the PC. ISO texts sort by time.
            rememberOfPlace {
                it.copy(lastInPlace = maxOf(it.lastInPlace.orEmpty(), copy.takenAt.toString()), placeFailed = true)
            }
        } else {
            rememberOfPlace { it.copy(lastInPlace = copy.takenAt.toString(), placeFailed = false) }
            if (attempt.result == CopyResult.DONE) deleteOldCopies(copy, now)
        }
        return if (state.load().place == place) attempt.result else CopyResult.NOT_NEEDED
    }

    private fun lockOf(place: Path): Any = placeLocks.computeIfAbsent(place.toAbsolutePath().normalize()) { Any() }

    /** Changes nothing. Throws when the folder can't be read. */
    fun checkPlace(folder: Path): PlaceCheck {
        val warning = placeWarning(folder, config.dataDirectory, System.getenv())
        if (warning == PlaceWarning.INSIDE_DATA) return PlaceCheck(warning, hasOtherClinic = false)
        val copies = copiesIn(placeIn(folder.toAbsolutePath()))
        val clinicId = if (copies.isEmpty()) null else openReadOnly(config.databasePath).use(::clinicIdIn)
        return PlaceCheck(warning, copies.any { it.clinicId != null && it.clinicId != clinicId })
    }

    /**
     * Makes a "Darcy Vet" folder in [folder] and tries it with a real copy. The place is stored only
     * on DONE; otherwise the earlier one stays. A "Darcy Vet" folder with copies is used as it is.
     * NOT_NEEDED when this took so long that a folder picked later is in use already.
     */
    fun choosePlace(folder: Path): CopyResult {
        val choice = choices.incrementAndGet()
        val now = now()
        return attempt {
            if (placeWarning(folder, config.dataDirectory, emptyMap()) == PlaceWarning.INSIDE_DATA) {
                throw IOException("The folder is inside the data folder")
            }
            val place = placeIn(folder.toAbsolutePath())
            // Held to the end, so that what this try removes is never what another one for the same folder needs.
            synchronized(lockOf(place)) { tryPlace(folder, place, choice, now) }
        }.result
    }

    private fun tryPlace(folder: Path, place: Path, choice: Int, now: LocalDateTime): Attempt {
        val isNew = makeFolder(place)
        // Only an empty folder can be deleted, so nothing is lost here.
        fun removeFolder() {
            if (isNew) runCatching { Files.delete(place) }
        }

        val attempt = attempt { copyTo(place, now, always = true) }
        val copy = attempt.copy
        if (copy == null) {
            removeFolder()
            return attempt
        }
        val result = synchronized(choices) {
            if (choiceInUse > choice) CopyResult.NOT_NEEDED
            else use(folder, copy, now).also { if (it == CopyResult.DONE) choiceInUse = choice }
        }
        if (result == CopyResult.DONE) deleteOldCopies(copy, now)
        if (result == CopyResult.NOT_NEEDED && !isInUse(place)) {
            // Nobody would look for the clinic's data here.
            runCatching { Files.delete(copy.path) }
            removeFolder()
        }
        return Attempt(result, copy)
    }

    /** True as well when it can't be told. */
    private fun isInUse(place: Path): Boolean = try {
        state.loadOrThrow().place?.let { isSame(Path.of(it), place) } ?: false
    } catch (_: Exception) {
        true
    }

    private fun isSame(inUse: Path, place: Path): Boolean = try {
        Files.isSameFile(inUse, place)
    } catch (_: NoSuchFileException) {
        false
    }

    /** Stores the folder of [copy] as the place. */
    private fun use(folder: Path, copy: CopyFile, now: LocalDateTime): CopyResult {
        val earlier = state.load()
        val stored = remember {
            it.copy(
                place = copy.path.parent.toString(),
                placePicked = folder.toAbsolutePath().toString(),
                placeAsked = true,
                placeSince = now.toString(),
                lastInPlace = copy.takenAt.toString(),
                placeFailed = false
            )
        }
        if (!stored) {
            // Forgotten after a restart, so it must not look chosen until then.
            remember {
                it.copy(
                    place = earlier.place,
                    placePicked = earlier.placePicked,
                    placeAsked = earlier.placeAsked,
                    placeSince = earlier.placeSince,
                    lastInPlace = earlier.lastInPlace,
                    placeFailed = earlier.placeFailed
                )
            }
            return CopyResult.FAILED
        }
        return CopyResult.DONE
    }

    /** "Nanti saja": the reminder counts from now. */
    fun skipPlace() {
        remember { it.copy(placeAsked = true, placeSince = now().toString()) }
    }

    /** [copy] is a finished copy, or null when there is none. */
    private class Attempt(val result: CopyResult, val copy: CopyFile?)

    private class DataDamagedException : Exception()

    private fun attempt(action: () -> Attempt): Attempt = try {
        action()
    } catch (error: Exception) {
        log?.note(error, "backup")
        Attempt(if (error is DataDamagedException) CopyResult.DATA_DAMAGED else CopyResult.FAILED, null)
    }

    /**
     * Never reads the database while writing to [place]: a slow USB drive or cloud folder would then
     * stop every save in the app. With [always], a copy that is there already is sent again, so the
     * place is really tried.
     */
    private fun copyTo(place: Path, now: LocalDateTime, always: Boolean): Attempt = try {
        val onPc = if (state.load().pcFailed) null else newestOnPc(now)
        if (onPc == null) Attempt(CopyResult.DONE, writeSnapshot(place, now)) else send(onPc, place, always)
    } catch (error: DataDamagedException) {
        if (always) throw error
        log?.note(error, "backup")
        Attempt(CopyResult.DATA_DAMAGED, sendLastMade(place))
    }

    private fun send(onPc: CopyFile, place: Path, always: Boolean): Attempt {
        val same = copiesIn(place).firstOrNull { copy ->
            copy.clinicId == onPc.clinicId && copy.takenAt == onPc.takenAt && Files.mismatch(copy.path, onPc.path) == -1L
        }
        if (same != null && !always) return Attempt(CopyResult.NOT_NEEDED, same)
        val sent = finishCopy(place, checkNotNull(onPc.clinicId), onPc.takenAt, onPc.path.fileName.toString()) { unfinished ->
            openForWriting(unfinished).use { Files.copy(onPc.path, it) }
        }
        return Attempt(CopyResult.DONE, sent)
    }

    /** Today's data is damaged, but the last good copy may not have reached the place yet. */
    private fun sendLastMade(place: Path): CopyFile? = try {
        val last = state.load().lastOnPc
        val copies = copiesIn(config.backupDirectory).filter { it.clinicId != null && it.takenAt.toString() == last }
        // With two clinics' copies from the same second, it can't be told whose is the last.
        val isKnown = copies.distinctBy { it.clinicId }.size == 1
        if (isKnown) send(copies.first(), place, always = false).copy else null
    } catch (error: Exception) {
        log?.note(error, "backup")
        null
    }

    /**
     * The copy the app made last, or else the newest one that isn't dated in the future. A wrong
     * clock can leave a later date on an older copy, which must not go in place of the last one.
     */
    private fun newestOnPc(now: LocalDateTime): CopyFile? {
        val clinicId = try {
            openReadOnly(config.databasePath).use(::clinicIdIn)
        } catch (error: Exception) {
            if (checkDataFile(config.databasePath) == DataFileState.DAMAGED) throw DataDamagedException()
            throw error
        }
        val copies = copiesIn(config.backupDirectory).filter { it.clinicId == clinicId }
        val last = state.load().lastOnPc
        return copies.firstOrNull { it.takenAt.toString() == last } ?: copies.firstOrNull { it.takenAt <= now }
    }

    private fun requireWholeData() {
        when (val found = checkDataFile(config.databasePath)) {
            DataFileState.WHOLE -> Unit
            DataFileState.DAMAGED -> throw DataDamagedException()
            DataFileState.MISSING, DataFileState.NEWER -> throw IOException("The data file is $found")
        }
    }

    /** Copies the data in use to the PC, after checking it. */
    private fun copyDatabase(now: LocalDateTime): CopyFile {
        requireWholeData()
        return openReadOnly(config.databasePath).use { connection ->
            finishCopy(config.backupDirectory, clinicIdIn(connection), now) { unfinished ->
                connection.prepareStatement("VACUUM INTO ?").use { statement ->
                    statement.setString(1, unfinished.toString())
                    statement.execute()
                }
            }
        }
    }

    /**
     * Copies the data in use to [place] without a copy on the PC. It goes through memory, because
     * the PC's disk may be full, and the database is let go before anything is written.
     */
    private fun writeSnapshot(place: Path, now: LocalDateTime): CopyFile {
        requireWholeData()
        val clinicId: String
        val data: ByteArray
        openReadOnly(config.databasePath).use { connection ->
            connection.createStatement().use { it.execute("BEGIN") }
            // From this first read until the connection closes, no save can change the file.
            clinicId = clinicIdIn(connection)
            data = Files.readAllBytes(config.databasePath)
        }
        return finishCopy(place, clinicId, now) { unfinished ->
            openForWriting(unfinished).use { it.write(data) }
        }
    }

    /**
     * Has [write] fill an empty file, checks it, and only then gives it a copy's name. Never makes
     * [directory], so a USB drive that is gone makes this fail. Uses [preferredName] if it is free.
     */
    private fun finishCopy(
        directory: Path,
        clinicId: String,
        takenAt: LocalDateTime,
        preferredName: String? = null,
        write: (Path) -> Unit
    ): CopyFile {
        removeLeftovers(directory)
        val names = listOfNotNull(preferredName) + (1..MAX_COPIES_A_SECOND).map { copyName(clinicId, takenAt, it) }
        for (name in names) {
            val copy = directory.resolve(name)
            if (isThere(copy)) continue
            val unfinished = unfinished(copy)
            try {
                Files.createFile(unfinished)
            } catch (_: FileAlreadyExistsException) {
                continue
            }
            try {
                write(unfinished)
                // On the disk before it counts: a USB drive may be pulled out right after.
                force(unfinished)
                val found = checkCopy(unfinished)
                if (found != DataFileState.WHOLE) throw IOException("The copy is $found")
                // The rename would replace a file that appeared meanwhile.
                if (isThere(copy)) throw FileAlreadyExistsException(copy.toString())
                Files.move(unfinished, copy, StandardCopyOption.ATOMIC_MOVE)
            } catch (error: Throwable) {
                runCatching { Files.deleteIfExists(unfinished) }
                throw error
            }
            forceName(copy)
            return CopyFile(copy, clinicId, takenAt)
        }
        throw FileAlreadyExistsException("Every number up to $MAX_COPIES_A_SECOND")
    }

    /** One that can't be deleted, such as one another PC is writing, is left. */
    private fun removeLeftovers(directory: Path) {
        Files.newDirectoryStream(directory).use { paths ->
            paths.filter(::isUnfinishedCopy).forEach { runCatching { Files.deleteIfExists(it) } }
        }
    }

    /**
     * Keeps the newest 30 days that have copies of the same clinic as [made], and every copy of
     * those days. Copies dated in the future are left alone and not counted. Called only after
     * [made] was finished in the same folder.
     */
    private fun deleteOldCopies(made: CopyFile, now: LocalDateTime) {
        try {
            val today = now.toLocalDate()
            val byDay = copiesIn(made.path.parent)
                .filter { it.clinicId == made.clinicId && it.takenAt.toLocalDate() <= today }
                .groupBy { it.takenAt.toLocalDate() }
            byDay.keys.sortedDescending().drop(KEPT_DAYS).flatMap(byDay::getValue)
                .filter { it.path != made.path }
                .forEach { Files.deleteIfExists(it.path) }
        } catch (error: Exception) {
            // The new copy is there all the same. The next one tries again.
            log?.note(error, "backup")
        }
    }

    private fun placeIn(folder: Path): Path {
        val isPlace = folder.fileName?.toString().equals(PLACE_FOLDER, ignoreCase = true) && copiesIn(folder).isNotEmpty()
        return if (isPlace) folder else folder.resolve(PLACE_FOLDER)
    }

    /** True when it made the folder, false when it was there. Never makes the folder above it. */
    private fun makeFolder(folder: Path): Boolean = try {
        Files.createDirectory(folder)
        true
    } catch (_: FileAlreadyExistsException) {
        false
    }

    /** What SQLite counts up in the file's header with every save. */
    private fun changeCounter(): Long =
        DataInputStream(Files.newInputStream(config.databasePath)).use { input ->
            input.skipNBytes(CHANGE_COUNTER_OFFSET)
            input.readInt().toLong() and 0xffffffffL
        }

    private fun clinicIdIn(connection: Connection): String =
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT value FROM app_settings WHERE key = 'clinic_id'").use { result ->
                check(result.next()) { "The database has no clinic ID" }
                // Any other text would make names that are never listed as copies.
                result.getString(1).also { check(CLINIC_ID.matches(it)) { "The clinic ID is not one the app makes" } }
            }
        }

    /** False when it couldn't be stored. The copy itself is not undone by that. */
    private fun remember(change: (LocalState) -> LocalState): Boolean = try {
        state.update(change)
        true
    } catch (error: Exception) {
        log?.note(error, "backup")
        false
    }

    /** In whole seconds, as in the names of copies. */
    private fun now(): LocalDateTime = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS)

    private companion object {
        const val KEPT_DAYS = 30
        const val MAX_COPIES_A_SECOND = 1000
        const val CHANGE_COUNTER_OFFSET = 24L
    }
}
