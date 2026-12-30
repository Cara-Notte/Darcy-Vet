package darcy.veterinary.infrastructure.backup

import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.NotDirectoryException
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/** A finished copy. [clinicId] is null for one made before an update. */
data class CopyFile(val path: Path, val clinicId: String?, val takenAt: LocalDateTime)

/**
 * The copies in [directory], newest first. Only names the app makes, and never an unfinished one.
 * Empty when the folder is gone; throws when it is there but can't be read.
 */
fun copiesIn(directory: Path): List<CopyFile> {
    val paths = try {
        Files.newDirectoryStream(directory).use { it.toList() }
    } catch (_: NoSuchFileException) {
        return emptyList()
    } catch (_: NotDirectoryException) {
        return emptyList()
    }
    return paths
        .mapNotNull { path -> numberedCopy(path) }
        // A cloud program's file can look special to Java, so only folders are ruled out.
        .filterNot { (copy, _) -> Files.isDirectory(copy.path) }
        .sortedWith(compareByDescending<Pair<CopyFile, Int>> { (copy, _) -> copy.takenAt }.thenByDescending { (_, number) -> number })
        .map { (copy, _) -> copy }
}

/** The name of a copy. The second one of the same second has [number] 2, and so on. */
internal fun copyName(clinicId: String, takenAt: LocalDateTime, number: Int): String =
    "darcy-vet-$clinicId-${takenAt.format(TIME)}" + (if (number == 1) "" else "-$number") + ".db"

/** Where a copy is written until it is known to be whole. */
internal fun unfinished(copy: Path): Path = copy.resolveSibling("${copy.fileName}$UNFINISHED")

/** What a copy that was cut off, for example by a power cut, left behind: the file or SQLite's journal of it. */
internal fun isUnfinishedCopy(path: Path): Boolean {
    val name = path.fileName.toString().removeSuffix("-journal")
    return name.endsWith(UNFINISHED) &&
        numberedCopy(path.resolveSibling(name.removeSuffix(UNFINISHED)))?.first?.clinicId != null
}

/** What the name of [path] says, or null when it isn't one the app gives a finished copy. */
internal fun copyNamed(path: Path): CopyFile? = numberedCopy(path)?.first

private fun numberedCopy(path: Path): Pair<CopyFile, Int>? {
    val match = COPY_NAME.matchEntire(path.fileName.toString()) ?: return null
    val (clinicId, time, number) = match.destructured
    val takenAt = try {
        LocalDateTime.parse(time, TIME)
    } catch (_: DateTimeException) {
        return null
    }
    return CopyFile(path, clinicId.ifEmpty { null }, takenAt) to (number.ifEmpty { "1" }.toIntOrNull() ?: return null)
}

/** [INSIDE_DATA] is refused. */
enum class PlaceWarning { SAME_DRIVE, INSIDE_DATA }

/** What is wrong with keeping the second copy in [folder]. [environment] holds where OneDrive is. */
fun placeWarning(folder: Path, dataDirectory: Path, environment: Map<String, String>): PlaceWarning? {
    val picked = realPath(folder)
    val data = realPath(dataDirectory)
    return when {
        // The copies would go in the Darcy Vet folder inside, which can be where the data is.
        picked.startsWith(data) || realPath(folder.resolve(PLACE_FOLDER)).startsWith(data) -> PlaceWarning.INSIDE_DATA
        picked.root != data.root || isInCloud(picked, environment) -> null
        else -> PlaceWarning.SAME_DRIVE
    }
}

private fun isInCloud(folder: Path, environment: Map<String, String>): Boolean {
    val inOneDrive = environment.any { (name, value) ->
        name.startsWith("OneDrive", ignoreCase = true) && value.isNotBlank() &&
            runCatching { folder.startsWith(realPath(Path.of(value))) }.getOrDefault(false)
    }
    return inOneDrive || folder.any { it.toString().startsWith("Google Drive", ignoreCase = true) }
}

/** Follows links, so the same folder is recognised by any of its names. */
private fun realPath(path: Path): Path =
    runCatching { path.toRealPath() }.getOrElse { path.toAbsolutePath().normalize() }

/** Throws when it can't be told, unlike [Files.exists]. */
internal fun isThere(path: Path): Boolean = try {
    Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
    true
} catch (_: NoSuchFileException) {
    false
}

/** Returns once what was written to [file] is really on the disk. */
internal fun force(file: Path) = FileChannel.open(file, StandardOpenOption.WRITE).use { it.force(true) }

/** Puts a new name on the disk too, so the file still has it after a power cut. */
internal fun forceName(file: Path) {
    force(file)
    // Windows doesn't let Java open a folder. Elsewhere the name is stored there.
    runCatching { FileChannel.open(file.parent, StandardOpenOption.READ).use { it.force(true) } }
}

/** The folder the app makes in the one the clinic picks. */
internal const val PLACE_FOLDER = "Darcy Vet"

/** What a clinic's ID looks like. */
internal val CLINIC_ID = Regex("[0-9a-f]{16}")

private const val UNFINISHED = ".part"
private val COPY_NAME = Regex("""darcy-vet-(?:([0-9a-f]{16})-)?(\d{8}-\d{6})(?:-(\d+))?\.db""")

// Strict, so that 30 February is no date instead of the 28th.
private val TIME = DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss").withResolverStyle(ResolverStyle.STRICT)
