package darcy.veterinary.presentation.desktop.visit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import darcy.veterinary.application.PatientChartViewData
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.presentation.desktop.components.OneLine
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.ShortAlert
import darcy.veterinary.presentation.desktop.components.VisitBlocks
import darcy.veterinary.presentation.desktop.pixel.PixelImage
import darcy.veterinary.presentation.desktop.pixel.animalPicture
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.kindAndBreed
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.today.Line
import darcy.veterinary.presentation.desktop.today.PageEnd
import darcy.veterinary.presentation.desktop.today.PageStart

/**
 * The pet, its owner, everything to be careful about, and the four steps. The same on every step, and never scrolled
 * away. [low] is for a low window, where it is lower.
 */
@Composable
internal fun VisitHeader(
    chart: PatientChartViewData,
    status: AppointmentStatus,
    isPaid: Boolean,
    low: Boolean,
    hasPastRecords: Boolean,
    historyOpen: Boolean,
    onToggleHistory: () -> Unit,
    onShowHistory: () -> Unit
) {
    val strings = LocalStrings.current
    val pet = chart.patient
    val small = DarcyTheme.caption

    Column(
        Modifier.fillMaxWidth()
            .padding(start = PageStart, top = if (low) 8.dp else 16.dp, end = PageEnd, bottom = if (low) 8.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelImage(animalPicture(pet.species), if (low) 64.dp else 96.dp, description = null)
            Column(Modifier.weight(1f)) {
                OneLine(pet.name, style = with(DarcyTheme.pixelType) { if (low) name else title })
                OneLine(strings.kindAndBreed(pet.species, pet.breed), style = small)
                // The phone number keeps its place; a long name is what gets cut.
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OneLine(chart.owner.fullName, Modifier.weight(1f, fill = false), style = small)
                    Text("· ${chart.owner.phoneNumber}", Modifier.widthIn(max = 180.dp), style = small)
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val done = stepsDone(status, isPaid)
                if (done == null) {
                    Text(strings.status(status), fontWeight = FontWeight.Bold)
                } else {
                    VisitBlocks(
                        done,
                        names = listOf(strings.arrive, strings.vetNotes, strings.pay, strings.status(AppointmentStatus.COMPLETED)),
                        current = minOf(done, 3)
                    )
                }
                if (hasPastRecords) QuietButton(strings.pastRecords, onToggleHistory)
            }
        }
        if (pet.allergies.isNotEmpty() || pet.medicalConditions.isNotEmpty()) {
            var cut by remember(pet.id) { mutableStateOf(false) }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    HealthAlert(pet.allergies, pet.medicalConditions, maxLines = if (low) 1 else 2) { cut = it }
                }
                // For whom the tooltip of what is cut is out of reach. The open records have all of it.
                if (cut && !historyOpen) QuietButton(strings.showAll, onShowHistory)
            }
        }
    }
    Line()
}

/** How many of the four steps are behind a visit. Null for a cancelled one, which has none. */
internal fun stepsDone(status: AppointmentStatus, isPaid: Boolean = false): Int? = when (status) {
    AppointmentStatus.SCHEDULED -> 0
    AppointmentStatus.WAITING -> 1
    AppointmentStatus.AWAITING_PAYMENT -> if (isPaid) 3 else 2
    AppointmentStatus.COMPLETED -> 4
    AppointmentStatus.CANCELLED -> null
}

/**
 * How far a visit is, in words. One whose bill is paid and that was not finished, as when the app stopped in between,
 * is not said to be unpaid, or the customer could be asked for the money twice.
 */
internal fun Strings.visitState(status: AppointmentStatus, isPaid: Boolean): String =
    if (status == AppointmentStatus.AWAITING_PAYMENT && isPaid) billStatus(PaymentStatus.PAID) else status(status)

/** A pet's allergies and illnesses in one red block. Nothing when there are none. */
@Composable
internal fun HealthAlert(
    allergies: List<String>,
    conditions: List<String>,
    maxLines: Int,
    onCut: (Boolean) -> Unit = {}
) {
    val strings = LocalStrings.current
    val count = allergies.size + conditions.size
    fun say(first: Int) = listOfNotNull(
        allergies.take(first).takeIf { it.isNotEmpty() }?.let(strings::allergyList),
        conditions.take((first - allergies.size).coerceAtLeast(0)).takeIf { it.isNotEmpty() }?.let(strings::conditionList)
    ).joinToString(" · ")
    if (count > 0) ShortAlert(count, maxLines, ::say, strings::moreWarnings, onCut)
}

internal fun Strings.allergyList(allergies: List<String>) = "$allergiesHeading: ${allergies.joinToString(", ")}"

internal fun Strings.conditionList(conditions: List<String>) = "$conditionsHeading: ${conditions.joinToString(", ")}"
