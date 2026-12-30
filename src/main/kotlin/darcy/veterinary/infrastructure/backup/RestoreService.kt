package darcy.veterinary.infrastructure.backup

import darcy.veterinary.infrastructure.database.DataFileState
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.database.DatabaseMigrator
import darcy.veterinary.infrastructure.database.checkDataFile
import darcy.veterinary.infrastructure.database.integrityState
import darcy.veterinary.infrastructure.database.openReadOnly
import darcy.veterinary.infrastructure.diagnostics.ErrorLog
import darcy.veterinary.infrastructure.sqlite.PASSWORD_KEY
import darcy.veterinary.infrastructure.sqlite.PASSWORD_OF_COPY_KEY
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.sql.Connection
import java.time.Clock
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * A whole copy that can be brought back. [inPlace] is true for one in the second place or in the
 * folder the user picked. With both [onPc] and [inPlace], [path] is the one on the PC.
 */
data class RestorableCopy(
    val path: Path,
    val takenAt: LocalDateTime,
    val owners: Int,
    val pets: Int,
    val onPc: Boolean,
    val inPlace: Boolean,
    /** Whether a password comes with it. */
    val hasPassword: Boolean,
    /** Of what is in it, because two files of the same name can hold something else. */
    val digest: String
)

/** Reads one copy in full, which can take long. Null when it is damaged, can't be read or isn't one for the list. */
typealias UnreadCopy = () -> RestorableCopy?

/** Newest first, with one line for a copy that is in several places. The first of [lists] that has it gives the path. */
fun asOneList(vararg lists: List<RestorableCopy>): List<RestorableCopy> =
    lists.flatMap { it }
        .groupBy { it.takenAt to it.digest }
        .map { (_, same) -> same.first().copy(onPc = same.any { it.onPc }, inPlace = same.any { it.inPlace }) }
        .sortedByDescending { it.takenAt }

enum class RestoreResult { DONE, COPY_DAMAGED, COPY_NEWER, SAVING_TODAY_FAILED, FAILED }

/** Whose password, code, lock time, printer and paper size apply afterwards: this PC's, the copy's, or none. */
enum class ThisPc { KEEP, FROM_COPY, CLEAR }

/** The settings that belong to this PC and not to the clinic's data. */
fun isThisPcKey(key: String): Boolean = key == "printer_name" || key == "paper" || key.startsWith("access_")

/**
 * Lists the copies and brings one back. Copies are only read, never written to. Every call can take
 * long with a slow USB drive or cloud folder. Except by [describe], failures are noted and returned, not thrown.
 */
class RestoreService internal constructor(
    private val config: DatabaseConfig,
    private val state: LocalStateStore,
    private val backups: BackupService,
    private val clock: Clock,
    private val log: ErrorLog?,
    private val files: RestoreFiles
) {
    constructor(config: DatabaseConfig, state: LocalStateStore, backups: BackupService, clock: Clock, log: ErrorLog?) :
        this(config, state, backups, clock, log, RestoreFiles(config, clock))

    /**
     * The copies in each place, newest first. Only their names were looked at, so that one that is slow or hangs
     * doesn't hold up the others. [asOneList] puts what is read of them together.
     *
     * When there are surely no records in the app, copies without any aren't for the list. The app makes one of itself
     * at its first start, which would hide what to do on a new PC.
     *
     * On the PC every copy is listed: after a restore from another clinic, that includes the data from before.
     * Elsewhere a clinic with records sees its own copies and those from before an update, any other sees all.
     */
    fun onPc(): List<UnreadCopy> = unread(listOf(config.backupDirectory), ofAnyClinic = true)

    /** Those in the second place. Empty without one, or when it is gone. */
    fun inPlace(): List<UnreadCopy> = unread(listOfNotNull(placeFolder()))

    /** Those in a folder the user picked, or in its "Darcy Vet" folder. */
    fun inFolder(folder: Path): List<UnreadCopy> = unread(listOf(folder, folder.resolve(PLACE_FOLDER)))

    /** Whether a copy on the PC holds an owner or a pet. */
    fun hasRecordsOnPc(): Boolean = filesIn(config.backupDirectory).any { read(it.path)?.hasRecords ?: false }

    private fun unread(folders: List<Path>, ofAnyClinic: Boolean = false): List<UnreadCopy> {
        val inUse = quietly { dataInUse() }
        val own = inUse?.clinicWithRecords.takeUnless { ofAnyClinic }
        val needsRecords = inUse?.isEmpty ?: false
        return folders.flatMap(::filesIn)
            .distinctBy { quietly { it.path.toRealPath() } ?: it.path }
            .filter { own == null || it.clinicId == null || it.clinicId == own }
            .sortedByDescending { it.takenAt }
            .map { file ->
                { read(file.path)?.takeIf { it.hasRecords || !needsRecords }?.let { copyOf(file.path, file.takenAt, it) } }
            }
    }

    private fun copyOf(file: Path, takenAt: LocalDateTime, contents: Contents): RestorableCopy {
        val onPc = isIn(config.backupDirectory, file)
        return RestorableCopy(file, takenAt, contents.owners, contents.pets, onPc, inPlace = !onPc, contents.hasPassword, contents.digest)
    }

    /**
     * For "Pilih file lain". Null when it isn't a whole copy. Throws when that can't be told, such as after the USB
     * drive was pulled out.
     */
    fun describe(file: Path): RestorableCopy? {
        val contents = contentsOf(file) ?: return null
        val inPlace = placeFolder()?.let { isIn(it, file) } ?: false
        return copyOf(file, takenAt(file), contents).copy(inPlace = inPlace)
    }

    /** Without a copy's name, its time is the file's. */
    private fun takenAt(file: Path): LocalDateTime = copyNamed(file)?.takenAt
        ?: LocalDateTime.ofInstant(Files.getLastModifiedTime(file).toInstant(), clock.zone).truncatedTo(ChronoUnit.SECONDS)

    /**
     * Replaces the clinic's data with [copy], after saving today's as a copy. On anything but DONE
     * the data is as it was. If the app stops halfway, [finishPendingRestore] goes on.
     *
     * Nothing else may use the database meanwhile: a save after today's copy was made would be lost.
     */
    @Synchronized
    fun restore(copy: Path, access: ThisPc): RestoreResult {
        val result = noting { tryRestore(copy, access) } ?: RestoreResult.FAILED
        // Refused without an error, but the clinic's report has to show it all the same.
        if (result == RestoreResult.COPY_DAMAGED) log?.note(IOException("The copy is damaged"), "restore")
        if (result != RestoreResult.DONE) noting { files.removeStaging() }
        return result
    }

    private fun tryRestore(copy: Path, access: ThisPc): RestoreResult {
        if (files.isOwn(copy)) throw IOException("The file belongs to a restore")
        // Throws when the state can't be told, before anything is changed.
        val dataState = checkDataFile(config.databasePath)
        files.clearLeftovers()

        val refused = prepare(copy, takenAt(copy), access, settingsNow(dataState))
        if (refused != null) return refused

        val isWhole = dataState == DataFileState.WHOLE || dataState == DataFileState.NEWER
        if (isWhole) {
            when (backups.copyOnPc()) {
                // Damage found only now: the file is then kept, as when it was found before.
                CopyResult.DONE, CopyResult.DATA_DAMAGED -> Unit
                CopyResult.NOT_NEEDED, CopyResult.FAILED -> return RestoreResult.SAVING_TODAY_FAILED
            }
        }
        // The restored file can have the same counter by chance, and would then look copied already.
        // Before the swap, so it also holds when the next start has to finish it.
        noting { state.update { it.copy(copiedCounter = null) } }

        files.markReady()
        files.swapInOrUndo()
        // The data is restored from here on. What is left is only the old file.
        noting { files.settleReplaced() }
        return RestoreResult.DONE
    }

    /** Makes the file that will take the database's place. Returns why the copy is refused, or null. */
    private fun prepare(
        copy: Path,
        takenAt: LocalDateTime,
        access: ThisPc,
        now: Map<String, String>?
    ): RestoreResult? {
        if (!canBeReadAlone(copy)) return RestoreResult.COPY_DAMAGED
        val staging = files.staging
        files.beforeChange()
        // Only its bytes: a copy marked read-only must not make this one so.
        Files.newInputStream(copy).use { input ->
            Files.newOutputStream(staging, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use(input::transferTo)
        }
        when (checkDataFile(staging)) {
            DataFileState.WHOLE -> Unit
            DataFileState.NEWER -> return RestoreResult.COPY_NEWER
            DataFileState.DAMAGED, DataFileState.MISSING -> return RestoreResult.COPY_DAMAGED
        }
        if (!openReadOnly(staging).use(::isClinicData)) return RestoreResult.COPY_DAMAGED

        val hadClinicId = openReadOnly(staging).use(::settingsIn)?.containsKey(CLINIC_ID_KEY) ?: false
        val connections = DatabaseConnectionFactory(config.copy(databasePath = staging))
        files.beforeChange()
        DatabaseMigrator(connections).migrate()

        val clinicId = now?.get(CLINIC_ID_KEY)?.takeIf { !hadClinicId && CLINIC_ID.matches(it) }
        val thisPc = when (access) {
            // Values that can't be read can't be kept.
            ThisPc.KEEP -> now?.filterKeys(::isThisPcKey)
            ThisPc.FROM_COPY -> null
            ThisPc.CLEAR -> emptyMap()
        }
        files.beforeChange()
        connections.openConnection().use { changeSettings(it, takenAt, thisPc, clinicId) }

        files.beforeChange()
        val prepared = checkDataFile(staging)
        if (prepared != DataFileState.WHOLE || journalsOf(staging).any(::isThere)) {
            throw IOException("The prepared file is $prepared")
        }
        force(staging)
        return null
    }

    /**
     * Replaces what belongs to this PC with [thisPc], and the clinic's ID. Null leaves what is there. A password that
     * stays that of the copy is marked with [takenAt], in the data itself: so the clinic is told which password to use
     * also when the app is closed before the restore has ended.
     */
    private fun changeSettings(
        connection: Connection,
        takenAt: LocalDateTime,
        thisPc: Map<String, String>?,
        clinicId: String?
    ) {
        val present = settingsIn(connection).orEmpty()
        connection.autoCommit = false
        if (thisPc != null) {
            connection.prepareStatement("DELETE FROM app_settings WHERE key = ?").use { statement ->
                present.keys.filter(::isThisPcKey).forEach { key ->
                    statement.setString(1, key)
                    statement.executeUpdate()
                }
            }
        }
        val passwordOfCopy = takenAt.toString().takeIf { thisPc == null && PASSWORD_KEY in present }
        val added = thisPc.orEmpty() + listOfNotNull(
            clinicId?.let { CLINIC_ID_KEY to it },
            passwordOfCopy?.let { PASSWORD_OF_COPY_KEY to it }
        )
        connection.prepareStatement("INSERT OR REPLACE INTO app_settings (key, value) VALUES (?, ?)").use { statement ->
            added.forEach { (key, value) ->
                statement.setString(1, key)
                statement.setString(2, value)
                statement.executeUpdate()
            }
        }
        connection.commit()
    }

    /** The settings in the data in use. Null when there are none to read. */
    private fun settingsNow(dataState: DataFileState): Map<String, String>? = when (dataState) {
        DataFileState.MISSING -> null
        DataFileState.DAMAGED -> noting { openReadOnly(config.databasePath).use(::settingsIn) }
        DataFileState.WHOLE, DataFileState.NEWER -> openReadOnly(config.databasePath).use(::settingsIn)
    }

    /** Null in a database from before there were settings. */
    private fun settingsIn(connection: Connection): Map<String, String>? {
        if (!hasTables(connection, "app_settings")) return null
        return connection.createStatement().use { statement ->
            statement.executeQuery("SELECT key, value FROM app_settings").use { result ->
                // Damage can show as a missing value, and then nothing here can be trusted.
                buildMap { while (result.next()) put(checkNotNull(result.getString(1)), checkNotNull(result.getString(2))) }
            }
        }
    }

    /** [clinicWithRecords] is the ID of the clinic, or null without records. [isEmpty] is only true when that is sure. */
    private class InUse(val clinicWithRecords: String?, val isEmpty: Boolean)

    private fun dataInUse(): InUse = openReadOnly(config.databasePath).use { connection ->
        // Every other record belongs to an owner.
        if (count(connection, "owners") > 0) {
            InUse(settingsIn(connection)?.get(CLINIC_ID_KEY), isEmpty = false)
        } else {
            // Damage can hide the records.
            InUse(null, count(connection, "pets") == 0 && integrityState(connection) == DataFileState.WHOLE)
        }
    }

    private class Contents(val owners: Int, val pets: Int, val hasPassword: Boolean, val digest: String) {
        val hasRecords: Boolean get() = owners > 0 || pets > 0
    }

    /** Null when [file] isn't a whole copy or can't be read. */
    private fun read(file: Path): Contents? = noting { contentsOf(file) }

    /** Null when [file] isn't a whole copy. One from a newer version counts if it is whole. */
    private fun contentsOf(file: Path): Contents? {
        if (!canBeReadAlone(file)) return null
        val found = checkDataFile(file)
        if (found == DataFileState.MISSING || found == DataFileState.DAMAGED) return null
        return openReadOnly(file).use { connection ->
            // checkDataFile doesn't look through data from a newer version.
            val isWhole = found == DataFileState.WHOLE || integrityState(connection) == DataFileState.WHOLE
            if (!isWhole || !isClinicData(connection)) return null
            val hasPassword = PASSWORD_KEY in settingsIn(connection).orEmpty()
            Contents(count(connection, "owners"), count(connection, "pets"), hasPassword, digest(file))
        }
    }

    /**
     * False when SQLite would write beside [file] to read it: when a change in it isn't finished, or
     * when it keeps changes in a second file. The app's copies are never like that.
     */
    private fun canBeReadAlone(file: Path): Boolean {
        if (journalsOf(file).any { isThere(it) && Files.size(it) > 0 }) return false
        val header = Files.newInputStream(file).use { it.readNBytes(READ_VERSION_OFFSET + 1) }
        return header.size <= READ_VERSION_OFFSET || header[READ_VERSION_OFFSET] != WITH_SECOND_FILE
    }

    private fun isClinicData(connection: Connection) = hasTables(connection, "schema_migrations", "owners", "pets")

    private fun hasTables(connection: Connection, vararg names: String): Boolean {
        val present = connection.createStatement().use { statement ->
            statement.executeQuery("SELECT name FROM sqlite_master WHERE type = 'table'").use { result ->
                buildSet { while (result.next()) add(result.getString(1)) }
            }
        }
        return present.containsAll(names.toList())
    }

    private fun count(connection: Connection, table: String): Int =
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT COUNT(*) FROM $table").use { result ->
                result.next()
                result.getInt(1)
            }
        }

    private fun digest(file: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        DigestInputStream(Files.newInputStream(file), digest).use { it.transferTo(OutputStream.nullOutputStream()) }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun placeFolder(): Path? = quietly { state.load().place?.let(Path::of) }

    /** A folder that can't be read doesn't hide the copies in the others. */
    private fun filesIn(folder: Path): List<CopyFile> = noting { copiesIn(folder) }.orEmpty()

    private fun isIn(folder: Path, file: Path): Boolean =
        quietly { Files.isSameFile(folder, file.toAbsolutePath().parent) } ?: false

    /** Null when it failed, which is noted. */
    private inline fun <T> noting(action: () -> T): T? = try {
        action()
    } catch (error: Exception) {
        log?.note(error, "restore")
        null
    }

    /** Null when it failed, for what is expected to fail with damaged data or a folder that is gone. */
    private inline fun <T> quietly(action: () -> T): T? = try {
        action()
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val CLINIC_ID_KEY = "clinic_id"

        /** Where a SQLite file says how it is read. */
        const val READ_VERSION_OFFSET = 19
        const val WITH_SECOND_FILE: Byte = 2
    }
}
