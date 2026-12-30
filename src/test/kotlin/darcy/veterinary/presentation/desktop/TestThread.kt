package darcy.veterinary.presentation.desktop

import java.awt.EventQueue
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable

/**
 * Keeps what Compose schedules until the test calls [catchUp], which it does before each picture. So all of it happens
 * on the test's own thread, as the app does all of it on one. Without it, Compose also recomposes on the AWT thread
 * while the test draws, which now and then breaks it.
 *
 * A `delay()` in the app counts in real time, and goes on with the first picture after it is over.
 */
class TestThread : CoroutineDispatcher() {
    private val waiting = ConcurrentLinkedQueue<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        waiting += block
    }

    fun catchUp() {
        // A change of state is passed on by the AWT thread as well. When that has taken one and not told the page yet,
        // the picture would be without it, such as a focus ring.
        if (!EventQueue.isDispatchThread()) EventQueue.invokeAndWait {}
        while (true) (waiting.poll() ?: return).run()
    }
}
