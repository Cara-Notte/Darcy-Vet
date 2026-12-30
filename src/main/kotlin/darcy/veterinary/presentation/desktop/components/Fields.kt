package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.LocalContentColor
import androidx.compose.material.LocalTextStyle
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.material.TextFieldColors
import androidx.compose.material.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import darcy.veterinary.presentation.desktop.access.LocalLocked
import darcy.veterinary.presentation.desktop.pixel.PixelIcon
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import java.time.DateTimeException
import java.time.LocalDate
import kotlin.math.roundToInt

private const val MAX_SUGGESTIONS = 5

/** Leaves room for the focus ring. */
private val LabelGap = 6.dp

/** The eye of a password box and what is left between it and the text. */
private val EyeRoom = 56.dp

/**
 * A text box with its name written above it, and the problem, if any, written below.
 * With [typeOver], what is in it at first is selected, so that typing replaces it.
 */
@Composable
fun LabeledField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    error: String? = null,
    singleLine: Boolean = true,
    focus: FocusRequester? = null,
    typeOver: Boolean = false,
    onEnter: (() -> Unit)? = null
) {
    val requester = if (focus != null) Modifier.focusRequester(focus) else Modifier
    Column(verticalArrangement = Arrangement.spacedBy(LabelGap)) {
        FieldLabel(label)
        TextBox(
            label, value, onChange, isError = error != null, singleLine = singleLine,
            requester.fillMaxWidth().then(if (onEnter != null) Modifier.onEnterKey(onEnter) else Modifier), typeOver
        )
        error?.let { FieldError(it) }
    }
}

/** A box whose text is hidden until the eye in it is pressed. Enter does what the main button does. */
@Composable
fun PasswordField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    error: String?,
    focus: FocusRequester? = null,
    onEnter: () -> Unit = {}
) {
    val strings = LocalStrings.current
    val box = focus ?: remember { FocusRequester() }
    // Hidden again after locking, also where the page stays.
    var shown by remember(LocalLocked.current) { mutableStateOf(false) }
    // A box that was emptied with something wrong, as after a wrong password, is closed for the next try.
    val refused = error != null && value.isEmpty()
    LaunchedEffect(refused) { if (refused) shown = false }
    Column(verticalArrangement = Arrangement.spacedBy(LabelGap)) {
        FieldLabel(label)
        Box {
            TextBox(
                label, value, onChange, isError = error != null, singleLine = true,
                Modifier.focusRequester(box).fillMaxWidth().onEnterKey(onEnter), hidden = !shown,
                // Keeps the text clear of the eye.
                trailing = { Spacer(Modifier.width(EyeRoom)) }
            )
            // Over the box and not inside it, so that Enter on the eye is the eye's and not the box's.
            IconButton(
                if (shown) PixelIcon.EYE_OFF else PixelIcon.EYE,
                if (shown) strings.hidePassword else strings.showPassword,
                {
                    shown = !shown
                    // To go on typing at once.
                    box.requestFocus()
                },
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 4.dp).ignoreSecondClick { shown }
            )
        }
        error?.let { FieldError(it) }
    }
}

/**
 * Tells a new press of Enter from one that is held, which Windows reports as many presses. Shared, because a held key
 * can make another box appear.
 */
internal class EnterKey(private val nanos: () -> Long = System::nanoTime) {
    private var lastDown: Long? = null

    fun isNewPress(): Boolean {
        val now = nanos()
        val before = lastDown
        lastDown = now
        // Letting go is missed when no such box has the keyboard by then, so a held key also counts as let go
        // after longer than Windows ever waits between two reports.
        return before == null || now - before > LONGEST_REPEAT_NANOS
    }

    fun letGo() {
        lastDown = null
    }

    private companion object {
        private const val LONGEST_REPEAT_NANOS = 1_200_000_000L
    }
}

private val LocalEnterKey = staticCompositionLocalOf { EnterKey() }

@Composable
private fun Modifier.onEnterKey(action: () -> Unit): Modifier {
    val enter = LocalEnterKey.current
    return onPreviewKeyEvent { event ->
        if (event.key != Key.Enter && event.key != Key.NumPadEnter) {
            false
        } else {
            if (event.type == KeyEventType.KeyUp) enter.letGo()
            if (event.type == KeyEventType.KeyDown && enter.isNewPress()) action()
            true
        }
    }
}

@Composable
internal fun FieldLabel(text: String) {
    Text(text, color = DarcyTheme.colors.textSecondary, fontWeight = FontWeight.Medium)
}

/** Hears whether a field's own message is wholly on screen, so a screen need not say it again. */
internal val LocalFieldErrorSeen = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

@Composable
internal fun FieldError(text: String) {
    val seen = LocalFieldErrorSeen.current
    DisposableEffect(Unit) { onDispose { seen(false) } }
    Text(
        text,
        // What is scrolled out of view is cut from the bounds.
        Modifier.onGloballyPositioned { seen(it.boundsInWindow().height >= it.size.height) },
        color = DarcyTheme.colors.warning
    )
}

@Composable
internal fun TextBox(
    description: String,
    value: String,
    onChange: (String) -> Unit,
    isError: Boolean,
    singleLine: Boolean,
    modifier: Modifier,
    typeOver: Boolean = false,
    hidden: Boolean = false,
    /** For a box whose text is also set from outside: each new number puts the cursor at the end. */
    cursorToEnd: Int? = null,
    /** What stands at the right inside the box. Not with [typeOver] or [cursorToEnd]. */
    trailing: (@Composable () -> Unit)? = null
) = WithCarefulClipboard { clipboard ->
    // What the caller heard last, as several keys can come before the box is drawn again. After that it is what is
    // really in the box, as the caller can refuse a key. The same state throughout, as a cut may be put back later.
    var heard by remember { mutableStateOf(value) }
    if (heard != value) SideEffect { heard = value }
    PlainTextBox(
        description, value,
        { new ->
            val before = heard
            heard = new
            onChange(new)
            if (new.length < before.length) clipboard.removed(before.length - new.length) {
                // Nothing was typed since.
                if (heard == new) {
                    heard = before
                    onChange(before)
                }
            }
        },
        isError, singleLine, modifier, typeOver, hidden, cursorToEnd, trailing
    )
}

@Composable
private fun PlainTextBox(
    description: String,
    value: String,
    onChange: (String) -> Unit,
    isError: Boolean,
    singleLine: Boolean,
    modifier: Modifier,
    typeOver: Boolean,
    hidden: Boolean,
    cursorToEnd: Int?,
    trailing: (@Composable () -> Unit)?
) {
    val minLines = if (singleLine) 1 else 3
    val colors = DarcyTheme.colors
    val boxModifier = modifier.textBox(description).focusRing(typing = true)
        .frame(if (isError) colors.warning else colors.textPrimary, 3.dp)
    if (!typeOver && cursorToEnd == null) {
        OutlinedTextField(
            value, onChange, boxModifier, isError = isError, singleLine = singleLine, minLines = minLines,
            textStyle = LocalTextStyle.current, shape = ControlShape, colors = textBoxColors(), trailingIcon = trailing,
            visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None
        )
        return
    }

    // Only this kind of box can be told where its cursor is: to start with its text selected, or to go to the end.
    var typed by remember(cursorToEnd) {
        mutableStateOf(TextFieldValue(value, TextRange(if (typeOver) 0 else value.length, value.length)))
    }
    val shown = typed.copy(text = value)
    SideEffect { if (shown.selection != typed.selection || shown.composition != typed.composition) typed = shown }
    // What the caller heard last, as several keys can come before the box is drawn again.
    var heard by remember(value) { mutableStateOf(value) }
    // Compose drops an edit that gives what was last drawn, which may be a key that takes back the one before it.
    // An edit never has an empty composition, so with one drawn, none is like it.
    val drawn = if (cursorToEnd == null || shown.composition != null) shown
    else shown.copy(composition = TextRange(shown.selection.end))
    OutlinedTextField(
        drawn,
        {
            typed = it
            if (it.text != heard) {
                heard = it.text
                onChange(it.text)
            }
        },
        boxModifier,
        isError = isError, singleLine = singleLine, minLines = minLines,
        textStyle = LocalTextStyle.current, shape = ControlShape, colors = textBoxColors()
    )
}

/** Without Material's thin outline, as the box has a thick one. */
@Composable
private fun textBoxColors(): TextFieldColors {
    val colors = DarcyTheme.colors
    return TextFieldDefaults.outlinedTextFieldColors(
        textColor = colors.textPrimary,
        backgroundColor = colors.surfaceStrong,
        cursorColor = colors.textPrimary,
        errorCursorColor = colors.warning,
        focusedBorderColor = Color.Transparent,
        unfocusedBorderColor = Color.Transparent,
        errorBorderColor = Color.Transparent
    )
}

/** Names the box, and makes Tab move on: a text box would otherwise type a tab character. */
@Composable
private fun Modifier.textBox(description: String): Modifier {
    val focusManager = LocalFocusManager.current
    return semantics { contentDescription = description }
        .onPreviewKeyEvent { event ->
            if (event.key != Key.Tab || event.isCtrlPressed || event.isAltPressed) {
                false
            } else {
                if (event.type == KeyEventType.KeyDown) {
                    focusManager.moveFocus(if (event.isShiftPressed) FocusDirection.Previous else FocusDirection.Next)
                }
                true
            }
        }
}

/** Large buttons of which one is picked. The picked one is black, or white in dark mode, with a tick and bold text. */
@Composable
fun <T> ChoiceRow(options: List<T>, selected: T?, label: (T) -> String, onSelect: (T) -> Unit) {
    Choices(options, selected, label, onSelect, focusOn = null, focus = null)
}

/**
 * [ChoiceRow] that can also give keyboard focus to one of its options, through [focus], be locked,
 * through [enabled], or stand closer together, through [gap]. With [takesBack], for choices of which the picked one can
 * be picked again to have none, the second click of a double-click doesn't.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Choices(
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    focusOn: T?,
    focus: FocusRequester?,
    enabled: Boolean = true,
    gap: Dp = 12.dp,
    takesBack: Boolean = false,
    optionModifier: Modifier = Modifier,
    alignment: Alignment.Horizontal = Alignment.CenterHorizontally
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        options.forEach { option ->
            val requester = if (focus != null && option == focusOn) Modifier.focusRequester(focus) else Modifier
            // Each for itself, so that another one can be picked right after.
            val guard = if (takesBack) Modifier.ignoreSecondClick { option == selected } else Modifier
            Choice(
                label(option), option == selected, enabled, optionModifier.then(requester).then(guard), alignment
            ) { onSelect(option) }
        }
    }
}

/** One of a few to pick from. Its text is in the middle when it is made wider. */
@Composable
internal fun Choice(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    alignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    onSelect: () -> Unit
) {
    val colors = DarcyTheme.colors
    // A picked one that can't be changed keeps a block, as it still says what was picked.
    val fill = if (selected) (if (enabled) colors.strong else colors.textMuted) else colors.quiet
    val onFill = if (selected) (if (enabled) colors.onStrong else colors.background)
    else if (enabled) colors.textPrimary else colors.textMuted
    CompositionLocalProvider(LocalContentColor provides onFill) {
        Row(
            modifier = modifier
                .heightIn(min = ControlHeight)
                .block(fill, enabled || selected)
                .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, alignment),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChoiceMark(selected, onFill)
            Text(text, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
        }
    }
}

/** An empty box, or a tick. */
@Composable
private fun ChoiceMark(selected: Boolean, color: Color) {
    if (selected) Tick() else Spacer(Modifier.size(16.dp).frame(color, 2.dp))
}

/**
 * A free text box that offers [suggestions] in a list that floats over the page, so that nothing moves when it opens,
 * grows or closes. It opens once something is typed, or with the arrow down, and is worked from the box, which keeps
 * the keyboard: arrows, Enter, Esc and the mouse. Its lines are never where Tab stops. Nothing puts a suggestion in
 * the box but choosing it. A click beside the list closes it, and does what it would do without it.
 */
@Composable
fun SuggestField(
    label: String,
    value: String,
    suggestions: List<String>,
    onChange: (String) -> Unit
) {
    var inUse by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf(false) }
    // Scrolled off the page, the box takes its list with it.
    var inView by remember { mutableStateOf(true) }
    var width by remember { mutableIntStateOf(0) }
    // From the top of the label to the top of the box, which a list above the box leaves free.
    var labelRoom by remember { mutableIntStateOf(0) }
    // Which one the arrow keys are on. Nothing until they are used.
    var marked by remember { mutableStateOf<String?>(null) }
    var choices by remember { mutableIntStateOf(0) }
    val field = remember { FocusRequester() }
    val times = LocalClickTimes.current
    val matches = suggestions
        .filter { it.contains(value.trim(), ignoreCase = true) && !it.equals(value.trim(), ignoreCase = true) }
        .take(MAX_SUGGESTIONS)
    val open = inUse && inView && opened && !LocalLocked.current && matches.isNotEmpty()
    val current = marked.takeIf { open && it in matches }

    fun close() {
        opened = false
        marked = null
    }

    fun choose(suggestion: String) {
        field.requestFocus()
        onChange(suggestion)
        close()
        // To go on typing after it.
        choices++
    }

    Column(
        modifier = Modifier
            .onFocusChanged {
                inUse = it.hasFocus
                if (!it.hasFocus) close()
            }
            .onPreviewKeyEvent { event ->
                val isDown = event.type == KeyEventType.KeyDown
                val at = matches.indexOf(current)
                when (event.key) {
                    Key.DirectionDown -> {
                        if (matches.isEmpty()) return@onPreviewKeyEvent false
                        if (isDown) {
                            opened = true
                            marked = matches[(at + 1).coerceAtMost(matches.lastIndex)]
                        }
                        true
                    }
                    Key.DirectionUp -> {
                        if (current == null) return@onPreviewKeyEvent false
                        if (isDown) marked = matches.getOrNull(at - 1)
                        true
                    }
                    Key.Enter, Key.NumPadEnter -> {
                        if (current == null) return@onPreviewKeyEvent false
                        if (isDown) choose(current)
                        true
                    }
                    Key.Escape -> {
                        if (!open) return@onPreviewKeyEvent false
                        if (isDown) close()
                        true
                    }
                    else -> false
                }
            },
        verticalArrangement = Arrangement.spacedBy(LabelGap)
    ) {
        FieldLabel(label)
        Box(
            Modifier.onGloballyPositioned {
                width = it.size.width
                labelRoom = it.positionInParent().y.roundToInt()
                inView = it.boundsInWindow().height > 0
            }
        ) {
            TextBox(
                label, value,
                {
                    opened = true
                    marked = null
                    onChange(it)
                },
                isError = false, singleLine = true,
                // The mark is not where the keyboard is, so the box says it beside its own name.
                Modifier.fillMaxWidth().focusRequester(field).semantics {
                    if (current != null) set(SemanticsProperties.ContentDescription, listOf(label, current))
                },
                cursorToEnd = choices
            )
            if (open) {
                // Not focusable, so the box keeps the keyboard and a click beside the list reaches what it hits.
                Popup(BelowOrAbove(labelRoom), onDismissRequest = ::close, properties = PopupProperties(focusable = false)) {
                    Column(
                        Modifier.width(with(LocalDensity.current) { width.toDp() })
                            .ignoreSecondClick { Unit }
                            .background(DarcyTheme.colors.surfaceStrong)
                            .frame(DarcyTheme.colors.textPrimary, 3.dp)
                            .padding(3.dp)
                    ) {
                        matches.forEachIndexed { index, suggestion ->
                            if (index > 0) Spacer(Modifier.fillMaxWidth().height(1.dp).background(DarcyTheme.colors.border))
                            Suggestion(suggestion, suggestion == current) {
                                // The list goes away, so what is behind it must not get a second click.
                                times.closing = times.last
                                choose(suggestion)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Below the box, or above its label when there is no room there, and never outside the window. */
private data class BelowOrAbove(val labelRoom: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize
    ): IntOffset {
        val below = windowSize.height - anchorBounds.bottom
        val above = anchorBounds.top - labelRoom
        val under = popupContentSize.height <= below || below >= above
        val y = if (under) anchorBounds.bottom else above - popupContentSize.height
        return IntOffset(
            anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0))
        )
    }
}

/** One line of a list of suggestions. Only its colours say that the arrows are on it, and Tab passes it by. */
@Composable
private fun Suggestion(text: String, marked: Boolean, onClick: () -> Unit) {
    val colors = DarcyTheme.colors
    Box(
        Modifier.fillMaxWidth().heightIn(min = ControlHeight)
            .background(if (marked) colors.strong else colors.surfaceStrong)
            .focusProperties { canFocus = false }
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { selected = marked }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(text, color = if (marked) colors.onStrong else colors.textPrimary)
    }
}

/**
 * A birth date as day, month name and year, so nobody types a date in a computer format.
 * [month] is 1 to 12, or null when none is chosen.
 */
@Composable
fun BirthDateFields(
    day: String,
    month: Int?,
    year: String,
    onChange: (String, Int?, String) -> Unit,
    error: String?
) {
    val strings = LocalStrings.current
    var showingCalendar by remember { mutableStateOf(false) }
    var choosingMonth by remember { mutableStateOf(false) }
    val monthButton = remember { FocusRequester() }
    val firstChoice = remember { FocusRequester() }
    LaunchedEffect(choosingMonth) { if (choosingMonth) firstChoice.requestFocus() }

    fun choose(chosen: Int?) {
        monthButton.requestFocus()
        choosingMonth = false
        onChange(day, chosen, year)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldLabel(strings.birthDate)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            Column(verticalArrangement = Arrangement.spacedBy(LabelGap)) {
                FieldLabel(strings.dayLabel)
                TextBox(
                    strings.dayLabel, day, { onChange(digits(it, 2), month, year) },
                    isError = error != null, singleLine = true, Modifier.width(96.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(LabelGap)) {
                FieldLabel(strings.monthLabel)
                QuietButton(
                    text = month?.let { strings.monthNames.getOrNull(it - 1) } ?: strings.chooseMonth,
                    onClick = opensAndCloses {
                        showingCalendar = false
                        choosingMonth = !choosingMonth
                    },
                    modifier = Modifier.width(200.dp).heightIn(min = 56.dp).focusRequester(monthButton)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(LabelGap)) {
                FieldLabel(strings.yearLabel)
                TextBox(
                    strings.yearLabel, year, { onChange(day, month, digits(it, 4)) },
                    isError = error != null, singleLine = true, Modifier.width(120.dp)
                )
            }
        }
        if (choosingMonth) {
            Choices(
                options = (1..12).toList(),
                selected = month,
                label = { strings.monthNames[it - 1] },
                onSelect = ::choose,
                focusOn = month ?: 1,
                focus = firstChoice,
                optionModifier = Modifier.width(164.dp),
                alignment = Alignment.Start
            )
            if (month != null) QuietButton(strings.clearChoice, { choose(null) })
        }
        QuietButton(strings.calendar, opensAndCloses {
            choosingMonth = false
            showingCalendar = !showingCalendar
        })
        if (showingCalendar) {
            val today = LocalDate.now()
            CalendarPicker(
                selected = parseBirthDate(day, month, year),
                earliest = LocalDate.of(EARLIEST_BIRTH_YEAR, 1, 1),
                latest = today,
                onSelect = { date ->
                    onChange(date.dayOfMonth.toString(), date.monthValue, date.year.toString())
                    showingCalendar = false
                }
            )
        }
        error?.let { FieldError(it) }
    }
}

internal fun parseBirthDate(day: String, month: Int?, year: String): LocalDate? {
    val d = day.toIntOrNull() ?: return null
    val y = year.toIntOrNull()?.takeIf { it >= EARLIEST_BIRTH_YEAR } ?: return null
    return try {
        LocalDate.of(y, month ?: return null, d)
    } catch (_: DateTimeException) {
        null
    }
}

private fun digits(text: String, most: Int): String = text.filter { it in '0'..'9' }.take(most)
