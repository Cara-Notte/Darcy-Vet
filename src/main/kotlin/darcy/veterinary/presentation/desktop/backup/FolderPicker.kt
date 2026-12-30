package darcy.veterinary.presentation.desktop.backup

import java.awt.KeyboardFocusManager
import java.nio.file.Path
import javax.swing.JFileChooser
import javax.swing.UIManager

/** Lets the user pick something on the PC. Called on the UI thread. Null when nothing was picked. */
interface FolderPicker {
    fun pickFolder(title: String): Path?
    fun pickFile(title: String): Path?

    /** Closes the window if it is open, as when nothing was picked. For the UI thread, which goes on meanwhile. */
    fun close()
}

/**
 * Picks nothing when it was closed while the window was open, whatever [picker] still says. The app closes it when it
 * locks: the window stays usable over the locked page, and what a stranger picks there must not count.
 */
internal class PickerUntilClosed(private val picker: FolderPicker) : FolderPicker {
    private var isClosed = false

    override fun pickFolder(title: String): Path? = unlessClosed { picker.pickFolder(title) }

    override fun pickFile(title: String): Path? = unlessClosed { picker.pickFile(title) }

    private fun unlessClosed(pick: () -> Path?): Path? {
        isClosed = false
        return pick().takeUnless { isClosed }
    }

    override fun close() {
        isClosed = true
        picker.close()
    }
}

/** The window of Windows itself, over the app's. It keeps the app waiting until it is closed. */
class SwingFolderPicker : FolderPicker {
    private var open: JFileChooser? = null

    override fun pickFolder(title: String): Path? = pick(title, JFileChooser.DIRECTORIES_ONLY)

    override fun pickFile(title: String): Path? = pick(title, JFileChooser.FILES_ONLY)

    private fun pick(title: String, mode: Int): Path? {
        // Nothing else in the app is drawn by Swing. Without it the window only looks older.
        runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
        val chooser = JFileChooser()
        chooser.dialogTitle = title
        chooser.fileSelectionMode = mode
        val window = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
        open = chooser
        try {
            // The title is on the button too, because Java has no Indonesian name for it.
            if (chooser.showDialog(window, title) != JFileChooser.APPROVE_OPTION) return null
            return chooser.selectedFile?.toPath()
        } finally {
            open = null
        }
    }

    override fun close() {
        open?.cancelSelection()
    }
}
