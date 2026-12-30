package darcy.veterinary.presentation.desktop.newvisit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.application.FinderResult
import darcy.veterinary.application.OwnerService
import darcy.veterinary.application.PatientService
import darcy.veterinary.application.PetFinder
import darcy.veterinary.application.PetMatch
import darcy.veterinary.application.VisitService
import darcy.veterinary.domain.model.Owner
import darcy.veterinary.domain.model.Pet
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.AtOnce
import darcy.veterinary.presentation.desktop.LatestOnly
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.visit.VisitTime
import java.time.Clock
import java.time.LocalDate

enum class NewVisitStep { PET, WHEN, WHY }

/** Who the visit is for, as shown above the later steps. */
data class ChosenPet(
    val petName: String,
    val species: String,
    val breed: String?,
    val ownerName: String,
    val phone: String
)

/**
 * A new visit in three steps: which pet, when, and why.
 * Nothing is saved before [save], so a new owner and pet are checked together and written together.
 */
class NewVisitViewModel(
    private val finder: PetFinder,
    private val owners: OwnerService,
    private val patients: PatientService,
    private val visits: VisitService,
    /** Set when opened from a pet's page: that pet is chosen, and there is no step before the time. */
    private val petId: String? = null,
    clock: Clock = Clock.systemDefaultZone(),
    searching: SlowWork = AtOnce
) {
    private val search = LatestOnly(searching)

    /** What [results] are for, which is behind [query] while a search is out. */
    private var answered by mutableStateOf("")

    /** Whether the last answer was that the search failed, which may have come while a form was open. */
    private var searchFailed by mutableStateOf(false)

    /** Whether [results] are those of what is in the box. Nothing is picked from them while they are not. */
    private val resultsAreCurrent: Boolean
        get() = answered == query

    var step by mutableStateOf(NewVisitStep.PET)
        private set

    var message: UiMessage? by mutableStateOf(null)
        private set

    var query by mutableStateOf("")
        private set

    var results by mutableStateOf(FinderResult(emptyList(), emptyList()))
        private set

    /** The pet already on file, unless one is being added through the form. */
    private var picked: PetMatch? by mutableStateOf(null)

    var formOpen by mutableStateOf(false)
        private set

    /** The owner on file who gets the new pet, or null while the owner is new too. */
    var existingOwner: Owner? by mutableStateOf(null)
        private set

    var ownerForm by mutableStateOf(OwnerFormState())
        private set

    var petForm by mutableStateOf(PetFormState())
        private set

    /** Who already has the number typed for a new owner, until the user answers. */
    var phoneMatch: Owner? by mutableStateOf(null)
        private set

    /** The pets [phoneMatch] already has, so a returning one isn't entered twice. */
    var phoneMatchPets: List<Pet> by mutableStateOf(emptyList())
        private set

    var booking by mutableStateOf(false)
        private set

    /** The day and time of a booking. */
    val time = VisitTime(visits, clock)

    val today: LocalDate get() = time.today
    val date: LocalDate get() = time.date

    var visitType by mutableStateOf(VisitType.GENERAL)
        private set

    var reason by mutableStateOf("")
        private set

    var vet by mutableStateOf("")
        private set

    val knownVets: List<String> =
        runCatching { visits.knownVets() }.onFailure { Errors.note(it) }.getOrDefault(emptyList())

    private var touched by mutableStateOf(false)
    private var savedId: String? by mutableStateOf(null)

    /** What a save that failed halfway already wrote, so that trying again doesn't write it twice. */
    private var createdOwner: Owner? = null
    private var createdPet: Pet? = null

    /** The day of a saved booking. Null for someone who is here now. */
    var bookedDay: LocalDate? = null
        private set

    val hasUnsavedChanges: Boolean get() = touched && savedId == null

    val chosenPet: ChosenPet?
        get() = picked?.let { ChosenPet(it.petName, it.species, it.breed, it.ownerName, it.phone) }
            ?: if (formOpen) {
                ChosenPet(
                    petForm.name.trim(), petForm.storedSpecies, petForm.breed.trim(),
                    existingOwner?.fullName ?: ownerForm.name.trim(),
                    existingOwner?.phoneNumber ?: ownerForm.phone.trim()
                )
            } else {
                null
            }

    val warning: UiMessage?
        get() = UiMessage.TIME_TAKEN_WARNING.takeIf { booking && time.taken && step != NewVisitStep.PET }

    init {
        if (petId != null) {
            try {
                val pet = patients.getPet(petId)
                val owner = owners.getOwner(pet.ownerId)
                picked = PetMatch(pet.id, pet.name, pet.species, owner.fullName, owner.phoneNumber, pet.breed)
                step = NewVisitStep.WHEN
            } catch (error: Exception) {
                Errors.note(error)
                message = UiMessage.LOAD_FAILED_STAY
            }
        }
    }

    /** The clinic's breeds of one kind, to suggest. */
    fun breedsUsed(species: String): List<String> = patients.breedsToSuggest(species)

    /** Searching is not typing that could be lost. */
    fun changeQuery(text: String) {
        message = null
        phoneMatch = null
        query = text
        if (text.isBlank()) {
            search.drop()
            answer(text, Result.success(FinderResult(emptyList(), emptyList())))
        } else {
            search.run({ finder.search(text) }) { answer(text, it) }
        }
    }

    private fun answer(text: String, found: Result<FinderResult>) {
        answered = text
        searchFailed = found.isFailure
        results = found.getOrElse {
            Errors.note(it)
            // Said on the search only: a later step has its own messages.
            if (step == NewVisitStep.PET && !formOpen) message = UiMessage.LOAD_FAILED_STAY
            FinderResult(emptyList(), emptyList())
        }
    }

    /** Whether the search is done and found no pet. */
    val nothingFound: Boolean
        get() = query.isNotBlank() && resultsAreCurrent && !searchFailed &&
            results.pets.isEmpty() && results.ownersWithoutPets.isEmpty()

    fun choosePet(match: PetMatch) {
        if (!resultsAreCurrent) return
        edited()
        picked = match
        formOpen = false
        step = NewVisitStep.WHEN
    }

    fun startNewOwner() = openForm(null)

    fun startPetFor(owner: Owner) {
        if (resultsAreCurrent) openForm(owner)
    }

    fun changeOwner(form: OwnerFormState) {
        edited()
        ownerForm = form
    }

    fun changePet(form: PetFormState) {
        edited()
        petForm = form
    }

    fun acceptPhoneMatch() {
        val owner = phoneMatch ?: return
        edited()
        if (!petIsValid()) return
        picked = null
        existingOwner = owner
        step = NewVisitStep.WHEN
    }

    /** The pet was on file after all: it is used as it is, and the form saves nothing. */
    fun choosePhoneMatchPet(pet: Pet) {
        val owner = phoneMatch ?: return
        edited()
        picked = PetMatch(pet.id, pet.name, pet.species, owner.fullName, owner.phoneNumber, pet.breed)
        step = NewVisitStep.WHEN
    }

    fun declinePhoneMatch() {
        phoneMatch = null
    }

    fun changeBooking(book: Boolean) {
        edited()
        booking = book
        time.checkTaken()
    }

    fun changeDate(day: LocalDate) {
        edited()
        time.changeDate(day)
    }

    fun changeTime(text: String) {
        edited()
        time.changeText(text)
    }

    fun changeType(type: VisitType) {
        edited()
        visitType = type
    }

    fun changeReason(text: String) {
        edited()
        reason = text
    }

    fun changeVet(text: String) {
        edited()
        vet = text
    }

    /** Moves on from the form or from the time. */
    fun next() {
        message = null
        when (step) {
            NewVisitStep.PET -> if (formOpen && formIsValid()) {
                try {
                    if (!offerPhoneOwner()) {
                        picked = null
                        step = NewVisitStep.WHEN
                    }
                } catch (error: Exception) {
                    Errors.note(error)
                    message = UiMessage.LOAD_FAILED_STAY
                }
            }
            NewVisitStep.WHEN -> if (timeIsValid()) step = NewVisitStep.WHY
            NewVisitStep.WHY -> Unit
        }
    }

    /** One step back, keeping what was entered. False when there is nowhere to go back to. */
    fun back(): Boolean {
        message = null
        when {
            phoneMatch != null -> phoneMatch = null
            step == NewVisitStep.WHY -> step = NewVisitStep.WHEN
            step == NewVisitStep.WHEN && petId != null -> return false
            step == NewVisitStep.WHEN -> {
                step = NewVisitStep.PET
                // Back on the form, what it says counts again, not a pet picked from the offer.
                if (formOpen) picked = null
            }
            formOpen -> formOpen = false
            else -> return false
        }
        // Back on the search, a failure that was not said on a later page is found out again.
        if (searchFailed && step == NewVisitStep.PET && !formOpen) changeQuery(query)
        return true
    }

    /** Writes everything and returns the visit's ID, or null with the reason in [message] or [phoneMatch]. */
    fun save(): String? {
        savedId?.let { return it }
        message = null
        if (picked == null && !(formOpen && formIsValid())) {
            step = NewVisitStep.PET
            return null
        }
        if (!timeIsValid()) {
            step = NewVisitStep.WHEN
            return null
        }
        if (reason.isBlank()) {
            message = UiMessage.REASON_REQUIRED
            return null
        }
        return try {
            val petId = picked?.petId ?: saveNewPet() ?: return null
            val vetName = vet.trim().ifBlank { null }
            val visit = if (booking) {
                visits.book(petId, time.at!!, reason, visitType, vetName)
            } else {
                visits.startNow(petId, reason, visitType, vetName)
            }
            bookedDay = date.takeIf { booking }
            savedId = visit.id
            visit.id
        } catch (error: Exception) {
            Errors.note(error)
            message = UiMessage.UNEXPECTED
            null
        }
    }

    private fun openForm(owner: Owner?) {
        edited()
        picked = null
        existingOwner = owner
        formOpen = true
    }

    private fun edited() {
        touched = true
        message = null
        phoneMatch = null
    }

    private fun formIsValid(): Boolean {
        if (existingOwner == null) {
            message = ownerForm.validate()
            if (message != null) return false
        }
        return petIsValid()
    }

    private fun petIsValid(): Boolean {
        val problem = petForm.validate(today) ?: return true
        message = problem
        petForm = petForm.showing(problem)
        return false
    }

    /** OwnerService only compares the exact text, so a number written another way is looked up here. */
    private fun otherOwnerWithPhone(): Owner? {
        if (existingOwner != null) return null
        return finder.ownerByPhone(ownerForm.phone)?.takeIf { it.id != createdOwner?.id }
    }

    /** True when the typed number is on file, which puts its owner and their pets up as an offer. */
    private fun offerPhoneOwner(): Boolean {
        val owner = otherOwnerWithPhone() ?: return false
        phoneMatchPets = patients.listPetsByOwner(owner.id)
        phoneMatch = owner
        return true
    }

    private fun saveNewPet(): String? {
        val ownerId = existingOwner?.id ?: saveNewOwner() ?: return null
        val earlier = createdPet?.takeIf { it.ownerId == ownerId }
        val pet = if (earlier == null) patients.register(ownerId, petForm) else patients.update(earlier, petForm)
        createdPet = pet
        return pet.id
    }

    private fun saveNewOwner(): String? {
        if (offerPhoneOwner()) {
            step = NewVisitStep.PET
            return null
        }
        val earlier = createdOwner
        val owner = if (earlier == null) {
            owners.registerOwner(ownerForm.name, ownerForm.phone, ownerForm.email)
        } else {
            owners.updateOwner(earlier.id, ownerForm.name, ownerForm.phone, ownerForm.email)
        }
        createdOwner = owner
        return owner.id
    }

    private fun timeIsValid(): Boolean {
        if (!booking) return true
        // The day may have moved on since the time was chosen.
        time.checkTaken()
        message = time.problem()
        return message == null
    }
}
