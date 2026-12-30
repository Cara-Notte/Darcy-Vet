package darcy.veterinary.presentation.desktop.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.asAwtTransferable
import darcy.veterinary.infrastructure.diagnostics.Errors
import java.awt.Toolkit
import java.awt.datatransfer.ClipboardOwner
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private typealias AwtClipboard = java.awt.datatransfer.Clipboard

/** The clipboard of Windows. A test sets its own. Compose's local is no use for that, as every dialog resets it. */
internal val LocalSystemClipboard: ProvidableCompositionLocal<() -> AwtClipboard> =
    staticCompositionLocalOf { { Toolkit.getDefaultToolkit().systemClipboard } }

/**
 * For everything text can be copied from. Windows lets one program at a time use the clipboard, and Java throws when
 * that is another one, such as a tool for remote help. Compose doesn't catch that, and the app would close over it.
 */
@Composable
internal fun WithCarefulClipboard(content: @Composable (CarefulClipboard) -> Unit) {
    val system = LocalSystemClipboard.current
    val scope = rememberCoroutineScope()
    val clipboard = remember(system) { CarefulClipboard(system, scope) }
    CompositionLocalProvider(LocalClipboard provides clipboard) { content(clipboard) }
}

/** While the clipboard can't be used, copying and pasting do nothing, and cutting leaves the text. Holds plain text only. */
@OptIn(ExperimentalComposeUiApi::class)
internal class CarefulClipboard(system: () -> AwtClipboard, private val scope: CoroutineScope) : Clipboard {
    private val careful = CarefulAwtClipboard(system)

    override val nativeClipboard: Any get() = careful

    /** Puts back what was just taken out of the box, and how long that was. */
    private var removed: Pair<Int, () -> Unit>? = null

    /**
     * The text of a box became shorter by [length]. Compose cuts by taking the text out and copying it right after,
     * so when that copying fails, [putBack] is called. Forgotten with the next picture, before anyone could copy.
     */
    fun removed(length: Int, putBack: () -> Unit) {
        val mine = length to putBack
        removed = mine
        scope.launch {
            withFrameNanos {}
            if (removed === mine) removed = null
        }
    }

    override suspend fun getClipEntry(): ClipEntry? = careful.text()?.let { ClipEntry(StringSelection(it)) }

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        val cut = removed
        removed = null
        val text = clipEntry?.asAwtTransferable?.let(::textIn).orEmpty()
        if (careful.put(StringSelection(text)) || cut == null || cut.first != text.length) return
        scope.launch {
            // Once the box was drawn without the text, or it would miss that the text came back.
            repeat(2) { withFrameNanos {} }
            cut.second()
        }
    }

    private fun textIn(transferable: Transferable): String? =
        transferable.takeIf { it.isDataFlavorSupported(DataFlavor.stringFlavor) }
            ?.getTransferData(DataFlavor.stringFlavor) as? String
}

/** Compose also asks this one itself, whether there is anything to paste when the right-click menu opens. */
private class CarefulAwtClipboard(private val system: () -> AwtClipboard) : AwtClipboard("careful") {
    fun put(contents: Transferable): Boolean = trying { system().setContents(contents, null) } != null

    fun text(): String? = trying {
        if (hasText()) system().getData(DataFlavor.stringFlavor) as? String else null
    }

    private fun hasText() = system().isDataFlavorAvailable(DataFlavor.stringFlavor)

    override fun setContents(contents: Transferable, owner: ClipboardOwner?) {
        put(contents)
    }

    override fun getContents(requestor: Any?): Transferable? = trying { system().getContents(requestor) }

    override fun getAvailableDataFlavors(): Array<DataFlavor> = trying { system().availableDataFlavors } ?: emptyArray()

    /** True when it can't be told, as the clipboard may be free again by the time "Tempel" is pressed. */
    override fun isDataFlavorAvailable(flavor: DataFlavor): Boolean =
        trying { system().isDataFlavorAvailable(flavor) } ?: true

    override fun getData(flavor: DataFlavor): Any? = trying { system().getData(flavor) }

    /** Null when it failed, which is noted. */
    private inline fun <T> trying(action: () -> T): T? = try {
        action()
    } catch (error: Exception) {
        Errors.note(error, "clipboard")
        null
    }
}
