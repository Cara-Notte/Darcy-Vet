package darcy.veterinary.presentation.desktop.newvisit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import darcy.veterinary.application.PatientService
import darcy.veterinary.domain.model.Pet
import darcy.veterinary.domain.model.PetSex
import darcy.veterinary.domain.model.Species
import darcy.veterinary.domain.model.breedSuggestions
import darcy.veterinary.presentation.desktop.components.BirthDateFields
import darcy.veterinary.presentation.desktop.components.parseBirthDate
import darcy.veterinary.presentation.desktop.components.Choices
import darcy.veterinary.presentation.desktop.components.FieldError
import darcy.veterinary.presentation.desktop.components.FieldLabel
import darcy.veterinary.presentation.desktop.components.IconChoice
import darcy.veterinary.presentation.desktop.components.LabeledField
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.SuggestField
import darcy.veterinary.presentation.desktop.components.ignoreSecondClick
import darcy.veterinary.presentation.desktop.components.opensAndCloses
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.pixel.animalPicture
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.formatWeight
import darcy.veterinary.presentation.desktop.text.parseWeight
import java.time.LocalDate

private const val OTHER = "OTHER"


data class OwnerFormState(val name: String = "", val phone: String = "", val email: String = "")

fun OwnerFormState.validate(): UiMessage? = when {
    name.isBlank() -> UiMessage.OWNER_NAME_REQUIRED
    phone.none(Char::isDigit) -> UiMessage.PHONE_REQUIRED
    else -> null
}

/** A pet as typed. [species] is the code of a [Species], unless [speciesIsOther]. */
data class PetFormState(
    val name: String = "",
    val species: String = "",
    val speciesIsOther: Boolean = false,
    val otherSpecies: String = "",
    val breed: String = "",
    val sex: PetSex? = null,
    val birthDay: String = "",
    val birthMonth: Int? = null,
    val birthYear: String = "",
    val weight: String = "",
    /** Separated by commas, as are [conditions]. */
    val allergies: String = "",
    val conditions: String = "",
    val showDetails: Boolean = false,
    /** A typed kind that the form was filled with. */
    val speciesOnFile: String? = null
) {
    /**
     * What is saved as the kind. A typed word for one of the 14 is saved as that one, but a kind that was left as it
     * was on file stays as it was.
     */
    val storedSpecies: String
        get() = when {
            !speciesIsOther -> species
            otherSpecies == speciesOnFile -> otherSpecies
            else -> Species.typedAs(otherSpecies)?.name ?: otherSpecies.trim()
        }

    fun weightKg(): Double? = parseWeight(weight)

    /** Null when nothing was entered, and also when what was entered is not a date. */
    fun dateOfBirth(): LocalDate? = parseBirthDate(birthDay, birthMonth, birthYear)

    fun allergyList(): List<String> = list(allergies)

    fun conditionList(): List<String> = list(conditions)

    private fun list(text: String) = text.split(',').map(String::trim).filter(String::isNotEmpty)
}

fun PetFormState.validate(today: LocalDate = LocalDate.now()): UiMessage? {
    val birth = dateOfBirth()
    val birthEntered = birthDay.isNotBlank() || birthMonth != null || birthYear.isNotBlank()
    return when {
        name.isBlank() -> UiMessage.PET_NAME_REQUIRED
        storedSpecies.isBlank() -> UiMessage.SPECIES_REQUIRED
        birthEntered && (birth == null || birth > today) -> UiMessage.BIRTH_DATE_INVALID
        weight.isNotBlank() && weightKg() == null -> UiMessage.WEIGHT_INVALID
        else -> null
    }
}

/** With the details open when [problem] is in them, so that the field to correct is on screen. */
internal fun PetFormState.showing(problem: UiMessage): PetFormState =
    if (problem == UiMessage.WEIGHT_INVALID || problem == UiMessage.BIRTH_DATE_INVALID) copy(showDetails = true)
    else this

/** A new pet for [ownerId], as typed in a form that has passed [validate]. */
internal fun PatientService.register(ownerId: String, form: PetFormState): Pet = with(form) {
    registerPet(
        ownerId, name, storedSpecies, breed,
        sex = sex, dateOfBirth = dateOfBirth(), weightKg = weightKg(),
        allergies = allergyList(), medicalConditions = conditionList()
    )
}

/** Writes a form that has passed [validate] over [pet]. The form has no age, so the stored one is kept. */
internal fun PatientService.update(pet: Pet, form: PetFormState): Pet = with(form) {
    updatePet(
        pet.id, name, storedSpecies, breed,
        age = pet.age, sex = sex, dateOfBirth = dateOfBirth(), weightKg = weightKg(),
        allergies = allergyList(), medicalConditions = conditionList()
    )
}

/** The form filled with a pet on file. A species that is not one of the choices is kept as it was typed. */
fun Pet.toFormState(strings: Strings = IndonesianStrings): PetFormState {
    val known = Species.of(species) != null
    return PetFormState(
        name = name,
        species = if (known) species else "",
        speciesIsOther = !known,
        otherSpecies = if (known) "" else species,
        speciesOnFile = species.takeUnless { known },
        breed = breed.orEmpty(),
        sex = sex,
        birthDay = dateOfBirth?.dayOfMonth?.toString().orEmpty(),
        birthMonth = dateOfBirth?.monthValue,
        birthYear = dateOfBirth?.year?.toString().orEmpty(),
        weight = weightKg?.let(strings::formatWeight).orEmpty(),
        allergies = allergies.joinToString(", "),
        conditions = medicalConditions.joinToString(", ")
    )
}

/** The clinic's breeds of one kind, to suggest. None when they can't be read, as anything can be typed. */
internal fun PatientService.breedsToSuggest(species: String): List<String> =
    if (species.isBlank()) emptyList()
    else runCatching { breedsUsed(species) }.onFailure { Errors.note(it) }.getOrDefault(emptyList())

/** Wide enough for five pictures of animals beside each other. */
internal val PetFormWidth = 700.dp

/**
 * The fields of a pet. Only the name and kind are required; sex and the rest are under one button.
 * [usedBreeds] are the clinic's own breeds of a kind. [error] marks its field. [extraDetails] is shown with the details.
 */
@Composable
fun PetFormFields(
    state: PetFormState,
    onChange: (PetFormState) -> Unit,
    usedBreeds: (String) -> List<String>,
    error: UiMessage? = null,
    extraDetails: @Composable () -> Unit = {}
) {
    val strings = LocalStrings.current
    fun problem(field: UiMessage) = error?.takeIf { it == field }?.let(strings::message)
    val kind = state.storedSpecies
    val used = remember(kind) { usedBreeds(kind) }
    // Choosing Lainnya takes the keyboard to its box.
    var toKindBox by remember { mutableIntStateOf(0) }
    val kindBox = remember { FocusRequester() }
    LaunchedEffect(toKindBox) { if (toKindBox > 0) kindBox.requestFocus() }

    // The box under Lainnya comes, goes or takes the keyboard, and each can move the pictures under the mouse.
    val shown = { state.speciesIsOther to toKindBox }
    Column(Modifier.ignoreSecondClick(shown), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        LabeledField(
            strings.petName, state.name, { onChange(state.copy(name = it)) },
            error = problem(UiMessage.PET_NAME_REQUIRED)
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(strings.speciesLabel)
            IconChoice(
                options = Species.entries.map { it.name } + OTHER,
                selected = if (state.speciesIsOther) OTHER else state.species.takeIf { it.isNotEmpty() },
                // Anything that is not one of the kinds has the paw.
                picture = ::animalPicture,
                label = { if (it == OTHER) strings.speciesOther else strings.species(it) },
                onSelect = {
                    if (it == OTHER) toKindBox++
                    onChange(
                        if (it == OTHER) state.copy(speciesIsOther = true)
                        else state.copy(species = it, speciesIsOther = false)
                    )
                }
            )
            if (!state.speciesIsOther) problem(UiMessage.SPECIES_REQUIRED)?.let { FieldError(it) }
        }
        if (state.speciesIsOther) {
            LabeledField(
                strings.otherSpeciesLabel, state.otherSpecies, { onChange(state.copy(otherSpecies = it)) },
                error = problem(UiMessage.SPECIES_REQUIRED), focus = kindBox
            )
        }
        SuggestField(
            strings.breed, state.breed, breedSuggestions(kind, state.breed, used),
            onChange = { onChange(state.copy(breed = it)) }
        )
        QuietButton(
            if (state.showDetails) strings.hideDetails else strings.moreDetails,
            opensAndCloses { onChange(state.copy(showDetails = !state.showDetails)) }
        )
        if (state.showDetails) {
            extraDetails()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel(strings.sexLabel)
                Choices(
                    options = PetSex.entries,
                    selected = state.sex,
                    label = strings::sex,
                    // Picking the chosen one again takes the answer back.
                    onSelect = { onChange(state.copy(sex = it.takeIf { sex -> sex != state.sex })) },
                    focusOn = null, focus = null, takesBack = true
                )
            }
            BirthDateFields(
                state.birthDay, state.birthMonth, state.birthYear,
                { day, month, year -> onChange(state.copy(birthDay = day, birthMonth = month, birthYear = year)) },
                problem(UiMessage.BIRTH_DATE_INVALID)
            )
            LabeledField(
                strings.weightLabel, state.weight, { onChange(state.copy(weight = it)) },
                error = problem(UiMessage.WEIGHT_INVALID)
            )
            LabeledField(strings.allergies, state.allergies, { onChange(state.copy(allergies = it)) })
            LabeledField(strings.conditions, state.conditions, { onChange(state.copy(conditions = it)) })
        }
    }
}
