package darcy.veterinary.presentation.desktop.newvisit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.dp
import darcy.veterinary.domain.model.Owner
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.presentation.desktop.access.LocalLocked
import darcy.veterinary.presentation.desktop.components.CalendarPicker
import darcy.veterinary.presentation.desktop.components.ChoiceRow
import darcy.veterinary.presentation.desktop.components.FieldLabel
import darcy.veterinary.presentation.desktop.components.LabeledField
import darcy.veterinary.presentation.desktop.components.LocalFieldErrorSeen
import darcy.veterinary.presentation.desktop.components.LazyScrollArea
import darcy.veterinary.presentation.desktop.components.MainButton
import darcy.veterinary.presentation.desktop.components.OwnerLine
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.ScrollArea
import darcy.veterinary.presentation.desktop.components.SuggestField
import darcy.veterinary.presentation.desktop.components.VisitBlocks
import darcy.veterinary.presentation.desktop.components.ignoreSecondClick
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.today.Line
import darcy.veterinary.presentation.desktop.today.PageEnd
import darcy.veterinary.presentation.desktop.today.PageStart
import darcy.veterinary.presentation.desktop.visit.TimeFields
import java.time.LocalDate

private val PageSides = PaddingValues(start = PageStart, end = PageEnd)

/** A step that scrolls. It keeps room of its own around what is in it, for the focus ring. */
private val StepArea = Modifier.fillMaxSize().padding(start = PageStart - 6.dp, top = 6.dp)

/**
 * The three steps of a new visit. The step's buttons stay at the bottom, outside what scrolls.
 * [onSaved] gets the visit, and the day it was booked for, or null when the pet is here now.
 */
@Composable
fun NewVisitScreen(viewModel: NewVisitViewModel, onLeave: () -> Unit, onSaved: (String, LocalDate?) -> Unit) {
    val strings = LocalStrings.current
    var fieldErrorSeen by remember { mutableStateOf(false) }
    val searchBox = remember { FocusRequester() }
    val locked = LocalLocked.current
    // To type at once. Only as the page opens, and never from behind the lock screen.
    LaunchedEffect(Unit) {
        if (!locked && viewModel.step == NewVisitStep.PET && !viewModel.formOpen) searchBox.requestFocus()
    }

    Column(
        Modifier
            .fillMaxSize()
            .ignoreSecondClick { Triple(viewModel.step, viewModel.formOpen, viewModel.phoneMatch) }
    ) {
        Header(viewModel)
        // Keyed, so each step starts at its top.
        key(viewModel.step, viewModel.formOpen, viewModel.phoneMatch) {
            Column(Modifier.weight(1f).fillMaxWidth()) {
                CompositionLocalProvider(LocalFieldErrorSeen provides { fieldErrorSeen = it }) {
                    val match = viewModel.phoneMatch
                    if (match != null) PhoneOffer(viewModel, match) else when (viewModel.step) {
                        NewVisitStep.PET -> if (viewModel.formOpen) FormStep(viewModel) else SearchStep(viewModel, searchBox)
                        NewVisitStep.WHEN -> WhenStep(viewModel)
                        NewVisitStep.WHY -> WhyStep(viewModel)
                    }
                }
            }
        }
        Footer(viewModel, fieldErrorSeen, onLeave) {
            val id = viewModel.save()
            if (id != null) onSaved(id, viewModel.bookedDay)
        }
    }
}

/** The page's name with the three steps, and from the second step on the pet the visit is for. */
@Composable
private fun Header(viewModel: NewVisitViewModel) {
    val strings = LocalStrings.current

    Column(
        Modifier.fillMaxWidth().padding(start = PageStart, top = 12.dp, end = PageEnd, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(strings.newVisitTitle, Modifier.weight(1f), style = DarcyTheme.pixelType.title)
            val step = viewModel.step.ordinal
            VisitBlocks(step, names = listOf(strings.stepPet, strings.stepWhen, strings.stepWhy), current = step)
        }
        val chosen = viewModel.chosenPet
        if (viewModel.step != NewVisitStep.PET && chosen != null) {
            PetSummary(chosen.petName, chosen.species, chosen.breed, chosen.ownerName, chosen.phone)
        }
    }
    Line()
}

/** The sides of what is above and below the results, which are as wide as the page. */
private val Sides = Modifier.padding(start = PageStart, end = PageEnd)

@Composable
private fun SearchStep(viewModel: NewVisitViewModel, box: FocusRequester) {
    val strings = LocalStrings.current
    val results = viewModel.results

    Column(Sides.padding(top = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Question(strings.whichPet)
        LabeledField(strings.searchLabel, viewModel.query, viewModel::changeQuery, focus = box)
    }
    LazyScrollArea(Modifier.fillMaxSize(), edgeToEdge = true) {
        finderResults(
            results, viewModel::choosePet, viewModel::startPetFor, onAddAnother = viewModel::startPetFor,
            sides = PageSides
        )
        if (viewModel.nothingFound) {
            item { Text(strings.noMatches, Sides.padding(top = 12.dp), color = DarcyTheme.colors.textSecondary) }
        }
    }
}

/** Who already has the typed number, and their pets. The answers that add or change are in the footer. */
@Composable
private fun PhoneOffer(viewModel: NewVisitViewModel, owner: Owner) {
    val strings = LocalStrings.current
    val pets = viewModel.phoneMatchPets

    Column(Sides.padding(top = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(strings.phoneBelongsTo, color = DarcyTheme.colors.warning)
        OwnerLine(owner.fullName, owner.phoneNumber)
        if (pets.isNotEmpty()) Question(strings.pickExistingPet)
    }
    LazyScrollArea(Modifier.fillMaxSize(), edgeToEdge = true) {
        items(pets, key = { it.id }) { pet ->
            PetRow(pet.name, pet.species, pet.breed, PageSides) { viewModel.choosePhoneMatchPet(pet) }
        }
    }
}

@Composable
private fun FormStep(viewModel: NewVisitViewModel) {
    val strings = LocalStrings.current
    val owner = viewModel.existingOwner
    val form = viewModel.ownerForm
    val error = viewModel.message
    fun problem(field: UiMessage) =
        error?.takeIf { it == field }?.let(strings::message)

    ScrollArea(StepArea) {
        Column(Modifier.widthIn(max = PetFormWidth), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Question(strings.ownerHeading)
            if (owner != null) {
                OwnerLine(owner.fullName, owner.phoneNumber)
            } else {
                LabeledField(
                    strings.ownerName, form.name, { viewModel.changeOwner(form.copy(name = it)) },
                    error = problem(UiMessage.OWNER_NAME_REQUIRED)
                )
                LabeledField(
                    strings.phone, form.phone, { viewModel.changeOwner(form.copy(phone = it)) },
                    error = problem(UiMessage.PHONE_REQUIRED)
                )
            }
            Question(strings.petHeading)
            PetFormFields(viewModel.petForm, viewModel::changePet, viewModel::breedsUsed, error) {
                if (owner == null) {
                    LabeledField(strings.ownerEmail, form.email, { viewModel.changeOwner(form.copy(email = it)) })
                }
            }
        }
    }
}

@Composable
private fun WhenStep(viewModel: NewVisitViewModel) {
    val strings = LocalStrings.current

    ScrollArea(StepArea) {
        BesideCalendar(
            choice = {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Question(strings.whenTitle)
                    ChoiceRow(
                        options = listOf(false, true),
                        selected = viewModel.booking,
                        label = { if (it) strings.whenBook else strings.whenNow },
                        onSelect = viewModel::changeBooking
                    )
                }
            },
            calendar = {
                if (viewModel.booking) {
                    CalendarPicker(viewModel.date, viewModel::changeDate, earliest = viewModel.today)
                }
            },
            times = { if (viewModel.booking) TimeFields(viewModel.time, viewModel::changeTime) }
        )
    }
}

/**
 * [choice] with [times] under it, and [calendar] to the right of both, from the top: a month of six weeks then fits
 * the smallest window, and [choice] stays where it was pressed. Tab goes through them in the order they are given.
 */
@Composable
private fun BesideCalendar(
    choice: @Composable () -> Unit,
    calendar: @Composable () -> Unit,
    times: @Composable () -> Unit
) {
    Layout(contents = listOf(choice, calendar, times), modifier = Modifier.fillMaxWidth()) { parts, constraints ->
        val across = 24.dp.roundToPx()
        val down = 16.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val right = parts[1].map { it.measure(loose) }
        val beside = right.maxOfOrNull { it.width + across } ?: 0
        val room = loose.copy(maxWidth = (constraints.maxWidth - beside).coerceAtLeast(0))
        val top = parts[0].map { it.measure(room) }
        val under = parts[2].map { it.measure(room) }
        val topHeight = top.sumOf { it.height }
        val leftHeight = topHeight + under.sumOf { it.height + down }
        layout(constraints.maxWidth, maxOf(leftHeight, right.maxOfOrNull { it.height } ?: 0)) {
            top.forEach { it.place(0, 0) }
            under.forEach { it.place(0, topHeight + down) }
            right.forEach { it.place(constraints.maxWidth - it.width, 0) }
        }
    }
}

@Composable
private fun WhyStep(viewModel: NewVisitViewModel) {
    val strings = LocalStrings.current

    ScrollArea(StepArea) {
        Column(Modifier.widthIn(max = PetFormWidth), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Question(strings.whyTitle)
            FieldLabel(strings.visitTypeLabel)
            ChoiceRow(VisitType.entries, viewModel.visitType, strings::visitType, viewModel::changeType)
            LabeledField(
                strings.reasonLabel, viewModel.reason, viewModel::changeReason,
                error = viewModel.message
                    ?.takeIf { it == UiMessage.REASON_REQUIRED }
                    ?.let(strings::message)
            )
            SuggestField(strings.vetLabel, viewModel.vet, viewModel.knownVets, viewModel::changeVet)
        }
    }
}

/** What is wrong, then the way back and the step's one main button. */
@Composable
private fun Footer(viewModel: NewVisitViewModel, fieldErrorSeen: Boolean, onLeave: () -> Unit, onSave: () -> Unit) {
    val strings = LocalStrings.current
    val colors = DarcyTheme.colors
    val match = viewModel.phoneMatch

    // What is cut off above it then reads as going on further.
    Spacer(Modifier.fillMaxWidth().height(2.dp).background(colors.border))
    Column(
        Sides.padding(top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        (viewModel.message.takeUnless { fieldErrorSeen } ?: viewModel.warning)?.let { Text(strings.message(it), color = colors.warning) }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            QuietButton(strings.back, { if (!viewModel.back()) onLeave() })
            Spacer(Modifier.weight(1f))
            when {
                match != null -> {
                    QuietButton(strings.changeNumber, viewModel::declinePhoneMatch)
                    MainButton(strings.addPetToOwner, viewModel::acceptPhoneMatch)
                }
                viewModel.step == NewVisitStep.PET && !viewModel.formOpen ->
                    MainButton(strings.addOwnerAndPet, viewModel::startNewOwner)
                viewModel.step == NewVisitStep.WHY -> MainButton(strings.save, onSave)
                else -> MainButton(strings.next, viewModel::next)
            }
        }
    }
}

@Composable
private fun Question(text: String) {
    Text(text, style = DarcyTheme.pixelType.heading)
}
