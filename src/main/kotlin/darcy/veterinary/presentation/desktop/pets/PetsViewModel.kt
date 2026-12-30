package darcy.veterinary.presentation.desktop.pets

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.application.FinderResult
import darcy.veterinary.application.OwnerService
import darcy.veterinary.application.PatientService
import darcy.veterinary.application.PetFinder
import darcy.veterinary.application.normalizePhone
import darcy.veterinary.domain.model.Owner
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.AtOnce
import darcy.veterinary.presentation.desktop.LatestOnly
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.newvisit.OwnerFormState
import darcy.veterinary.presentation.desktop.newvisit.PetFormState
import darcy.veterinary.presentation.desktop.newvisit.breedsToSuggest
import darcy.veterinary.presentation.desktop.newvisit.register
import darcy.veterinary.presentation.desktop.newvisit.showing
import darcy.veterinary.presentation.desktop.newvisit.validate
import darcy.veterinary.presentation.desktop.text.UiMessage
import java.time.Clock
import java.time.LocalDate

/** Writes a corrected [owner], or returns why not. */
internal fun OwnerService.correct(owner: Owner, form: OwnerFormState): UiMessage? {
    // A number left as it was is not checked at all, so that an older entry never blocks correcting a name.
    val unchanged = form.phone.trim() == owner.phoneNumber.trim()
    form.validate()?.takeUnless { unchanged && it == UiMessage.PHONE_REQUIRED }?.let { return it }
    if (!unchanged) {
        val number = normalizePhone(form.phone)
        val others = listOwners().filter { it.id != owner.id }
        // The same number written another way is the owner's own. Typed exactly like another's, it is not.
        val taken = others.any { it.phoneNumber == form.phone.trim() } ||
            number != normalizePhone(owner.phoneNumber) && others.any { normalizePhone(it.phoneNumber) == number }
        if (taken) return UiMessage.PHONE_TAKEN
    }
    updateOwner(owner.id, form.name, form.phone, form.email)
    return null
}

/**
 * The search over owners and pets, and for an owner without a pet, who has no page of their own:
 * the form that gives them their first one and the form that corrects them.
 */
class PetsViewModel(
    private val finder: PetFinder,
    private val owners: OwnerService,
    private val patients: PatientService,
    private val clock: Clock = Clock.systemDefaultZone(),
    searching: SlowWork = AtOnce
) {
    private val search = LatestOnly(searching)
    var query by mutableStateOf("")
        private set

    var results by mutableStateOf(FinderResult(emptyList(), emptyList()))
        private set

    /** What [results] are for, which is behind [query] while a search is out. */
    private var answered by mutableStateOf("")

    /** Whether the last answer was that the search failed, which may have come while a form was open. */
    private var searchFailed by mutableStateOf(false)

    /** Whether [results] are those of what is in the box. Nothing is picked from them while they are not. */
    val resultsAreCurrent: Boolean
        get() = answered == query

    var message: UiMessage? by mutableStateOf(null)
        private set

    /** Who the new pet is for. Null while searching. */
    var owner: Owner? by mutableStateOf(null)
        private set

    var petForm by mutableStateOf(PetFormState())
        private set

    /** The owner being corrected. */
    var editing: Owner? by mutableStateOf(null)
        private set

    var ownerForm by mutableStateOf(OwnerFormState())
        private set

    /** The owner form as it was opened, to tell whether anything was typed. */
    private var openedOwner = OwnerFormState()

    var pendingDiscard by mutableStateOf(false)
        private set

    private var savedId: String? by mutableStateOf(null)

    /** Not while a search is out, or after a failed one: nothing is known then about what there is. */
    val nothingFound: Boolean
        get() = query.isNotBlank() && resultsAreCurrent && !searchFailed && message == null &&
            results.pets.isEmpty() && results.ownersWithoutPets.isEmpty()

    val hasUnsavedChanges: Boolean
        get() = (owner != null && savedId == null && petForm.copy(showDetails = false) != PetFormState()) ||
            (editing != null && ownerForm != openedOwner)

    /** The clinic's breeds of one kind, to suggest. */
    fun breedsUsed(species: String): List<String> = patients.breedsToSuggest(species)

    fun changeQuery(text: String) {
        query = text
        message = null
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
            // Said on the search only: a form has its own messages.
            if (owner == null && editing == null) message = UiMessage.LOAD_FAILED
            FinderResult(emptyList(), emptyList())
        }
    }

    /** Searches before going on, for what has to be read right after. */
    private fun searchNow(text: String) {
        search.drop()
        query = text
        message = null
        answer(text, runCatching { finder.search(text) })
    }

    /** Searches again on coming back, as things may have changed since. */
    fun refresh() {
        if (owner == null && editing == null && query.isNotBlank()) changeQuery(query)
    }

    fun startPetFor(owner: Owner) {
        if (!resultsAreCurrent) return
        message = null
        petForm = PetFormState()
        savedId = null
        this.owner = owner
    }

    fun editOwner(owner: Owner) {
        if (!resultsAreCurrent) return
        message = null
        openedOwner = OwnerFormState(owner.fullName, owner.phoneNumber, owner.email.orEmpty())
        ownerForm = openedOwner
        editing = owner
    }

    fun changeOwner(form: OwnerFormState) {
        message = null
        ownerForm = form
    }

    /** Saves the corrected owner and returns to the results, or stays with the reason in [message]. */
    fun saveOwner() {
        val owner = editing ?: return
        if (ownerForm == openedOwner) return discard()
        message = try {
            owners.correct(owner, ownerForm)
        } catch (error: Exception) {
            Errors.note(error)
            UiMessage.UNEXPECTED
        }
        if (message != null) return
        editing = null
        showCorrected(owner.id)
    }

    fun changePet(form: PetFormState) {
        message = null
        petForm = form
    }

    /** Registers the pet and returns its ID, or null with the reason in [message]. */
    fun save(): String? {
        savedId?.let { return it }
        val ownerId = owner?.id ?: return null
        message = petForm.validate(LocalDate.now(clock))
        message?.let {
            petForm = petForm.showing(it)
            return null
        }
        return try {
            patients.register(ownerId, petForm).id.also { savedId = it }
        } catch (error: Exception) {
            Errors.note(error)
            message = UiMessage.UNEXPECTED
            null
        }
    }

    /** Back to the search, asking first when something was typed. */
    fun closeForm() {
        if (hasUnsavedChanges) pendingDiscard = true else discard()
    }

    fun discard() {
        pendingDiscard = false
        owner = null
        editing = null
        petForm = PetFormState()
        message = null
        // Back on the search, a failure that was not said on the form is found out again.
        if (searchFailed) changeQuery(query)
    }

    fun keepTyping() {
        pendingDiscard = false
    }

    /** Searches again. An owner whose new details no longer match is searched for by their new name. */
    private fun showCorrected(ownerId: String) {
        searchNow(query)
        if (message != null) return
        if (results.ownersWithoutPets.none { it.id == ownerId }) {
            val name = try {
                owners.getOwner(ownerId).fullName
            } catch (error: Exception) {
                Errors.note(error)
                message = UiMessage.LOAD_FAILED
                return
            }
            searchNow(name)
        }
        if (message == null) message = UiMessage.SAVED
    }
}
