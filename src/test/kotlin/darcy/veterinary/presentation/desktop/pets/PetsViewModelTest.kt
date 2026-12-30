package darcy.veterinary.presentation.desktop.pets

import darcy.veterinary.repository.OwnerRepository
import darcy.veterinary.domain.model.Owner
import darcy.veterinary.application.OwnerService
import darcy.veterinary.application.PetFinder
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.domain.model.Pet
import darcy.veterinary.presentation.desktop.newvisit.PetFormState
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.today.TodayFixture
import darcy.veterinary.repository.PetRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class FaultyPets(private val real: PetRepository) : PetRepository by real {
    var refuses = false
    override fun save(pet: Pet): Pet {
        check(!refuses) { "disk full" }
        return real.save(pet)
    }
}

class PetsViewModelTest {
    private lateinit var storedPets: FaultyPets
    private val fixture = TodayFixture(wrapPets = { real -> FaultyPets(real).also { storedPets = it } })
    private val viewModel = PetsViewModel(
        PetFinder(fixture.owners, fixture.patients), fixture.owners, fixture.patients, fixture.clock
    )

    private fun sari() = fixture.owners.registerOwner("Sari Dewi", "0813999888")

    private fun startForSari() {
        val owner = sari()
        viewModel.changeQuery("sari")
        viewModel.startPetFor(owner)
    }

    /** A search that waits for the test to let it run. */
    private val held = mutableListOf<() -> Unit>()
    private val slow = PetsViewModel(
        PetFinder(fixture.owners, fixture.patients), fixture.owners, fixture.patients, fixture.clock,
        SlowWork({ held += it }, { it() })
    )

    @Test
    fun `typing does not wait for the search, and nothing is said to be missing before it is done`() {
        slow.changeQuery("milo")

        assertEquals("milo", slow.query)
        assertEquals(emptyList(), slow.results.pets)
        assertFalse(slow.nothingFound)

        held.single()()
        assertEquals(listOf("Milo"), slow.results.pets.map { it.petName })
    }

    @Test
    fun `an older answer never replaces a newer one`() {
        fixture.patients.registerPet(fixture.milo.ownerId, "Coco", "CAT")
        slow.changeQuery("milo")
        slow.changeQuery("coco")

        held[1]()
        held[0]()

        assertEquals(listOf("Coco"), slow.results.pets.map { it.petName })
    }

    @Test
    fun `an answer for a box that has been emptied is dropped`() {
        slow.changeQuery("milo")
        slow.changeQuery("")

        held.single()()

        assertEquals(emptyList(), slow.results.pets)
    }

    @Test
    fun `an old row can't start a pet or a correction while a search is out`() {
        val owner = sari()
        slow.changeQuery("sari")
        held.removeAt(0)()
        slow.changeQuery("saridewi")

        slow.startPetFor(owner)
        assertNull(slow.owner)
        slow.editOwner(owner)
        assertNull(slow.editing)

        held.removeAt(0)()
        slow.changeQuery("sari")
        held.removeAt(0)()
        slow.editOwner(owner)
        assertEquals(owner, slow.editing)
    }

    @Test
    fun `a search that failed while a form was open is made again, and never reads as no matches`() {
        var failing = false
        val owners = OwnerService(object : OwnerRepository by fixture.ownerStore {
            override fun findAll(): List<Owner> = if (failing) error("locked") else fixture.ownerStore.findAll()
        })
        val viewModel = PetsViewModel(
            PetFinder(owners, fixture.patients), owners, fixture.patients, fixture.clock,
            SlowWork({ held += it }, { it() })
        )
        val owner = sari()
        viewModel.changeQuery("sari")
        held.removeAt(0)()
        viewModel.editOwner(owner)
        // Coming back to the page while the form is open, with the store failing.
        failing = true
        viewModel.changeQuery("sari")
        held.removeAt(0)()

        viewModel.closeForm()

        assertFalse(viewModel.nothingFound, "Before the second search is done")
        held.removeAt(0)()
        assertFalse(viewModel.nothingFound)
        assertEquals(UiMessage.LOAD_FAILED, viewModel.message)

        failing = false
        viewModel.changeQuery("sari")
        held.removeAt(0)()
        assertEquals(listOf(owner), viewModel.results.ownersWithoutPets)
    }

    @Test
    fun `search lists pets, and owners without pets`() {
        val owner = sari()

        viewModel.changeQuery("milo")
        assertEquals(listOf("Milo"), viewModel.results.pets.map { it.petName })
        assertFalse(viewModel.nothingFound)

        viewModel.changeQuery("sari")
        assertEquals(listOf(owner), viewModel.results.ownersWithoutPets)
        assertFalse(viewModel.nothingFound)
    }

    @Test
    fun `nothing is reported missing before something is typed`() {
        assertFalse(viewModel.nothingFound)

        viewModel.changeQuery("  ")
        assertFalse(viewModel.nothingFound)

        viewModel.changeQuery("zzz")
        assertTrue(viewModel.nothingFound)
    }

    @Test
    fun `adding a pet to an owner registers it for them`() {
        startForSari()
        viewModel.changePet(PetFormState(name = "Coco", species = "CAT", weight = "4,5"))

        val id = assertNotNull(viewModel.save())

        val pet = fixture.patients.getPet(id)
        assertEquals("Coco" to "CAT", pet.name to pet.species)
        assertEquals(4.5, pet.weightKg)
        assertEquals("Sari Dewi", fixture.owners.getOwner(pet.ownerId).fullName)
        assertFalse(viewModel.hasUnsavedChanges)
        assertEquals(id, viewModel.save())
        assertEquals(2, fixture.patients.listPets().size)
    }

    @Test
    fun `a pet with something missing is not saved`() {
        startForSari()

        assertNull(viewModel.save())
        assertEquals(UiMessage.PET_NAME_REQUIRED, viewModel.message)

        viewModel.changePet(PetFormState(name = "Coco", species = "CAT", weight = "berat"))
        assertNull(viewModel.save())
        assertEquals(UiMessage.WEIGHT_INVALID, viewModel.message)
        assertTrue(viewModel.petForm.showDetails)
        assertEquals(1, fixture.patients.listPets().size)
    }

    @Test
    fun `a failed save keeps what was typed`() {
        startForSari()
        viewModel.changePet(PetFormState(name = "Coco", species = "CAT"))
        storedPets.refuses = true

        assertNull(viewModel.save())

        assertEquals(UiMessage.UNEXPECTED, viewModel.message)
        assertEquals("Coco", viewModel.petForm.name)
        assertTrue(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `leaving a filled form asks first`() {
        startForSari()
        viewModel.changePet(PetFormState(name = "Coco"))

        viewModel.closeForm()
        assertTrue(viewModel.pendingDiscard)
        viewModel.keepTyping()
        assertNotNull(viewModel.owner)

        viewModel.closeForm()
        viewModel.discard()
        assertNull(viewModel.owner)
        assertFalse(viewModel.hasUnsavedChanges)
        assertEquals("sari", viewModel.query)
    }

    private fun editSari(): String {
        val owner = sari()
        viewModel.changeQuery("sari")
        viewModel.editOwner(owner)
        return owner.id
    }

    @Test
    fun `an owner without pets can be corrected from the results`() {
        val id = editSari()
        assertFalse(viewModel.hasUnsavedChanges)

        viewModel.changeOwner(viewModel.ownerForm.copy(name = "Sari D.", phone = "0811000111", email = "s@x.id"))
        assertTrue(viewModel.hasUnsavedChanges)
        viewModel.saveOwner()

        val saved = fixture.owners.getOwner(id)
        assertEquals(listOf("Sari D.", "0811000111", "s@x.id"), listOf(saved.fullName, saved.phoneNumber, saved.email))
        assertNull(viewModel.editing)
        assertFalse(viewModel.hasUnsavedChanges)
        assertEquals(UiMessage.SAVED, viewModel.message)
        assertEquals("sari", viewModel.query)
        assertEquals(listOf(saved), viewModel.results.ownersWithoutPets)
    }

    @Test
    fun `an owner renamed away from the search is still in the results`() {
        val id = editSari()
        viewModel.changeOwner(viewModel.ownerForm.copy(name = "Dewi Lestari"))

        viewModel.saveOwner()

        assertEquals("Dewi Lestari", viewModel.query)
        assertEquals(listOf(id), viewModel.results.ownersWithoutPets.map { it.id })
    }

    @Test
    fun `another owner's phone number is refused from the results too`() {
        val id = editSari()
        viewModel.changeOwner(viewModel.ownerForm.copy(phone = "+62 812 345 678"))

        viewModel.saveOwner()

        assertEquals(UiMessage.PHONE_TAKEN, viewModel.message)
        assertNotNull(viewModel.editing)
        assertEquals("+62 812 345 678", viewModel.ownerForm.phone)
        assertEquals("0813999888", fixture.owners.getOwner(id).phoneNumber)
    }

    @Test
    fun `leaving an edited owner asks first`() {
        val id = editSari()
        viewModel.changeOwner(viewModel.ownerForm.copy(name = "Lain"))

        viewModel.closeForm()
        assertTrue(viewModel.pendingDiscard)
        viewModel.keepTyping()
        assertNotNull(viewModel.editing)

        viewModel.closeForm()
        viewModel.discard()
        assertNull(viewModel.editing)
        assertFalse(viewModel.hasUnsavedChanges)
        assertEquals("Sari Dewi", fixture.owners.getOwner(id).fullName)
    }

    @Test
    fun `an untouched form closes at once`() {
        startForSari()

        viewModel.closeForm()

        assertFalse(viewModel.pendingDiscard)
        assertNull(viewModel.owner)
    }

    @Test
    fun `a new pet is offered the clinic's breeds of its kind only`() {
        val owner = fixture.owners.listOwners().single()
        fixture.patients.registerPet(owner.id, "Bruno", "DOG", breed = "Pomsky")
        fixture.patients.registerPet(owner.id, "Coco", "CAT", breed = "Anggora")

        assertEquals(listOf("Pomsky"), viewModel.breedsUsed("DOG"))
        assertEquals(emptyList(), viewModel.breedsUsed(""))
    }
}
