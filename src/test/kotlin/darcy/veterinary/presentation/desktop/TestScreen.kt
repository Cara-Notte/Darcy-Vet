package darcy.veterinary.presentation.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.presentation.desktop.components.ClickTimes
import darcy.veterinary.presentation.desktop.components.IsMainButton
import darcy.veterinary.presentation.desktop.components.LocalClickTimes
import darcy.veterinary.presentation.desktop.components.NamedStepsFilled
import darcy.veterinary.presentation.desktop.components.StepsFilled
import darcy.veterinary.presentation.desktop.pixel.IsPomeranian
import darcy.veterinary.presentation.desktop.theme.DarcyVetTheme
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.awt.Component
import java.io.File

/** A screen with a mouse and a keyboard whose clock only moves when the test says so. */
class TestScreen(
    private val width: Int,
    private val height: Int,
    density: Float = 1f,
    appearance: AppAppearance = AppAppearance.LIGHT,
    content: @Composable () -> Unit
) : AutoCloseable {
    private val times = ClickTimes()
    private val thread = TestThread()
    private val scene = ImageComposeScene(width, height, Density(density), thread) {
        CompositionLocalProvider(LocalClickTimes provides times) {
            DarcyVetTheme(appearance) { content() }
        }
    }
    private var frame = 0L
    private var clock = 10_000L

    init {
        settle()
    }

    /** Draws until everything has followed. This does not count as time passing for the mouse. */
    fun settle(frames: Int = 8, millis: Long = 100) = repeat(frames) { draw(millis).close() }

    private fun draw(millis: Long = 100): Image {
        frame += millis * 1_000_000L
        thread.catchUp()
        return scene.render(frame)
    }

    fun pass(millis: Long) {
        clock += millis
    }

    fun click(at: Offset, draw: Boolean = true) {
        scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = clock)
        scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = clock, button = PointerButton.Primary)
        pass(60)
        scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = clock, button = PointerButton.Primary)
        if (draw) settle()
    }

    /** The two halves of a click, for what happens between them. Nothing is drawn. */
    fun mouseDown(at: Offset) {
        pass(600)
        scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = clock)
        scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = clock, button = PointerButton.Primary)
    }

    fun mouseUp(at: Offset) {
        pass(60)
        scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = clock, button = PointerButton.Primary)
        settle()
    }

    /** Leaves the mouse over [at] for longer than a tooltip takes, which follows the real time. */
    fun rest(at: Offset) {
        scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = clock)
        settle()
        Thread.sleep(700)
        settle()
    }

    /** Opens the menu of a text box. */
    fun rightClick(at: Offset) {
        pass(600)
        scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = clock)
        scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = clock, button = PointerButton.Secondary)
        pass(60)
        scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = clock, button = PointerButton.Secondary)
        settle()
    }

    /** Turns the wheel down over the page. */
    fun scrollDown(ticks: Float = 100f, at: Offset = Offset(700f, 400f)) {
        scene.sendPointerEvent(PointerEventType.Scroll, at, scrollDelta = Offset(0f, ticks))
        settle()
    }

    /** Two clicks 150 ms apart. Without [draw], the second comes before the first has changed the picture. */
    fun doubleClick(at: Offset, draw: Boolean = true) {
        click(at, draw)
        pass(150)
        click(at)
    }

    @OptIn(InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
    fun press(key: Key, draw: Boolean = true) {
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
        if (draw) settle()
    }

    /** [key] together with Ctrl. */
    @OptIn(InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
    fun pressCtrl(key: Key, draw: Boolean = true) {
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, isCtrlPressed = true))
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp, isCtrlPressed = true))
        if (draw) settle()
    }

    /** Holds [key] down, as Windows reports it: pressed again and again, and let go once. */
    @OptIn(InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
    fun hold(key: Key, times: Int = 10) {
        repeat(times) {
            scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
            settle()
        }
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
        settle()
    }

    /** Types into whatever has the keyboard focus. Without [draw], the next key comes before the picture changes. */
    @OptIn(InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
    fun type(text: String, draw: Boolean = true) {
        for (character in text) {
            // What the desktop sends for a typed character, which is what a text box listens for.
            val typed = java.awt.event.KeyEvent(
                object : Component() {}, java.awt.event.KeyEvent.KEY_TYPED, 0L, 0,
                java.awt.event.KeyEvent.VK_UNDEFINED, character
            )
            scene.sendKeyEvent(
                KeyEvent(Key.Unknown, KeyEventType.Unknown, codePoint = character.code, nativeEvent = typed)
            )
        }
        if (draw) settle()
    }

    @OptIn(InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun nodes(merged: Boolean) =
        scene.semanticsOwners.toList().reversed().flatMap { it.getAllSemanticsNodes(mergingEnabled = merged) }

    private fun SemanticsNode.texts(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    /** Every text on screen, also what is scrolled out of view. */
    fun texts(): List<String> = nodes(merged = false).flatMap { it.texts() }

    /**
     * Everything a screen reader is given: texts, what is in the boxes, and what boxes and buttons are called.
     * Unlike [texts] it leaves out what is hidden from it, such as a locked page.
     */
    @OptIn(InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
    fun readable(): List<String> = nodes(merged = true).flatMap { node ->
        node.config.filter { it.value != null && it.key != SemanticsProperties.TestTag }.flatMap { (_, value) ->
            when (value) {
                is String -> listOf(value)
                is CharSequence -> listOf(value.toString())
                is List<*> -> value.map { it.toString() }
                else -> emptyList()
            }
        }
    }

    /** How many blocks are filled of each visit's progress on screen, from the top down. */
    fun filledSteps(): List<Int> = nodes(merged = false).filter { StepsFilled in it.config }
        .sortedBy { it.boundsInWindow.top }.map { it.config[StepsFilled] }

    /** Where each Pomeranian on screen is. One that is locked away is not. */
    fun pomeranians(): List<Rect> = nodes(merged = true).filter { IsPomeranian in it.config }.map { it.boundsInWindow }

    /** Where the row of named blocks is, and which of them are filled. Null when there is none. */
    fun namedBlocks(): Pair<List<Boolean>, Rect>? =
        nodes(merged = false).firstOrNull { NamedStepsFilled in it.config }?.let { it.config[NamedStepsFilled] to it.boundsInWindow }

    /** Where the box or button that is described as [description] is. */
    fun bounds(description: String): Rect = nodes(merged = true).first {
        description in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }.boundsInWindow

    /** What is in the box called [label]. */
    fun box(label: String): String? = nodes(merged = false)
        .firstOrNull { label in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
        ?.config?.getOrNull(SemanticsProperties.EditableText)?.text

    /** Whether the box called [label] has the keyboard. */
    fun hasFocus(label: String): Boolean = nodes(merged = false).any {
        label in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() &&
            it.config.getOrNull(SemanticsProperties.Focused) == true
    }

    /** What has the keyboard: its texts, or what it is called, and where it is. Null when nothing has. */
    fun focused(): Pair<List<String>, Rect>? = nodes(merged = true)
        .firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }
        ?.let { it.texts() + it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() to it.boundsInWindow }

    /** How much of what has the keyboard is in view, from 0 to 1. Null when nothing has it. */
    fun focusedPart(): Float? = nodes(merged = true)
        .firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }
        ?.let { it.boundsInWindow.height * it.boundsInWindow.width / (it.size.height * it.size.width) }

    /**
     * The picture as it is now and over the next second, as the cursor in a box blinks. Each as a number.
     * The cursor follows the real time, so this waits for it.
     */
    fun pictures(): Set<Int> = List(12) {
        Thread.sleep(100)
        draw().use { image -> Bitmap.makeFromImage(image).use { it.readPixels()!!.contentHashCode() } }
    }.toSet()

    /** What is drawn now, pixel by pixel. */
    fun picture(): PixelMap = draw().use { it.toComposeImageBitmap().toPixelMap() }

    /** Writes what is drawn now to build/screens/<name>.png, for a person to look at. */
    fun save(name: String) = save(File("build/screens/$name.png"))

    fun save(file: File) {
        val png = draw().use { checkNotNull(it.encodeToData(EncodedImageFormat.PNG)).bytes }
        file.apply { absoluteFile.parentFile.mkdirs() }.writeBytes(png)
    }

    /**
     * The texts that lose letters without an ellipsis to say so. What is typed in a box is left out, as a box is
     * scrolled, and so is what is only scrolled out of view.
     */
    fun tornTexts(): List<String> = nodes(merged = false)
        .filter { it.config.getOrNull(SemanticsProperties.EditableText) == null && !it.boundsInWindow.isEmpty }
        .flatMap { it.layouts() }
        .filter { it.layoutInput.overflow != TextOverflow.Ellipsis && it.losesLetters() }
        .map { it.layoutInput.text.text }

    /**
     * The texts of which a part, or all, is out of what it stands in or out of the window, or that got no room at all.
     * What a list scrolls up or down is left out, as it can be brought back.
     */
    fun hiddenTexts(): List<String> = nodes(merged = false)
        .filter { it.layoutInfo.isPlaced && it.config.getOrNull(SemanticsProperties.EditableText) == null }
        .filter { node -> node.texts().any(String::isNotBlank) }
        .filter { node ->
            val seen = node.boundsInWindow
            val scrolls = generateSequence(node.parent) { it.parent }
                .any { SemanticsProperties.VerticalScrollAxisRange in it.config }
            // Scrolled wholly away, it has no bounds at all.
            if (scrolls && node.size.height > 0 && node.size.width > 0 && seen.isEmpty) return@filter false
            node.size.height == 0 || seen.width < node.size.width - 1 || !scrolls && seen.height < node.size.height - 1
        }
        .map { it.texts().joinToString() }

    /** By more than a pixel, as the sizes are rounded. hasVisualOverflow already says so for less. */
    private fun TextLayoutResult.losesLetters() = multiParagraph.didExceedMaxLines ||
        multiParagraph.height > size.height + 1 ||
        (0 until lineCount).any { getLineRight(it) - getLineLeft(it) > size.width + 1 }

    /** The texts drawn over each other, two by two, within one window. */
    @OptIn(InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
    fun textsOverEachOther(): List<String> = scene.semanticsOwners.flatMap { owner ->
        val texts = owner.getAllSemanticsNodes(mergingEnabled = false)
            // What is locked away is still there, but has no place on the page.
            .filter { it.layoutInfo.isPlaced && it.children.isEmpty() && it.texts().any(String::isNotBlank) && !it.boundsInWindow.isEmpty }
        texts.flatMapIndexed { index, one ->
            texts.drop(index + 1)
                // A pixel of touching is rounding.
                .filter { one.boundsInWindow.deflate(1f).overlaps(it.boundsInWindow.deflate(1f)) }
                .map { "${one.texts()} over ${it.texts()}" }
        }
    }

    /** The middle of each [text] on screen, from the top down. */
    fun places(text: String): List<Offset> = nodes(merged = false)
        .filter { text in it.texts() }
        .map { it.boundsInWindow.center }
        .sortedBy { it.y }

    /** Where each [text] is on screen, as far as it is in view. */
    fun textBounds(text: String): List<Rect> =
        nodes(merged = false).filter { text in it.texts() }.map { it.boundsInWindow }.filterNot { it.isEmpty }

    /** Whether each [text] is on screen from top to bottom: not scrolled away, and not cut by the window. */
    fun whole(text: String): List<Boolean> = nodes(merged = false).filter { text in it.texts() }.map {
        it.boundsInWindow.height >= it.size.height && it.boundsInWindow.width >= it.size.width &&
            it.positionInWindow.y + it.size.height <= height && it.positionInWindow.x + it.size.width <= width
    }

    /** Whether each button that says [label] can be pressed. */
    fun enabled(label: String): List<Boolean> = nodes(merged = true)
        .filter { it.config.getOrNull(SemanticsActions.OnClick) != null && label in it.texts() }
        .map { SemanticsProperties.Disabled !in it.config }

    /** Clicks the button that says [label], in the topmost window first. It must be in view. */
    fun click(label: String) {
        val button = nodes(merged = true).first {
            it.config.getOrNull(SemanticsActions.OnClick) != null && label in it.texts()
        }
        pass(600)
        click(button.boundsInWindow.center)
    }

    /** The middle of the button or box that is described as [description], such as a "+" beside a service. */
    fun buttonDescribed(description: String): Offset = nodes(merged = true).first {
        description in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }.boundsInWindow.center

    private fun SemanticsNode.layouts(): List<TextLayoutResult> = mutableListOf<TextLayoutResult>().also {
        config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it)
    }

    /** The texts as they are drawn, which for a [darcy.veterinary.presentation.desktop.components.ShortAlert] can be less than is read out. */
    fun drawnTexts(): List<String> =
        nodes(merged = false).flatMap { it.layouts() }.map { it.layoutInput.text.text }

    /** How many lines the last [text] on the page takes. */
    fun lines(text: String): Int = nodes(merged = false).last { text in it.texts() }.layouts().single().lineCount

    /** Whether the line that says [text] is cut with an ellipsis. */
    fun isEllipsized(text: String): Boolean = nodes(merged = false).first { text in it.texts() }.let { node ->
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        // Not isLineEllipsized, which the desktop answers with false for a line that ends in one.
        layouts.single().let { it.layoutInput.overflow == TextOverflow.Ellipsis && it.hasVisualOverflow }
    }

    /**
     * The middle of the lowest main button that is in view and can be pressed, in the topmost window, such as a
     * dialog. Fails when that window has none.
     */
    @OptIn(InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
    fun mainButton(): Offset = checkNotNull(
        scene.semanticsOwners.last().getAllSemanticsNodes(mergingEnabled = true)
            .filter { IsMainButton in it.config && SemanticsProperties.Disabled !in it.config }
            .map { it.boundsInWindow }.filterNot { it.isEmpty }.maxByOrNull { it.bottom }
    ) { "The topmost window has no main button that can be pressed" }.center

    override fun close() = scene.close()
}
