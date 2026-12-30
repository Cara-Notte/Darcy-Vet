package darcy.veterinary.presentation.desktop.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import darcy.veterinary.domain.model.Money
import darcy.veterinary.presentation.desktop.access.LocalLocked
import darcy.veterinary.presentation.desktop.access.Restored
import darcy.veterinary.presentation.desktop.access.RestoredLine
import darcy.veterinary.presentation.desktop.backup.BackupNotice
import darcy.veterinary.presentation.desktop.components.ArrowButton
import darcy.veterinary.presentation.desktop.components.CalendarPicker
import darcy.veterinary.presentation.desktop.components.MainButton
import darcy.veterinary.presentation.desktop.components.MovingLines
import darcy.veterinary.presentation.desktop.components.OneLine
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.StrongButton
import darcy.veterinary.presentation.desktop.components.dialogBlock
import darcy.veterinary.presentation.desktop.components.frame
import darcy.veterinary.presentation.desktop.components.ignoreClickAfterMoving
import darcy.veterinary.presentation.desktop.components.ignoreSecondClick
import darcy.veterinary.presentation.desktop.components.tellsMoves
import darcy.veterinary.presentation.desktop.pixel.PixelIcon
import darcy.veterinary.presentation.desktop.pixel.PixelImage
import darcy.veterinary.presentation.desktop.pixel.Pomeranian
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.shell.ShowPageFacts
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.dayAndDate
import darcy.veterinary.presentation.desktop.text.formatMoney
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import kotlinx.coroutines.delay

private const val REFRESH_EVERY_MILLIS = 60_000L

/** The page's sides. What reaches from edge to edge keeps them inside. */
internal val PageStart = 28.dp
internal val PageEnd = 24.dp

/** Below this the part on top is lower, to leave room for the list. */
private val TallPage = 760.dp

/**
 * The opening screen: the visit to help next on top, and below it the others of the day, each with its next step.
 * Above them what is wrong with the copies, and whether the data was just [restored].
 */
@Composable
fun TodayScreen(
    viewModel: TodayViewModel,
    notice: BackupNotice? = null,
    restored: Restored? = null,
    onOpenBackup: (BackupNotice) -> Unit = {},
    onOpen: (Screen) -> Unit
) {
    // Again every minute, so the list moves on to the new day by itself.
    LaunchedEffect(viewModel) {
        while (true) {
            viewModel.refresh()
            delay(REFRESH_EVERY_MILLIS)
        }
    }

    DisposableEffect(viewModel) {
        onDispose { viewModel.leave() }
    }

    // A red line about the copies is also something gone wrong, beside which the Pomeranian says nothing.
    ShowPageFacts(viewModel.facts.takeIf { notice == null })

    var choosingDay by remember { mutableStateOf(false) }
    val next = viewModel.next
    val focus = rememberVisitFocus(top = next?.visitId)
    LaunchedEffect(next?.visitId) {
        focus.moving?.takeIf { it.visitId == next?.visitId }?.let(focus::arrive)
    }
    // The clock and the copies move visits by themselves too, just when someone aims at one.
    val moving = remember { MovingLines() }

    // "Datang" and closing the calendar put something else under the mouse. The arrows for days don't, and are
    // pressed fast.
    BoxWithConstraints(Modifier.fillMaxSize().ignoreSecondClick { viewModel.arrivals to choosingDay }) {
        val low = maxHeight < TallPage
        Column(Modifier.fillMaxSize()) {
            Header(viewModel, onChooseDay = { choosingDay = true }, onNewVisit = { onOpen(Screen.NewVisit()) })
            val lines = listOfNotNull(next) + viewModel.earlier + viewModel.rows
            Column(Modifier.weight(1f).fillMaxWidth().ignoreClickAfterMoving(lines.map { it.visitId }, moving)) {
                Messages(viewModel, notice, restored, onOpenBackup)
                // Also when nothing is on top. What is below the messages moves with them.
                Spacer(Modifier.fillMaxWidth().tellsMoves(moving, "below the messages"))
                if (next != null) {
                    // Keyed, so that a press or the keyboard on one visit can't act on another that takes its place.
                    key(next.visitId) {
                        NextVisitBlock(
                            next, low, focus,
                            onArrive = { viewModel.arrive(next.visitId) }, onOpen = { onOpen(Screen.VisitDetail(next.visitId)) }
                        )
                    }
                }
                if (viewModel.isEmptyDay) {
                    EmptyDay(viewModel) { onOpen(Screen.NewVisit()) }
                } else {
                    if (next == null && lines.isNotEmpty()) Line()
                    Box(Modifier.weight(1f).tellsMoves(moving, "the list")) {
                        VisitList(viewModel, focus) { onOpen(Screen.VisitDetail(it.visitId)) }
                    }
                }
            }
        }
    }

    if (choosingDay && !LocalLocked.current) CalendarDialog(viewModel, onClose = { choosingDay = false })
}

/** The page's name, today's money and the button for a new visit, and under them the day. */
@Composable
private fun Header(viewModel: TodayViewModel, onChooseDay: () -> Unit, onNewVisit: () -> Unit) {
    val strings = LocalStrings.current
    val showsToday = viewModel.date == viewModel.today
    val dateButton = remember { FocusRequester() }

    Column(
        Modifier.fillMaxWidth().padding(start = PageStart, top = 12.dp, end = PageEnd, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(if (showsToday) strings.menuToday else strings.visitsTitle, style = DarcyTheme.pixelType.title)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                viewModel.receivedToday?.let { Received(it) }
            }
            // An empty day has this button in its middle.
            if (!viewModel.isEmptyDay) StrongButton(strings.newVisit, onNewVisit, icon = PixelIcon.PLUS)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            ArrowButton(strings.previousDay, pointsLeft = true, enabled = true, onClick = viewModel::previousDay)
            // Wide enough for any date, so that the arrows stay where they are.
            QuietButton(
                strings.dayAndDate(viewModel.date), onChooseDay,
                modifier = Modifier.widthIn(min = 280.dp).focusRequester(dateButton)
            )
            ArrowButton(strings.nextDay, pointsLeft = false, enabled = true, onClick = viewModel::nextDay)
            if (!showsToday) {
                var focused by remember { mutableStateOf(false) }
                QuietButton(
                    strings.backToToday,
                    {
                        // It goes away, so the keyboard moves on to what stays.
                        if (focused) dateButton.requestFocus()
                        viewModel.backToToday()
                    },
                    modifier = Modifier.onFocusChanged { focused = it.isFocused }
                )
            }
        }
    }
}

@Composable
private fun Received(money: Money) {
    val text = buildAnnotatedString {
        append(LocalStrings.current.received)
        append(" ")
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(formatMoney(money)) }
    }
    Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Only there when there is something to say. */
@Composable
private fun Messages(
    viewModel: TodayViewModel,
    notice: BackupNotice?,
    restored: Restored?,
    onOpenBackup: (BackupNotice) -> Unit
) {
    if (restored == null && notice == null && viewModel.message == null) return
    val strings = LocalStrings.current
    Column(
        Modifier.fillMaxWidth().padding(start = PageStart, end = PageEnd, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        restored?.let { RestoredLine(it) }
        notice?.let {
            val leadsTo = if (it == BackupNotice.DATA_DAMAGED) strings.restoreTitle else strings.seeBackup
            NoticeLine(strings.backupNotice(it), leadsTo) { onOpenBackup(it) }
        }
        viewModel.message?.let {
            Text(strings.message(it), color = DarcyTheme.colors.warning, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun NoticeLine(text: String, leadsTo: String, onOpen: () -> Unit) {
    val colors = DarcyTheme.colors
    Row(
        Modifier.fillMaxWidth().frame(colors.warning, 3.dp)
            .padding(start = 16.dp, top = 9.dp, end = 9.dp, bottom = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, Modifier.weight(1f), color = colors.warning, fontWeight = FontWeight.Bold)
        QuietButton(leadsTo, onOpen)
    }
}

/** The Pomeranian large, one sentence, and the button for a new visit. */
@Composable
private fun EmptyDay(viewModel: TodayViewModel, onNewVisit: () -> Unit) {
    val strings = LocalStrings.current
    Column(
        Modifier.fillMaxSize().padding(horizontal = PageStart),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PixelImage(Pomeranian, 192.dp, description = null)
        Text(if (viewModel.date == viewModel.today) strings.noVisitsToday else strings.noVisitsThatDay)
        MainButton(strings.newVisit, onNewVisit, icon = PixelIcon.PLUS, large = true)
    }
}

internal val LineHeight = 4.dp

/** The thick line under the page's top and between visits. */
@Composable
internal fun Line(modifier: Modifier = Modifier) {
    Spacer(modifier.fillMaxWidth().height(LineHeight).background(DarcyTheme.colors.line))
}

@Composable
internal fun CalendarDialog(viewModel: TodayViewModel, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.ignoreSecondClick { Unit }.dialogBlock().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.End
        ) {
            CalendarPicker(viewModel.date, { viewModel.showDate(it); onClose() })
            QuietButton(LocalStrings.current.close, onClose)
        }
    }
}
