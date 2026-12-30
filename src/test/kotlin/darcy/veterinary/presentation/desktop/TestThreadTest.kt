package darcy.veterinary.presentation.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.components.StrongButton
import darcy.veterinary.presentation.desktop.theme.LightPalette
import java.awt.EventQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.delay

class TestThreadTest {
    /** Makes the AWT thread slow at passing on what has changed, after it took the change and before a page hears of it. */
    private fun withSlowAwt(millis: Long, test: () -> Unit) {
        val observer = Snapshot.registerApplyObserver { _, _ -> if (EventQueue.isDispatchThread()) Thread.sleep(millis) }
        try {
            test()
        } finally {
            observer.dispose()
        }
    }

    @Test
    fun `the focus ring is in the next picture, also when AWT is still passing it on`() = withSlowAwt(40) {
        repeat(20) {
            TestScreen(200, 90) { Box(Modifier.padding(20.dp)) { StrongButton("Datang", {}) } }.use { screen ->
                screen.press(Key.Tab)
                assertEquals(LightPalette.textPrimary, screen.picture()[17, 44], "screen $it")
            }
        }
    }

    @Test
    fun `a delay in the app goes on, on the test's own thread and only when it draws`() {
        val threads = mutableListOf<Thread>()
        TestScreen(200, 100) {
            var text by remember { mutableStateOf("before") }
            LaunchedEffect(Unit) {
                delay(2_000)
                threads += Thread.currentThread()
                text = "after"
            }
            Text(text)
        }.use { screen ->
            Thread.sleep(2_500)
            assertTrue(threads.isEmpty())
            assertEquals(listOf("before"), screen.texts())

            screen.settle()

            assertEquals(listOf(Thread.currentThread()), threads)
            assertEquals(listOf("after"), screen.texts())
        }
    }
}
