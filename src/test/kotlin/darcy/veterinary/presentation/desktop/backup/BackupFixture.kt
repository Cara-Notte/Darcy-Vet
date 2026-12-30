package darcy.veterinary.presentation.desktop.backup

import darcy.veterinary.application.SettableTime
import darcy.veterinary.infrastructure.backup.BackupService
import darcy.veterinary.infrastructure.backup.LocalStateStore
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.database.DatabaseMigrator
import darcy.veterinary.infrastructure.database.checkDataFile
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A thread that does nothing until the test says so. */
class HandRun : Executor {
    private val waiting = ArrayDeque<Runnable>()
    val size: Int get() = waiting.size

    override fun execute(task: Runnable) {
        waiting += task
    }

    fun next() = waiting.removeFirst().run()

    fun all() {
        while (waiting.isNotEmpty()) next()
    }
}

/** A clinic's data, with a folder that stands for the USB drive, and threads that the test runs by hand. */
class BackupFixture(private val tempDir: Path) {
    val config = DatabaseConfig(tempDir.resolve("data/darcy-vet.db"), tempDir.resolve("data/backups"))
    val onPc: Path get() = config.backupDirectory
    val usb: Path = Files.createDirectories(tempDir.resolve("usb"))
    val inPlace: Path get() = usb.resolve("Darcy Vet")
    val clock = SettableTime()
    val state = LocalStateStore(tempDir.resolve("data/local-state.json"))

    @Volatile
    private var gate: Gate? = null
    val service = BackupService(config, state, clock, null, checkCopy = { copy ->
        gate?.also { gate = null }?.pass()
        checkDataFile(copy)
    })
    val pcThread = HandRun()

    /** The one for the place in use. */
    var placeThread = HandRun()
        private set
    val choosingThread = HandRun()

    /** What waits for some time to pass, with how long. */
    val timers = mutableListOf<Pair<Long, () -> Unit>>()

    init {
        DatabaseMigrator(DatabaseConnectionFactory(config)).migrate()
    }

    /** Also what the next start of the app has. */
    fun runner() = BackupRunner(
        service, state, clock, pcThread, placeThread, onUi = { it() }, onChoosing = choosingThread,
        newPlaceThread = { HandRun().also { placeThread = it } }, later = { millis, task -> timers += millis to task }
    )

    /** Holds up a copy that is already written. */
    private class Gate {
        val reached = CountDownLatch(1)
        val open = CountDownLatch(1)

        fun pass() {
            reached.countDown()
            open.await(60, TimeUnit.SECONDS)
        }
    }

    /** Starts a task of [thread] and leaves it hanging in the middle of its copy. The answer lets it go on and end. */
    fun hang(thread: HandRun): () -> Unit {
        val gate = Gate().also { gate = it }
        val running = thread(isDaemon = true) { thread.next() }
        check(gate.reached.await(30, TimeUnit.SECONDS)) { "No copy was begun" }
        return {
            gate.open.countDown()
            running.join(30_000)
        }
    }

    fun runAll() {
        choosingThread.all()
        pcThread.all()
        placeThread.all()
    }

    fun ring(millis: Long) {
        val due = timers.filter { it.first == millis }
        timers.removeAll(due)
        due.forEach { it.second() }
    }

    fun folder(name: String): Path = Files.createDirectories(tempDir.resolve(name))

    fun passDays(days: Long) = clock.advance(Duration.ofDays(days))
    fun passMinutes(minutes: Long) = clock.advance(Duration.ofMinutes(minutes))

    fun unplug() = Files.move(usb, tempDir.resolve("unplugged"))
    fun plugIn() = Files.move(tempDir.resolve("unplugged"), usb)

    /** A file where the folder for copies should be. */
    fun breakPcFolder() {
        onPc.toFile().deleteRecursively()
        Files.writeString(onPc, "not a folder")
    }
}
