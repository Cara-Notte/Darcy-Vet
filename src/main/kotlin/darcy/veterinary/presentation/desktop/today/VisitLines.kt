package darcy.veterinary.presentation.desktop.today

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.LocalTextStyle
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import darcy.veterinary.application.VisitRow
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.presentation.desktop.components.CutLine
import darcy.veterinary.presentation.desktop.components.LazyScrollArea
import darcy.veterinary.presentation.desktop.components.OneLine
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.StrongButton
import darcy.veterinary.presentation.desktop.components.VisitBlocks
import darcy.veterinary.presentation.desktop.components.focusRing
import darcy.veterinary.presentation.desktop.components.showsWhole
import darcy.veterinary.presentation.desktop.pixel.PixelImage
import darcy.veterinary.presentation.desktop.pixel.animalPicture
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.formatMoney
import darcy.veterinary.presentation.desktop.text.kindAndBreed
import darcy.veterinary.presentation.desktop.text.listTime
import darcy.veterinary.presentation.desktop.text.shortDate
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.LocalMotion
import darcy.veterinary.presentation.desktop.theme.MOTION_MILLIS
import darcy.veterinary.presentation.desktop.theme.OnNext
import darcy.veterinary.presentation.desktop.theme.tabular
import darcy.veterinary.presentation.desktop.visit.HealthAlert
import darcy.veterinary.presentation.desktop.visit.stepsDone
import darcy.veterinary.presentation.desktop.visit.visitState
import java.time.LocalDate

private val TimeWidth = 84.dp
private val StateWidth = 132.dp
private val ActionWidth = 140.dp

/** What the reason, and a warning with it, get for each 1 that the name, kind and owner get. */
private const val REASON_SHARE = 0.68f
private const val WARNING_SHARE = 1.3f

/** From this width on, the longest next step fits on one line in its button. */
private val WidePage = 900.dp
private val WideAction = 200.dp

/** The visit to help next, in amber. As in a row, a click beside its button opens it. [low] is for a low window. */
@Composable
internal fun NextVisitBlock(
    visit: VisitRow,
    low: Boolean,
    focus: VisitFocus,
    onArrive: () -> Unit,
    onOpen: () -> Unit
) = OnNext {
    val strings = LocalStrings.current
    val lineHeight = if (low) TextUnit.Unspecified else 26.sp
    val text = LocalTextStyle.current.copy(lineHeight = lineHeight)
    Row(
        Modifier.fillMaxWidth().then(with(focus) { Modifier.place(visit.visitId, isButton = false) }).focusRing(inside = true).background(DarcyTheme.colors.background)
            .clickable(role = Role.Button, onClick = onOpen)
            .heightIn(min = if (low) 0.dp else 232.dp)
            .padding(start = 20.dp, top = 12.dp, end = PageEnd, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PixelImage(animalPicture(visit.species), if (low) 96.dp else 160.dp, description = null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (low) 4.dp else 8.dp)) {
            Column(Modifier.padding(bottom = if (low) 0.dp else 8.dp)) {
                CutLine(visit.petName, style = with(DarcyTheme.pixelType) { if (low) title else big })
                KindAndOwner(strings.kindAndBreed(visit.species, visit.breed), visit.ownerName, text)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CutLine(visit.reason, Modifier.weight(1f, fill = false), style = text)
                    if (visit.status == AppointmentStatus.AWAITING_PAYMENT) {
                        visit.amount?.let { OneLine(formatMoney(it), weight = FontWeight.Bold, style = text) }
                    }
                }
            }
            Warning(visit, maxLines = 2)
            if (low) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Progress(visit, FontWeight.Bold)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Progress(visit, FontWeight.Bold) }
            }
        }
        NextStep(
            visit, isLaterDay = false, large = true,
            with(focus) { Modifier.place(visit.visitId, isButton = true) }, onArrive, onOpen
        )
    }
}

/** On one line. When both are long each gets half of it, and otherwise only the long one is cut. */
@Composable
private fun KindAndOwner(kind: String, owner: String, style: TextStyle) {
    Layout({
        CutLine(kind, style = style)
        CutLine("· $owner", style = style)
    }) { (first, second), constraints ->
        val gap = 5.dp.roundToPx()
        val room = (constraints.maxWidth - gap).coerceAtLeast(0)
        val wanted = second.maxIntrinsicWidth(constraints.maxHeight)
        val firstWidth = maxOf(room - wanted, room / 2).coerceAtMost(first.maxIntrinsicWidth(constraints.maxHeight))
        val kindPart = first.measure(Constraints(maxWidth = firstWidth))
        val ownerPart = second.measure(Constraints(maxWidth = minOf(room - kindPart.width, wanted)))
        layout(kindPart.width + gap + ownerPart.width, maxOf(kindPart.height, ownerPart.height)) {
            kindPart.place(0, 0)
            ownerPart.place(kindPart.width + gap, 0)
        }
    }
}

/** Every visit but the one on top. Only this scrolls. */
@Composable
internal fun VisitList(
    viewModel: TodayViewModel,
    focus: VisitFocus,
    onOpen: (VisitRow) -> Unit
) {
    val strings = LocalStrings.current
    val earlier = viewModel.earlier
    val rows = viewModel.rows
    // Only a press moves rows step by step. What the clock changes is simply there.
    val moves = LocalMotion.current && viewModel.justArrived

    // Keyed, so another day starts at the top of its list.
    key(viewModel.date) {
        val list = rememberLazyListState()
        val lines = (earlier + rows).map { it.visitId }
        DisposableEffect(lines) {
            // The list would stay with the row that was first, and hide one that has just come above it.
            if (!list.canScrollBackward) list.requestScrollToItem(0)
            onDispose {}
        }
        val showsHeading = rows.isNotEmpty() || viewModel.board.visits.isEmpty()
        LaunchedEffect(viewModel.next?.visitId) {
            val place = focus.moving ?: return@LaunchedEffect
            val line = lines.indexOf(place.visitId)
            if (line < 0) return@LaunchedEffect
            // Its row is only there once it is drawn, and in view.
            withFrameNanos {}
            if (list.layoutInfo.visibleItemsInfo.none { it.key == place.visitId }) {
                val headings = if (earlier.isEmpty()) 0 else if (line < earlier.size) 1 else 2
                list.scrollToItem(line + headings)
            }
            focus.arrive(place)
        }
        LazyScrollArea(Modifier.fillMaxSize(), list, edgeToEdge = true) {
            fun heading(text: String) = item(key = text) { Heading(text, itsPlace(moves)) }
            val line: @Composable LazyItemScope.(VisitRow) -> Unit = { visit ->
                VisitLine(
                    visit = visit,
                    showDate = visit.at.toLocalDate() < viewModel.date,
                    today = viewModel.today,
                    modifier = itsPlace(moves),
                    focus = focus,
                    onArrive = { viewModel.arrive(visit.visitId) },
                    onOpen = { onOpen(visit) }
                )
            }
            if (earlier.isNotEmpty()) {
                heading(strings.unfinishedEarlier)
                items(earlier, key = { it.visitId }, itemContent = line)
                if (showsHeading) heading(strings.todaysVisits)
            }
            items(rows, key = { it.visitId }, itemContent = line)
            if (earlier.isNotEmpty() && viewModel.board.visits.isEmpty()) {
                item {
                    Text(strings.noVisitsToday, Modifier.padding(start = PageStart, top = 4.dp, end = PageEnd, bottom = 16.dp))
                }
            }
        }
    }
}

private fun LazyItemScope.itsPlace(moves: Boolean): Modifier =
    Modifier.animateItem(fadeInSpec = null, placementSpec = if (moves) tween(MOTION_MILLIS) else null, fadeOutSpec = null)

@Composable
private fun Heading(text: String, modifier: Modifier) {
    Column(modifier) {
        Text(
            text, Modifier.padding(start = PageStart, top = 12.dp, end = PageEnd, bottom = 8.dp),
            style = DarcyTheme.pixelType.heading
        )
        Line()
    }
}

/** One visit. The row opens it. Its button is the next step, which for an arrival happens here. */
@Composable
private fun VisitLine(
    visit: VisitRow,
    showDate: Boolean,
    today: LocalDate,
    modifier: Modifier,
    focus: VisitFocus,
    onArrive: () -> Unit,
    onOpen: () -> Unit
) {
    val strings = LocalStrings.current
    val colors = DarcyTheme.colors
    val small = DarcyTheme.caption
    val isDone = visit.status == AppointmentStatus.COMPLETED || visit.status == AppointmentStatus.CANCELLED
    // What is finished steps back a little.
    val color = if (isDone) colors.textMuted else colors.textPrimary

    BoxWithConstraints(modifier.showsWhole()) {
        val actionWidth = if (maxWidth >= WidePage) WideAction else ActionWidth
        Row(
            Modifier.fillMaxWidth().padding(bottom = LineHeight).then(with(focus) { Modifier.place(visit.visitId, isButton = false) }).focusRing(inside = true)
                .clickable(role = Role.Button, onClick = onOpen)
                .heightIn(min = 102.dp).padding(start = PageStart, top = 6.dp, end = PageEnd, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.width(TimeWidth)) {
                if (showDate) {
                    Text(
                        strings.shortDate(visit.at.toLocalDate(), today), color = color, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, style = DarcyTheme.pixelType.small
                    )
                }
                Text(
                    strings.listTime(visit.at.toLocalTime()), color = color, maxLines = 1, softWrap = false,
                    style = DarcyTheme.pixelType.name
                )
            }
            PixelImage(animalPicture(visit.species), 64.dp, description = null)
            Column(Modifier.weight(1f)) {
                CutLine(visit.petName, color = color, style = DarcyTheme.pixelType.name)
                CutLine(strings.kindAndBreed(visit.species, visit.breed), color = color, style = small)
                CutLine(visit.ownerName, color = color, style = small)
            }
            val hasWarning = visit.allergies.isNotEmpty() || visit.conditions.isNotEmpty()
            // The same share in every row without a warning, so that they line up. A warning gets more than the name,
            // which says less when it is cut than a warning does.
            Column(Modifier.weight(if (hasWarning) WARNING_SHARE else REASON_SHARE), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Warning(visit, maxLines = 3)
                val reason = strings.reasonOrAmount(visit)
                CutLine(reason, color = color, style = small, maxLines = if (hasWarning) 1 else 3, shown = tabular(reason))
            }
            Column(Modifier.width(StateWidth), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Progress(visit, FontWeight.Normal, quiet = isDone)
            }
            NextStep(
                visit, isLaterDay = visit.at.toLocalDate() > today, large = false,
                Modifier.width(actionWidth).then(with(focus) { Modifier.place(visit.visitId, isButton = true) }), onArrive, onOpen
            )
        }
        Line(Modifier.align(Alignment.BottomStart))
    }
}

/** The pet's allergies and illnesses in one red block, if there are any. */
@Composable
private fun Warning(visit: VisitRow, maxLines: Int) = HealthAlert(visit.allergies, visit.conditions, maxLines)

/** The blocks and the state in words. A cancelled visit has no blocks. */
@Composable
private fun Progress(visit: VisitRow, weight: FontWeight, quiet: Boolean = false) {
    stepsDone(visit.status, visit.isPaid)?.let { VisitBlocks(it, quiet = quiet) }
    val color = with(DarcyTheme.colors) { if (quiet) textMuted else textPrimary }
    Text(LocalStrings.current.visitState(visit.status, visit.isPaid), color = color, fontWeight = weight, fontSize = 16.sp)
}

/** Once there is a bill, that is what a visit is about. */
private fun Strings.reasonOrAmount(visit: VisitRow): String {
    val amount = visit.amount?.let(::formatMoney)
    return when (visit.status) {
        AppointmentStatus.SCHEDULED, AppointmentStatus.WAITING, AppointmentStatus.CANCELLED -> visit.reason
        AppointmentStatus.AWAITING_PAYMENT -> amount ?: visit.reason
        AppointmentStatus.COMPLETED -> listOfNotNull(amount ?: noCharge, visit.paymentMethod?.let(::paymentMethod)).joinToString(", ")
    }
}

@Composable
private fun NextStep(
    visit: VisitRow,
    isLaterDay: Boolean,
    large: Boolean,
    modifier: Modifier,
    onArrive: () -> Unit,
    onOpen: () -> Unit
) {
    val strings = LocalStrings.current
    val step = when (visit.status) {
        // A booking for a later day is only looked at: nobody is expected yet.
        AppointmentStatus.SCHEDULED -> strings.arrive.takeUnless { isLaterDay }
        AppointmentStatus.WAITING -> strings.enterNotes
        // Its money is in already. The visit only has to be finished, on its own page.
        AppointmentStatus.AWAITING_PAYMENT -> if (visit.isPaid) strings.finishVisit else strings.pay
        AppointmentStatus.COMPLETED, AppointmentStatus.CANCELLED -> null
    }
    if (step == null) {
        QuietButton(strings.view, onOpen, modifier = modifier)
    } else {
        // One button for every step, so keyboard focus stays on it when an arrival changes it.
        StrongButton(
            step, if (visit.status == AppointmentStatus.SCHEDULED) onArrive else onOpen, modifier = modifier, large = large
        )
    }
}
