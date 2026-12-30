package darcy.veterinary.presentation.desktop

import java.awt.EventQueue
import kotlin.concurrent.thread

/** A thread for each task, so that one that is stuck holds up nothing else. */
fun onNewThread(task: () -> Unit) {
    thread(isDaemon = true, name = "slow-work", block = task)
}

fun onUiThread(task: () -> Unit) = EventQueue.invokeLater(task)

/**
 * Work that would hold up the window, such as checking a password. What came of it is told on the
 * UI thread, so that the state of a view model is only ever changed there.
 */
class SlowWork(
    private val background: (() -> Unit) -> Unit = ::onNewThread,
    private val onUi: (() -> Unit) -> Unit = ::onUiThread
) {
    fun <T> run(work: () -> T, done: (Result<T>) -> Unit) = background {
        val result = runCatching(work)
        onUi { done(result) }
    }
}

/** Work of which only what was asked for last is wanted, such as a search as it is typed. */
class LatestOnly(private val work: SlowWork) {
    private var asked = 0

    /** [done] hears what came of [job], unless something was asked for or [drop]ped since. */
    fun <T> run(job: () -> T, done: (Result<T>) -> Unit) {
        val mine = ++asked
        work.run(job) { if (mine == asked) done(it) }
    }

    /** What is still out is not wanted any more. */
    fun drop() {
        asked++
    }
}

/** At once and on this thread, for a view model that is not given anything else. */
val AtOnce = SlowWork({ it() }, { it() })
