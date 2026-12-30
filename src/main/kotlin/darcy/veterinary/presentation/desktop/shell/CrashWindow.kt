package darcy.veterinary.presentation.desktop.shell

import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.infrastructure.diagnostics.ProblemReport
import darcy.veterinary.presentation.desktop.DesktopSession
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.backup.label
import darcy.veterinary.presentation.desktop.settings.openFolder
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.stringsFor
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.FlowLayout
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Insets
import java.awt.RenderingHints
import java.awt.Window
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.InputStream
import java.nio.file.Path
import javax.imageio.ImageIO
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.JTextArea
import javax.swing.SwingUtilities
import javax.swing.WindowConstants
import javax.swing.border.AbstractBorder
import javax.swing.plaf.basic.BasicButtonUI
import kotlin.concurrent.thread
import kotlin.coroutines.cancellation.CancellationException
import kotlin.system.exitProcess

/** What the crash window says. Fixed words only, so nothing of the clinic can show in it. */
data class CrashText(
    val title: String,
    val lines: List<String>,
    val saveReport: String,
    val savingReport: String,
    val reportSaved: String,
    val reportFailed: String,
    val openFolder: String,
    val openFolderFailed: String,
    val close: String
)

fun crashText(languages: List<Strings>): CrashText = CrashText(
    title = languages.label { crashTitle },
    lines = languages.map { it.crashBody },
    saveReport = languages.label { saveReport },
    savingReport = languages.label { savingReport },
    reportSaved = languages.joinToString("\n") { it.reportSaved },
    reportFailed = languages.joinToString("\n") { it.reportFailed },
    openFolder = languages.label { openFolder },
    openFolderFailed = languages.joinToString("\n") { it.openFolderFailed },
    close = languages.label { close }
)

/**
 * For an error the window can't go on after. Notes it and has [show] tell the user, once for each [session]: a page
 * that can't be drawn fails again with every picture. Without a session there is no window yet to do that. When even
 * telling fails, [end] is called: nothing would be told later, and the window would never lock again.
 */
fun handleCrash(
    error: Throwable,
    session: DesktopSession?,
    end: () -> Unit = ::endProgram,
    show: (CrashText) -> Unit
) {
    if (error is CancellationException) return
    Errors.note(error, "crash")
    if (session != null && !session.crash()) return
    try {
        // The language is part of what may be broken.
        val language = runCatching { session?.language }.getOrNull()
        show(crashText(if (language == null) BOTH else listOf(stringsFor(language))))
    } catch (another: Throwable) {
        Errors.note(another, "crash")
        end()
    }
}

/**
 * For an error that nothing caught. On the thread that draws the window, or in [main], the app can't go on. Any other
 * thread does work on the side, and what waits for it says so itself.
 */
fun handleUncaught(
    error: Throwable,
    session: DesktopSession?,
    main: Thread,
    show: (CrashText) -> Unit
) {
    if (EventQueue.isDispatchThread() || Thread.currentThread() === main) {
        handleCrash(error, session, show = show)
    } else {
        Errors.note(error, "background")
    }
}

/**
 * Plain Swing, as Compose may be what broke. Takes the place of every other window, because those may show records
 * that can't be locked any more. The program ends with it.
 */
fun showCrashWindow(text: CrashText, report: ProblemReport, windowTitle: String, dark: Boolean) = EventQueue.invokeLater {
    try {
        val frame = JFrame(windowTitle)
        frame.contentPane = CrashPanel(text, report, dark = dark, onClose = ::endProgram)
        frame.defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
        frame.addWindowListener(object : WindowAdapter() {
            override fun windowClosing(event: WindowEvent) = endProgram()
        })
        frame.isResizable = false
        frame.pack()
        frame.setLocationRelativeTo(null)
        frame.isVisible = true
        Window.getWindows().filter { it !== frame }.forEach { it.isVisible = false }
        frame.toFront()
    } catch (error: Throwable) {
        // Better no window than one that takes no clicks.
        Errors.note(error, "crash")
        endProgram()
    }
}

/**
 * Waits for nothing, also not for a copy that hangs. One that is cut off is made again at the next start, and a
 * restore is finished or dropped then.
 */
private fun endProgram() {
    try {
        thread(isDaemon = true) {
            Thread.sleep(END_MILLIS)
            Runtime.getRuntime().halt(1)
        }
    } finally {
        // Also without memory for one more thread.
        exitProcess(1)
    }
}

private const val END_MILLIS = 3_000L

internal class CrashPanel(
    private val text: CrashText,
    private val report: ProblemReport,
    private val open: (Path) -> Unit = ::openFolder,
    private val work: SlowWork = SlowWork(),
    dark: Boolean = false,
    loadTypeface: () -> Font? = ::crashTypeface,
    loadPicture: (dark: Boolean) -> BufferedImage? = ::crashPicture,
    onClose: () -> Unit
) : JPanel(BorderLayout(GAP, 0)) {
    private val colors = if (dark) DARK else LIGHT

    // Whatever broke may break these too, and memory may be short. The window then does without them.
    private val typeface: Font? = orNothing(loadTypeface)
    val picture: BufferedImage? = orNothing { loadPicture(dark) }

    val saveButton = button(text.saveReport, isMain = true, ::save)
    val closeButton = button(text.close, isMain = false, onClose)
    val folderButton = button(text.openFolder, isMain = false, ::openSaved).apply { isVisible = false }
    private val outcome = paragraph("", SIZE).apply { isVisible = false }
    private var saved: Path? = null

    /** What became of saving the report. */
    val outcomeText: String get() = outcome.text

    init {
        background = colors.background
        border = BorderFactory.createEmptyBorder(28, 32, 24, 32)
        val content = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
        }
        fun put(part: Component) {
            content.add(part)
            content.add(Box.createVerticalStrut(14))
        }
        put(paragraph(text.title, SIZE + 6, Font.BOLD))
        text.lines.forEach { put(paragraph(it, SIZE)) }
        put(outcome)
        put(row(folderButton))
        picture?.let {
            val top = JPanel(BorderLayout()).apply { isOpaque = false }
            top.add(Pixels(it), BorderLayout.NORTH)
            add(top, BorderLayout.WEST)
        }
        add(content, BorderLayout.CENTER)
        // Under the text and not under the picture.
        val answers = row(closeButton, saveButton)
        if (picture != null) answers.border = BorderFactory.createEmptyBorder(0, PICTURE + GAP, 0, 0)
        add(answers, BorderLayout.SOUTH)
    }

    private fun save() {
        saveButton.isEnabled = false
        folderButton.isVisible = false
        tell(text.savingReport)
        work.run(report::save) { result ->
            saveButton.isEnabled = true
            result.onSuccess {
                saved = it
                folderButton.isVisible = true
                tell("${text.reportSaved}\n${it.fileName}")
            }.onFailure {
                Errors.note(it, "report")
                tell(text.reportFailed, isWarning = true)
            }
        }
    }

    private fun openSaved() {
        val folder = saved?.parent ?: return
        work.run({ open(folder) }) { result ->
            result.onFailure {
                Errors.note(it, "report")
                tell("${text.openFolderFailed}\n${saved?.fileName}", isWarning = true)
            }
        }
    }

    private fun tell(what: String, isWarning: Boolean = false) {
        outcome.text = what
        outcome.foreground = if (isWarning) colors.warning else colors.text
        outcome.isVisible = true
        outcome.wrap()
        fitWindow()
    }

    /** The window grows with what is said in it. */
    private fun fitWindow() {
        revalidate()
        repaint()
        SwingUtilities.getWindowAncestor(this)?.pack()
    }

    /** Gives a text the height it needs at the width of the window, which is always the same. */
    private fun JTextArea.wrap() = setSize(WIDTH_OF_TEXT, Short.MAX_VALUE.toInt())

    private fun row(vararg buttons: JButton) = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
        isOpaque = false
        alignmentX = LEFT_ALIGNMENT
        buttons.forEachIndexed { index, button ->
            if (index > 0) add(Box.createHorizontalStrut(12))
            add(button)
        }
    }

    private fun font(size: Int, style: Int): Font =
        typeface?.deriveFont(style, size.toFloat()) ?: Font(PLAIN_FONT, style, size)

    /** Text that wraps. */
    private fun paragraph(what: String, size: Int, style: Int = Font.PLAIN) = JTextArea(what).apply {
        font = font(size, style)
        foreground = colors.text
        isOpaque = false
        isEditable = false
        isFocusable = false
        lineWrap = true
        wrapStyleWord = true
        border = null
        alignmentX = LEFT_ALIGNMENT
        wrap()
    }

    private fun button(label: String, isMain: Boolean, onClick: () -> Unit) = JButton(label).apply {
        // Drawn the same whatever look the rest of the program has set.
        ui = BasicButtonUI()
        font = font(SIZE, Font.BOLD)
        foreground = if (isMain) colors.onNext else colors.text
        background = if (isMain) colors.next else colors.quiet
        border = FocusRing(colors.text)
        addActionListener { onClick() }
    }

    /** Room around a button's words, and a ring while it has the keyboard, which [BasicButtonUI] doesn't draw. */
    private class FocusRing(private val ring: Color) : AbstractBorder() {
        override fun getBorderInsets(component: Component) = Insets(12, 19, 12, 19)

        override fun getBorderInsets(component: Component, insets: Insets): Insets =
            insets.apply { set(12, 19, 12, 19) }

        override fun paintBorder(component: Component, graphics: Graphics, x: Int, y: Int, width: Int, height: Int) {
            if (!component.hasFocus()) return
            graphics.color = ring
            for (line in 2..4) graphics.drawRect(x + line, y + line, width - 2 * line - 1, height - 2 * line - 1)
        }
    }

    /** A square picture at a whole multiple of its size in real pixels, without smoothing. */
    private class Pixels(private val image: BufferedImage) : JComponent() {
        override fun getPreferredSize() = Dimension(PICTURE, PICTURE)

        override fun paintComponent(graphics: Graphics) {
            val real = graphics.create() as Graphics2D
            try {
                // Onto the screen's own pixels, as Windows' scaling needn't give a whole multiple.
                val scale = real.transform
                val times = (width * scale.scaleX / image.width).toInt().coerceAtLeast(1)
                real.transform = AffineTransform.getTranslateInstance(scale.translateX, scale.translateY)
                real.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
                )
                real.drawImage(image, 0, 0, image.width * times, image.height * times, null)
            } finally {
                real.dispose()
            }
        }
    }

    /** The app's colours, written out again, as its theme is part of Compose. */
    private class Colors(
        val background: Color,
        val text: Color,
        val quiet: Color,
        val warning: Color,
        val next: Color = Color(0xF59E0B),
        val onNext: Color = Color(0x101012)
    )

    private companion object {
        const val PLAIN_FONT = "Segoe UI"
        const val SIZE = 18
        const val WIDTH_OF_TEXT = 640
        const val PICTURE = 128
        const val GAP = 24
        val LIGHT = Colors(Color(0xFFFFFF), Color(0x101012), Color(0xECECEF), Color(0xB91C1C))
        val DARK = Colors(Color(0x101012), Color(0xF4F4F5), Color(0x26262A), Color(0xF87171))
    }
}

/** What [load] gives, or nothing when it fails in any way. */
private fun <T> orNothing(load: () -> T?): T? = try {
    load()
} catch (error: Throwable) {
    // Noting it must not be what stops the window.
    runCatching { Errors.note(error, "crash") }
    null
}

private fun resource(path: String): InputStream = checkNotNull(CrashPanel::class.java.getResourceAsStream(path))

/** Schibsted Grotesk, read by Swing itself. */
private fun crashTypeface(): Font =
    resource("/fonts/SchibstedGrotesk.ttf").use { Font.createFont(Font.TRUETYPE_FONT, it) }

private fun crashPicture(dark: Boolean): BufferedImage? =
    resource(if (dark) "/pomeranian-dark.png" else "/pomeranian-light.png").use(ImageIO::read)
