package darcy.veterinary.infrastructure.backup

import darcy.veterinary.infrastructure.database.DataFileState
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.checkDataFile
import darcy.veterinary.infrastructure.database.openReadOnly
import darcy.veterinary.infrastructure.diagnostics.Errors
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.sql.Connection
import java.time.Clock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Finishes or clears what an interrupted restore left. Runs before anything opens the database.
 * Throws when it can't finish. Every file is then still there, and the next start goes on.
 * True when it has put the copy in place of the data.
 */
fun finishPendingRestore(config: DatabaseConfig, clock: Clock): Boolean = RestoreFiles(config, clock).finish()

/**
 * The files of a restore, beside the database, and the renames that swap the data. At every moment
 * the names alone say how to go on:
 * - [staging]: still being prepared, worth nothing.
 * - [ready]: checked in full. Alone it means nothing yet: the database beside it may have newer work.
 * - [replaced]: the data from before. With [ready], the swap is under way.
 *
 * [beforeChange] runs before each rename and deletion. A test stops the app there.
 */
internal class RestoreFiles(
    private val config: DatabaseConfig,
    private val clock: Clock,
    val beforeChange: () -> Unit = {}
) {
    private val database = config.databasePath
    val staging: Path = beside("staging")
    private val ready = beside("ready")
    private val replaced = beside("replaced")

    /** For the start of the app. True when it has put [ready] in place of the data. */
    fun finish(): Boolean {
        attempt { finishKept() }
        val isUnderWay = isThere(ready) && (isThere(replaced) || isMissingOrEmpty(database))
        val isRestored = isUnderWay && finishSwap()
        if (!isUnderWay) putBack()
        // The data is in place. What can't be cleared now doesn't keep the clinic waiting.
        attempt { delete(ready) }
        attempt { removeStaging() }
        attempt { settleReplaced() }
        return isRestored
    }

    /** False when [ready] is of no use after all, and the old data is back. */
    private fun finishSwap(): Boolean {
        try {
            // It was whole when it got its name, but this can be long after.
            if (checkDataFile(ready) == DataFileState.WHOLE) {
                swapIn()
                return true
            }
            if (isThere(replaced) && !isMissingOrEmpty(database)) keepAside(database)
            putBack()
            return false
        } catch (error: Exception) {
            // The old data under its own name again: the next start then opens that.
            alsoTry(error) { putBack() }
            throw error
        }
    }

    /** Makes room for a new restore. Throws when an earlier one still has to be finished. */
    fun clearLeftovers() {
        if (isThere(replaced) && (isThere(ready) || isMissingOrEmpty(database))) {
            throw IOException("An earlier restore isn't finished")
        }
        delete(ready)
        removeStaging()
        settleReplaced()
    }

    fun removeStaging() = withJournals(staging).asReversed().forEach(::delete)

    /** [staging] must be whole and on the disk. */
    fun markReady() = move(staging, ready)

    /** Puts [ready] in the database's place. When that fails, the old data is put back and the restore is off. */
    fun swapInOrUndo() {
        try {
            swapIn()
        } catch (error: Exception) {
            // If the old data can't go back, [ready] stays, and the next start finishes the restore.
            alsoTry(error) {
                putBack()
                delete(ready)
            }
            throw error
        }
    }

    /** True for a file that a restore moves or deletes itself, so it can't be restored from. */
    fun isOwn(file: Path): Boolean =
        listOf(staging, ready, replaced).any { isThere(it) && Files.isSameFile(it, file) }

    /**
     * Deletes the data from before when it is surely no longer needed: a whole copy has the same
     * content, and what took its place is whole too. Otherwise it is kept under another name.
     */
    fun settleReplaced() {
        val files = withJournals(replaced)
        if (files.none(::isThere)) return
        // The journal goes first: the data without its journal could look whole but not be.
        if (isReplacedUnneeded()) files.asReversed().forEach(::delete) else keepAside(replaced)
    }

    private fun isReplacedUnneeded(): Boolean = try {
        isThere(replaced) && checkDataFile(database) == DataFileState.WHOLE && when (checkDataFile(replaced)) {
            DataFileState.MISSING -> true
            DataFileState.WHOLE -> copiesIn(config.backupDirectory).any { isWholeCopyOfReplaced(it.path) }
            DataFileState.DAMAGED, DataFileState.NEWER -> false
        }
    } catch (error: Exception) {
        // It is then kept, for good if this stays so.
        Errors.note(error, "restore")
        false
    }

    private fun isWholeCopyOfReplaced(copy: Path): Boolean = try {
        haveSameContent(copy, replaced) && checkDataFile(copy) == DataFileState.WHOLE
    } catch (error: Exception) {
        // This one can't be read, but another one may do.
        Errors.note(error, "restore")
        false
    }

    private fun swapIn() {
        if (!isThere(replaced)) {
            if (isThere(database)) move(database, replaced)
        } else if (isMissingOrEmpty(database)) {
            // A journal here can still be the replaced data's, so only the file goes.
            delete(database)
        } else {
            // Stopped after the data was moved, and something made a new file in its place since.
            keepAside(database)
        }
        // SQLite would apply a journal left here to the restored data. It belongs to the replaced one.
        journalsOf(database).zip(journalsOf(replaced)).forEach { (journal, target) ->
            // With one there already, this one belongs to no database, and SQLite would delete it too.
            if (isThere(target)) delete(journal) else if (isThere(journal)) move(journal, target)
        }
        move(ready, database)
    }

    /** Gives the data from before its name back when nothing took its place. */
    private fun putBack() {
        if (!isThere(replaced) || !isMissingOrEmpty(database)) return
        // The journals first: the data under its own name without its journal would be opened as it is.
        journalsOf(replaced).zip(journalsOf(database)).forEach { (journal, target) ->
            if (!isThere(journal)) return@forEach
            // It belongs to a database that is empty or gone, so there is nothing it could still undo.
            delete(target)
            move(journal, target)
        }
        delete(database)
        move(replaced, database)
    }

    /**
     * Moves [file] and its journals to a name nothing has yet. The journals go first and are marked
     * as [moving] until the database is there too. One that is still marked means a stop in between,
     * and the database then gets that name. Without the mark, someone deleted the kept database.
     */
    private fun keepAside(file: Path) {
        if (isMissingOrEmpty(file)) {
            // A journal alone can't be opened. SQLite would delete it.
            withJournals(file).asReversed().forEach(::delete)
            return
        }
        attempt { finishKept() }
        val target = halfKept() ?: freeName()
        journalsOf(file).zip(journalsOf(target)).forEach { (from, to) -> if (isThere(from)) move(from, moving(to)) }
        move(file, target)
        // Everything is kept by now. The next start tries again.
        attempt { finishKept() }
    }

    /** Takes the mark off the journals whose database is there. */
    private fun finishKept() {
        val names = namesBeside()
        markedJournals(names).filter { it.database in names }
            .forEach { move(moving(database.resolveSibling(it.name)), database.resolveSibling(it.name)) }
    }

    /** The name whose journal was moved already, but whose database wasn't. */
    private fun halfKept(): Path? {
        val names = namesBeside()
        return markedJournals(names).map { it.database }.filter { it !in names }.maxOrNull()?.let(database::resolveSibling)
    }

    /** The journal [name], without its mark, of the kept [database]. */
    private class KeptJournal(val name: String, val database: String)

    private fun markedJournals(names: Set<String>): List<KeptJournal> =
        names.mapNotNull { MARKED_JOURNAL.matchEntire(it) }.map { KeptJournal(it.groupValues[1], it.groupValues[2]) }

    /** What is in the data folder. Empty when there is no such folder yet. */
    private fun namesBeside(): Set<String> = try {
        Files.newDirectoryStream(database.toAbsolutePath().parent).use { paths -> paths.map { it.fileName.toString() }.toSet() }
    } catch (_: NoSuchFileException) {
        emptySet()
    }

    private fun moving(journal: Path): Path = journal.resolveSibling("${journal.fileName}$MOVING")

    private fun freeName(): Path {
        val time = LocalDateTime.now(clock).format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        return (1..MAX_KEPT_A_SECOND).asSequence()
            .map { "darcy-vet-damaged-$time" + (if (it == 1) "" else "-$it") + ".db" }
            .map(database::resolveSibling)
            .firstOrNull { withJournals(it).none(::isThere) }
            ?: throw FileAlreadyExistsException("Every number up to $MAX_KEPT_A_SECOND")
    }

    private fun isMissingOrEmpty(file: Path): Boolean = !isThere(file) || Files.size(file) == 0L

    /** Never replaces a file: it fails when [to] is there. */
    private fun move(from: Path, to: Path) {
        beforeChange()
        retryWhileInUse { Files.move(from, to) }
        // The rename is done, so a failure here must not look like it isn't.
        attempt { forceName(to) }
    }

    private fun delete(file: Path) {
        if (!isThere(file)) return
        beforeChange()
        retryWhileInUse { Files.deleteIfExists(file) }
    }

    /** A virus scanner can hold a new file for a moment, and Windows then refuses to rename it. */
    private fun retryWhileInUse(action: () -> Unit) {
        repeat(TRIES - 1) {
            try {
                return action()
            } catch (error: FileAlreadyExistsException) {
                throw error
            } catch (_: FileSystemException) {
                Thread.sleep(WAIT_MILLIS)
            }
        }
        action()
    }

    private fun attempt(action: () -> Unit) {
        try {
            action()
        } catch (error: Exception) {
            // Left as it is. The next start or restore tries again.
            Errors.note(error, "restore")
        }
    }

    /** For cleaning up after [error], which stays the one to report. */
    private fun alsoTry(error: Exception, action: () -> Unit) {
        try {
            action()
        } catch (another: Exception) {
            error.addSuppressed(another)
        }
    }

    private fun beside(name: String): Path = database.resolveSibling("${database.fileName}.$name")

    private fun withJournals(file: Path): List<Path> = listOf(file) + journalsOf(file)

    private companion object {
        const val MAX_KEPT_A_SECOND = 1000
        const val TRIES = 5
        const val WAIT_MILLIS = 100L
        const val MOVING = ".moving"
        val MARKED_JOURNAL = Regex("""((darcy-vet-damaged-\d{8}-\d{6}(?:-\d+)?\.db)-(?:journal|wal))\.moving""")
    }
}

/** Files that SQLite reads together with a database of this name, if they are there. */
internal fun journalsOf(file: Path): List<Path> =
    listOf("-journal", "-wal").map { file.resolveSibling("${file.fileName}$it") }

/** Compares every table row by row. The files themselves differ, because SQLite writes a copy in its own order. */
private fun haveSameContent(one: Path, other: Path): Boolean =
    openReadOnly(one).use { first ->
        openReadOnly(other).use { second ->
            val tables = "SELECT type, name, tbl_name, sql FROM sqlite_master ORDER BY type, name"
            haveSameRows(first, second, tables) && tableNames(first).all { name ->
                haveSameRows(first, second, "SELECT * FROM \"${name.replace("\"", "\"\"")}\" ORDER BY rowid")
            }
        }
    }

private fun haveSameRows(first: Connection, second: Connection, sql: String): Boolean =
    first.createStatement().use { firstStatement ->
        second.createStatement().use { secondStatement ->
            val rows = firstStatement.executeQuery(sql)
            val others = secondStatement.executeQuery(sql)
            val columns = 1..rows.metaData.columnCount
            while (rows.next()) {
                if (!others.next() || columns.any { rows.getString(it) != others.getString(it) }) return false
            }
            !others.next()
        }
    }

private fun tableNames(connection: Connection): List<String> =
    connection.createStatement().use { statement ->
        statement.executeQuery("SELECT name FROM sqlite_master WHERE type = 'table'").use { result ->
            buildList { while (result.next()) add(result.getString(1)) }
        }
    }
