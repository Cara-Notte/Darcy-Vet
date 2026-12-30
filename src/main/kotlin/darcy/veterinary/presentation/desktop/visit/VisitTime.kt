package darcy.veterinary.presentation.desktop.visit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import darcy.veterinary.application.VisitService
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.components.CalendarPicker
import darcy.veterinary.presentation.desktop.components.Choices
import darcy.veterinary.presentation.desktop.components.LabeledField
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.date
import darcy.veterinary.presentation.desktop.text.formatTime
import darcy.veterinary.presentation.desktop.text.listTime
import darcy.veterinary.presentation.desktop.text.parseClockTime
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

private val FIRST_SLOT: LocalTime = LocalTime.of(7, 0)
private const val SLOT_MINUTES = 15L
private const val SLOTS = 57L // 07:00 to 21:00

/**
 * The day and time being chosen for a visit, with the same rules for a new booking and a moved one.
 * A visit being moved is [exceptVisitId], so it doesn't count as being in its own way.
 */
class VisitTime(
    private val visits: VisitService,
    private val clock: Clock,
    private val exceptVisitId: String? = null,
    private val current: LocalDateTime? = null
) {
    val today: LocalDate get() = LocalDate.now(clock)

    private var picked: LocalDate by mutableStateOf(current?.toLocalDate() ?: today)

    /** For a new visit, a day that has gone by since it was picked is today. */
    val date: LocalDate get() = if (current == null) maxOf(picked, today) else picked

    var text: String by mutableStateOf(current?.let { formatTime(it.toLocalTime()) }.orEmpty())
        private set

    private val firstDate = date
    private val firstText = text

    /** Whether it differs from what was filled in at the start. The same time written another way does not. */
    val changed: Boolean get() = date != firstDate || meant(text) != meant(firstText)

    private fun meant(typed: String): Any = parseClockTime(typed) ?: typed

    /** As typed, and until then the way [strings] write a time. */
    fun shownText(strings: Strings): String =
        if (text == firstText) parseClockTime(text)?.let(strings::listTime) ?: text else text

    /** Another visit is at this time already. Only a warning: a clinic may have more than one vet. */
    var taken: Boolean by mutableStateOf(false)
        private set

    /** The chosen moment, or null while the time is missing or is not a time of day. */
    val at: LocalDateTime? get() = parseClockTime(text)?.let { LocalDateTime.of(date, it) }

    /** Every quarter hour the clinic offers on [date], without those already gone by. */
    val choices: List<LocalTime>
        get() {
            val now = now()
            return (0 until SLOTS)
                .map { FIRST_SLOT.plusMinutes(it * SLOT_MINUTES) }
                .filter { LocalDateTime.of(date, it) >= now }
        }

    init {
        checkTaken()
    }

    fun changeDate(day: LocalDate) {
        picked = day
        checkTaken()
    }

    fun changeText(typed: String) {
        text = typed
        checkTaken()
    }

    /** What keeps this time from being used, or null. */
    fun problem(): UiMessage? {
        val at = at
        return when {
            text.isBlank() -> UiMessage.TIME_REQUIRED
            at == null -> UiMessage.TIME_INVALID
            at < now() -> UiMessage.TIME_PASSED
            else -> null
        }
    }

    fun checkTaken() {
        val at = at
        // Only a warning, so a failed look says nothing on the page.
        taken = at != null && runCatching { visits.hasOtherVisitAt(at, exceptVisitId) }
            .onFailure { Errors.note(it) }.getOrDefault(false)
    }

    private fun now(): LocalDateTime = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MINUTES)
}

/** The calendar beside the times, so the times are in view as soon as the calendar is, also in a small window. */
@Composable
fun VisitTimePicker(time: VisitTime, onDate: (LocalDate) -> Unit, onTime: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        CalendarPicker(time.date, onDate, earliest = time.today)
        TimeFields(time, onTime, Modifier.weight(1f))
    }
}

/** The chosen day in words, the box for the time and the times to choose from. */
@Composable
internal fun TimeFields(time: VisitTime, onTime: (String) -> Unit, modifier: Modifier = Modifier) {
    val strings = LocalStrings.current

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(strings.date(time.date), fontWeight = FontWeight.Bold)
        Column(Modifier.widthIn(max = 320.dp)) {
            LabeledField(strings.timeLabel, time.shownText(strings), onTime)
        }
        Choices(
            focusOn = null, focus = null,
            optionModifier = Modifier.width(112.dp),
            options = time.choices,
            selected = parseClockTime(time.text),
            label = strings::listTime,
            onSelect = { onTime(strings.listTime(it)) }
        )
    }
}
