package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.pixel.PixelIcon
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import java.time.LocalDate
import java.time.YearMonth

internal const val EARLIEST_BIRTH_YEAR = 1900
private enum class CalendarList { MONTHS, YEARS }

private val DaySize = 48.dp
private val DayGap = 6.dp
private const val DAYS_PER_WEEK = 7
private const val FADED = 0.6f

/** The days of [month] laid out in whole weeks, Monday first, with null for the blanks. */
fun monthGrid(month: YearMonth): List<LocalDate?> {
    val blanksBefore = month.atDay(1).dayOfWeek.value - 1
    val cells = List<LocalDate?>(blanksBefore) { null } + (1..month.lengthOfMonth()).map(month::atDay)
    val blanksAfter = (DAYS_PER_WEEK - cells.size % DAYS_PER_WEEK) % DAYS_PER_WEEK
    return cells + List(blanksAfter) { null }
}

/**
 * One month of days. When both bounds are supplied, the header allows direct month and year selection.
 * It opens on the month of [selected], or of [earliest] when that is later, so there is always a day to pick.
 */
@Composable
fun CalendarPicker(
    selected: LocalDate?,
    onSelect: (LocalDate) -> Unit,
    earliest: LocalDate? = null,
    latest: LocalDate? = null
) {
    val strings = LocalStrings.current
    val first = earliest?.let(YearMonth::from)
    val last = latest?.let(YearMonth::from)
    var month by remember(selected, first, last) {
        mutableStateOf(YearMonth.from(selected ?: LocalDate.now()).coerceIn(first, last))
    }
    var list by remember(selected) { mutableStateOf<CalendarList?>(null) }
    val canGoBack = first == null || month > first
    val canGoForward = last == null || month < last
    val width = DaySize * DAYS_PER_WEEK + DayGap * (DAYS_PER_WEEK - 1)

    Column(verticalArrangement = Arrangement.spacedBy(DayGap), modifier = Modifier.padding(4.dp)) {
        Row(
            Modifier.width(width),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val forward = remember { FocusRequester() }
            val back = remember { FocusRequester() }
            ArrowButton(strings.previousMonth, true, canGoBack, Modifier.focusRequester(back)) {
                list = null
                // On the earliest month this arrow switches off, so move focus to the other one.
                if (month.minusMonths(1) == first) forward.requestFocus()
                month = month.minusMonths(1)
            }
            val name = strings.monthNames[month.monthValue - 1]
            if (first != null && last != null) {
                QuietButton(name, opensAndCloses {
                    list = if (list == CalendarList.MONTHS) null else CalendarList.MONTHS
                })
                QuietButton(month.year.toString(), opensAndCloses {
                    list = if (list == CalendarList.YEARS) null else CalendarList.YEARS
                })
            } else {
                Text("$name ${month.year}", style = DarcyTheme.pixelType.small)
            }
            ArrowButton(strings.nextMonth, false, canGoForward, Modifier.focusRequester(forward)) {
                list = null
                if (month.plusMonths(1) == last) back.requestFocus()
                month = month.plusMonths(1)
            }
        }
        if (first != null && last != null && list != null) {
            key(list) {
                CalendarOptions(month, first, last, list == CalendarList.YEARS, Modifier.width(width)) {
                    month = it
                    list = null
                }
            }
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(DayGap)) {
            strings.dayNames.forEach {
                Text(
                    it.take(3),
                    modifier = Modifier.width(DaySize),
                    textAlign = TextAlign.Center,
                    color = DarcyTheme.colors.textMuted
                )
            }
        }
        monthGrid(month).chunked(DAYS_PER_WEEK).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(DayGap)) {
                week.forEach { day ->
                    if (day == null) {
                        Spacer(Modifier.size(DaySize))
                    } else {
                        val enabled = (earliest == null || day >= earliest) && (latest == null || day <= latest)
                        Day(day, day == selected, enabled) { onSelect(day) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarOptions(
    month: YearMonth,
    first: YearMonth,
    last: YearMonth,
    years: Boolean,
    modifier: Modifier,
    onChoose: (YearMonth) -> Unit
) {
    val strings = LocalStrings.current
    val columns = if (years) 3 else 2
    val rows = (if (years) last.year downTo first.year else 1..12).chunked(columns)
    val selectedValue = if (years) month.year else month.monthValue
    val start = rows.indexOfFirst { selectedValue in it }
    val state = rememberLazyListState(start)
    LazyScrollArea(modifier.height(366.dp), state, keys = true) {
        items(rows.size) { index ->
            Row(horizontalArrangement = Arrangement.spacedBy(DayGap)) {
                repeat(columns) { column ->
                    val value = rows[index].getOrNull(column)
                    if (value == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        val target = if (years) month.withYear(value) else month.withMonth(value)
                        val label = if (years) value.toString() else strings.monthNames[value - 1]
                        QuietButton(
                            label,
                            opensAndCloses { onChoose(target.coerceIn(first, last)) },
                            enabled = years || target in first..last,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Day(day: LocalDate, isSelected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = DarcyTheme.colors
    // Days that cannot be picked have no block and are faded.
    val fill = if (isSelected && enabled) colors.strong else if (enabled) colors.quiet else Color.Transparent
    val text = when {
        !enabled -> colors.textMuted.copy(alpha = FADED)
        isSelected -> colors.onStrong
        else -> colors.textPrimary
    }
    Box(
        modifier = Modifier
            .size(DaySize)
            .focusRing(stepped = true)
            .clip(PixelShape)
            .background(fill)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { selected = isSelected },
        contentAlignment = Alignment.Center
    ) {
        Text("${day.dayOfMonth}", color = text, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
    }
}

/** An [IconButton] with an arrow to the day or month before or after. */
@Composable
internal fun ArrowButton(
    description: String,
    pointsLeft: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) = IconButton(if (pointsLeft) PixelIcon.LEFT else PixelIcon.RIGHT, description, onClick, enabled, modifier)
