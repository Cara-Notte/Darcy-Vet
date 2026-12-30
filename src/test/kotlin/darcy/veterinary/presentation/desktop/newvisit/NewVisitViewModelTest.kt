package darcy.veterinary.presentation.desktop.newvisit

import darcy.veterinary.repository.OwnerRepository
import darcy.veterinary.domain.model.Owner
import darcy.veterinary.application.OwnerService
import darcy.veterinary.application.PetFinder
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.domain.model.Appointment
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.Pet
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.today.TodayFixture
import darcy.veterinary.repository.AppointmentRepository
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val TODAY: LocalDate = LocalDate.of(2026, 12, 24)

/** Refuses the next save while [failing] is true. */
private class Faulty(private val real: AppointmentRepository) : AppointmentRepository by real {
    var failing = false
    override fun save(appointment: Appointment): Appointment {
        check(!failing) { "disk full" }
        return real.save(appointment)
    }
}

class NewVisitViewModelTest {
    private lateinit var faulty: Faulty
    private val fixture = TodayFixture { real -> Faulty(real).also { faulty = it } }
    private val finder = PetFinder(fixture.owners, fixture.patients)

    private fun viewModel(petId: String? = null) =
        NewVisitViewModel(finder, fixture.owners, fixture.patients, fixture.visits, petId, fixture.clock)

    private fun NewVisitViewModel.fillNewOwner(
        owner: OwnerFormState = OwnerFormState("Ibu Sari", "0813 555 111"),
        pet: PetFormState = PetFormState(name = "Coco", species = "CAT")
    ) {
        startNewOwner()
        changeOwner(owner)
        changePet(pet)
    }

    private fun NewVisitViewModel.saveWithReason(reason: String = "Batuk"): String? {
        changeReason(reason)
        return save()
    }

    private fun petNamed(name: String): Pet = fixture.patients.listPets().single { it.name == name }

    private fun assertNothingSaved() {
        assertEquals(1, fixture.owners.listOwners().size)
        assertEquals(1, fixture.patients.listPets().size)
        assertEquals(0, fixture.stored.findAll().size)
    }

    @Test
    fun `an old row picks nothing while a search is out, and a failed search is not no matches`() {
        val held = mutableListOf<() -> Unit>()
        var failing = false
        val owners = OwnerService(object : OwnerRepository by fixture.ownerStore {
            override fun findAll(): List<Owner> = if (failing) error("locked") else fixture.ownerStore.findAll()
        })
        val viewModel = NewVisitViewModel(
            PetFinder(owners, fixture.patients), owners, fixture.patients, fixture.visits, null, fixture.clock,
            SlowWork({ held += it }, { it() })
        )
        viewModel.changeQuery("milo")
        held.removeAt(0)()
        val old = viewModel.results.pets.single()
        val owner = fixture.owners.listOwners().single()
        viewModel.changeQuery("zzz")

        viewModel.choosePet(old)
        viewModel.startPetFor(owner)
        assertEquals(NewVisitStep.PET, viewModel.step)
        assertFalse(viewModel.formOpen)

        // The search fails while a form is open.
        viewModel.startNewOwner()
        failing = true
        held.removeAt(0)()
        viewModel.back()

        assertFalse(viewModel.nothingFound)
        held.removeAt(0)()
        assertEquals(UiMessage.LOAD_FAILED_STAY, viewModel.message)
        assertFalse(viewModel.nothingFound)
    }

    @Test
    fun `the search does not hold up typing, and an older answer never replaces a newer one`() {
        val held = mutableListOf<() -> Unit>()
        val viewModel = NewVisitViewModel(
            finder, fixture.owners, fixture.patients, fixture.visits, null, fixture.clock,
            SlowWork({ held += it }, { it() })
        )

        viewModel.changeQuery("zzz")
        assertFalse(viewModel.nothingFound, "Not before the search is done")
        viewModel.changeQuery("milo")
        held[1]()
        held[0]()

        assertEquals("milo", viewModel.query)
        assertEquals(listOf("Milo"), viewModel.results.pets.map { it.petName })
        assertFalse(viewModel.nothingFound)
    }

    @Test
    fun `a new owner and pet with only the four required fields wait at once`() {
        val viewModel = viewModel()
        viewModel.fillNewOwner()
        viewModel.next()
        assertEquals(NewVisitStep.WHEN, viewModel.step)
        viewModel.next()
        assertEquals(NewVisitStep.WHY, viewModel.step)

        val id = assertNotNull(viewModel.saveWithReason())

        val visit = fixture.visits.get(id).appointment
        assertEquals(AppointmentStatus.WAITING, visit.status)
        assertEquals("Batuk", visit.reason)
        assertEquals(petNamed("Coco").id, visit.petId)
        assertEquals("Ibu Sari", fixture.owners.getOwner(petNamed("Coco").ownerId).fullName)
        assertNull(viewModel.bookedDay)
        assertFalse(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `each missing required field is named and nothing is saved`() {
        val owner = OwnerFormState("Ibu Sari", "0813555111")
        val pet = PetFormState(name = "Coco", species = "CAT")
        listOf(
            Triple(owner.copy(name = " "), pet, UiMessage.OWNER_NAME_REQUIRED),
            Triple(owner.copy(phone = ""), pet, UiMessage.PHONE_REQUIRED),
            Triple(owner.copy(phone = "-"), pet, UiMessage.PHONE_REQUIRED),
            Triple(owner, pet.copy(name = ""), UiMessage.PET_NAME_REQUIRED),
            Triple(owner, pet.copy(species = ""), UiMessage.SPECIES_REQUIRED),
            Triple(owner, pet.copy(speciesIsOther = true, species = "CAT", otherSpecies = " "), UiMessage.SPECIES_REQUIRED)
        ).forEach { (ownerForm, petForm, expected) ->
            val viewModel = viewModel()
            viewModel.fillNewOwner(ownerForm, petForm)
            viewModel.next()

            assertEquals(expected, viewModel.message)
            assertEquals(NewVisitStep.PET, viewModel.step)
            assertNull(viewModel.saveWithReason())
            assertNothingSaved()
        }
    }

    @Test
    fun `the reason is required`() {
        val viewModel = viewModel(fixture.milo.id)
        viewModel.next()

        assertNull(viewModel.saveWithReason("  "))

        assertEquals(UiMessage.REASON_REQUIRED, viewModel.message)
        assertNothingSaved()
    }

    @Test
    fun `a phone written another way offers its owner, who gets the pet and no twin`() {
        val viewModel = viewModel()
        viewModel.fillNewOwner(owner = OwnerFormState("Budi", "+62 812-345-678"))
        viewModel.next()

        assertEquals("Budi Santoso", viewModel.phoneMatch?.fullName)
        assertEquals(NewVisitStep.PET, viewModel.step)
        assertNull(viewModel.saveWithReason())
        assertNothingSaved()

        viewModel.acceptPhoneMatch()
        assertEquals(NewVisitStep.WHEN, viewModel.step)
        assertNotNull(viewModel.saveWithReason())

        assertEquals(1, fixture.owners.listOwners().size)
        assertEquals(fixture.milo.ownerId, petNamed("Coco").ownerId)
    }

    @Test
    fun `the offer lists the owner's pets, and picking one saves nothing new`() {
        val viewModel = viewModel()
        viewModel.fillNewOwner(
            owner = OwnerFormState("Budi", "+62 812-345-678"),
            pet = PetFormState(name = "milo", species = "CAT")
        )
        viewModel.next()
        assertEquals(listOf(fixture.milo), viewModel.phoneMatchPets)

        viewModel.choosePhoneMatchPet(fixture.milo)

        assertEquals(NewVisitStep.WHEN, viewModel.step)
        assertNull(viewModel.phoneMatch)
        assertEquals("Milo", viewModel.chosenPet?.petName)
        assertEquals("Budi Santoso", viewModel.chosenPet?.ownerName)
        assertNothingSaved()
        viewModel.next()
        val id = assertNotNull(viewModel.saveWithReason())
        assertEquals(fixture.milo.id, fixture.visits.get(id).appointment.petId)
        assertEquals(1, fixture.owners.listOwners().size)
        assertEquals(1, fixture.patients.listPets().size)
    }

    @Test
    fun `going back after picking a pet returns to the form, which then counts again`() {
        val viewModel = viewModel()
        viewModel.fillNewOwner(owner = OwnerFormState("Budi", "0812345678"))
        viewModel.next()
        viewModel.choosePhoneMatchPet(fixture.milo)

        viewModel.back()
        assertEquals(NewVisitStep.PET, viewModel.step)
        assertTrue(viewModel.formOpen)
        assertEquals("Coco", viewModel.chosenPet?.petName)

        viewModel.next()
        viewModel.acceptPhoneMatch()
        assertNotNull(viewModel.saveWithReason())
        assertEquals(fixture.milo.ownerId, petNamed("Coco").ownerId)
    }

    @Test
    fun `back from the offer returns to the form`() {
        val viewModel = viewModel()
        viewModel.fillNewOwner(owner = OwnerFormState("Budi", "0812345678"))
        viewModel.next()

        assertTrue(viewModel.back())

        assertNull(viewModel.phoneMatch)
        assertTrue(viewModel.formOpen)
    }

    @Test
    fun `changing the number takes the offer back`() {
        val viewModel = viewModel()
        viewModel.fillNewOwner(owner = OwnerFormState("Budi", "0812345678"))
        viewModel.next()

        viewModel.changeOwner(viewModel.ownerForm.copy(phone = "0899"))
        assertNull(viewModel.phoneMatch)
        viewModel.next()

        assertNotNull(viewModel.saveWithReason())
        assertEquals(2, fixture.owners.listOwners().size)
    }

    @Test
    fun `a number taken while the form was open is offered at save`() {
        val viewModel = viewModel()
        viewModel.fillNewOwner()
        viewModel.next()
        fixture.owners.registerOwner("Someone Else", "+62813555111")

        assertNull(viewModel.saveWithReason())

        assertEquals(NewVisitStep.PET, viewModel.step)
        assertEquals("Someone Else", viewModel.phoneMatch?.fullName)
        assertEquals(1, fixture.patients.listPets().size)
    }

    @Test
    fun `an owner found without pets can be given one`() {
        val sari = fixture.owners.registerOwner("Sari Dewi", "0813000000")
        val viewModel = viewModel()
        viewModel.changeQuery("sari")
        assertEquals(listOf(sari), viewModel.results.ownersWithoutPets)

        viewModel.startPetFor(sari)
        viewModel.changePet(PetFormState(name = "Bruno", species = "DOG"))
        viewModel.next()

        assertNotNull(viewModel.saveWithReason())
        assertEquals(sari.id, petNamed("Bruno").ownerId)
        assertEquals(2, fixture.owners.listOwners().size)
    }

    @Test
    fun `a searched pet goes on to the time`() {
        val viewModel = viewModel()
        viewModel.changeQuery("milo")

        viewModel.choosePet(viewModel.results.pets.single())

        assertEquals(NewVisitStep.WHEN, viewModel.step)
        assertEquals("Milo", viewModel.chosenPet?.petName)
    }

    @Test
    fun `booking a taken time warns and still saves`() {
        fixture.visit("2026-12-24T09:00")
        val viewModel = viewModel(fixture.milo.id)
        viewModel.changeBooking(true)
        viewModel.changeTime("9.00")

        assertEquals(UiMessage.TIME_TAKEN_WARNING, viewModel.warning)
        viewModel.next()
        val id = assertNotNull(viewModel.saveWithReason())

        assertEquals(AppointmentStatus.SCHEDULED, fixture.visits.get(id).appointment.status)
        assertEquals(TODAY, viewModel.bookedDay)
    }

    @Test
    fun `a booked time must be given, readable and not past`() {
        val viewModel = viewModel(fixture.milo.id)
        viewModel.changeBooking(true)
        listOf("" to UiMessage.TIME_REQUIRED, "25:00" to UiMessage.TIME_INVALID, "07:45" to UiMessage.TIME_PASSED)
            .forEach { (typed, expected) ->
                viewModel.changeTime(typed)
                viewModel.next()

                assertEquals(expected, viewModel.message, typed)
                assertEquals(NewVisitStep.WHEN, viewModel.step)
                assertNull(viewModel.saveWithReason())
                assertEquals(0, fixture.stored.findAll().size)
            }
    }

    @Test
    fun `a time that passes before saving is refused`() {
        val viewModel = viewModel(fixture.milo.id)
        viewModel.changeBooking(true)
        viewModel.changeTime("08:15")
        viewModel.next()
        fixture.clock.set("2026-12-24T08:30")

        assertNull(viewModel.saveWithReason())

        assertEquals(NewVisitStep.WHEN, viewModel.step)
        assertEquals(UiMessage.TIME_PASSED, viewModel.message)
    }

    @Test
    fun `offered times run from 7 to 21, without those passed today`() {
        fixture.clock.set("2026-12-24T09:10")
        val viewModel = viewModel(fixture.milo.id)

        assertEquals(LocalTime.of(9, 15), viewModel.time.choices.first())
        assertEquals(LocalTime.of(21, 0), viewModel.time.choices.last())

        viewModel.changeDate(TODAY.plusDays(1))
        assertEquals(LocalTime.of(7, 0), viewModel.time.choices.first())
        assertEquals(57, viewModel.time.choices.size)
    }

    @Test
    fun `now ignores the chosen day and time`() {
        val viewModel = viewModel(fixture.milo.id)
        viewModel.changeBooking(true)
        viewModel.changeDate(TODAY.plusDays(3))
        viewModel.changeTime("25:00")
        viewModel.changeBooking(false)
        viewModel.next()

        val id = assertNotNull(viewModel.saveWithReason())

        assertEquals(LocalDateTime.parse("2026-12-24T08:00"), fixture.visits.get(id).appointment.scheduledAt)
        assertNull(viewModel.warning)
    }

    @Test
    fun `an impossible or future birth date is refused`() {
        val pet = PetFormState(name = "Coco", species = "CAT")
        listOf(
            pet.copy(birthDay = "31", birthMonth = 2, birthYear = "2025"),
            pet.copy(birthDay = "25", birthMonth = 12, birthYear = "2026"),
            pet.copy(birthDay = "1", birthMonth = 1, birthYear = "24"),
            pet.copy(birthDay = "1", birthYear = "2025")
        ).forEach {
            assertEquals(UiMessage.BIRTH_DATE_INVALID, it.validate(TODAY), it.toString())
        }
        assertNull(pet.copy(birthDay = "24", birthMonth = 12, birthYear = "2026").validate(TODAY))
    }

    @Test
    fun `a bad detail keeps the owner from being saved and opens the details`() {
        val viewModel = viewModel()
        viewModel.fillNewOwner(pet = PetFormState(name = "Coco", species = "CAT", weight = "0"))
        viewModel.next()

        assertEquals(UiMessage.WEIGHT_INVALID, viewModel.message)
        assertTrue(viewModel.petForm.showDetails)
        assertNothingSaved()
    }

    @Test
    fun `details are stored the way the clinic means them`() {
        val viewModel = viewModel()
        viewModel.fillNewOwner(
            owner = OwnerFormState("Ibu Sari", "0813555111", " sari@example.com "),
            pet = PetFormState(
                name = "Coco", species = "CAT", weight = "4,5", allergies = "Penisilin, debu",
                birthDay = "3", birthMonth = 5, birthYear = "2020"
            )
        )
        viewModel.next()
        assertNotNull(viewModel.saveWithReason())

        val coco = petNamed("Coco")
        assertEquals(4.5, coco.weightKg)
        assertEquals("CAT", coco.species)
        assertEquals(listOf("Penisilin", "debu"), coco.allergies)
        assertEquals(LocalDate.of(2020, 5, 3), coco.dateOfBirth)
        assertEquals("sari@example.com", fixture.owners.getOwner(coco.ownerId).email)
    }

    @Test
    fun `another species is stored as typed`() {
        val viewModel = viewModel()
        viewModel.fillNewOwner(
            pet = PetFormState(name = "Iggy", speciesIsOther = true, otherSpecies = "Iguana ")
        )
        viewModel.next()
        assertNotNull(viewModel.saveWithReason())

        assertEquals("Iguana", petNamed("Iggy").species)
    }

    @Test
    fun `a kind typed under Lainnya that is one of the 14 is saved as that one`() {
        val viewModel = viewModel()
        viewModel.fillNewOwner(pet = PetFormState(name = "Iggy", speciesIsOther = true, otherSpecies = " Dog "))
        viewModel.next()
        viewModel.next()

        assertNotNull(viewModel.saveWithReason())

        assertEquals("DOG", petNamed("Iggy").species)
    }

    @Test
    fun `a pet saved without changing its typed kind keeps the text exactly`() {
        val owner = fixture.owners.listOwners().single()
        // As an import or an older version could have left it.
        val pet = fixture.petStore.save(Pet("OLD-1", owner.id, "Tua", "Dog "))
        val form = pet.toFormState()

        fixture.patients.update(pet, form.copy(name = "Tua Sekali"))
        assertEquals("Dog ", fixture.patients.getPet("OLD-1").species)

        // Typed anew, it is the kind.
        fixture.patients.update(pet, form.copy(otherSpecies = "dog"))
        assertEquals("DOG", fixture.patients.getPet("OLD-1").species)
    }

    @Test
    fun `anything can be typed as breed, and changing the kind keeps it`() {
        val viewModel = viewModel()
        viewModel.fillNewOwner(pet = PetFormState(name = "Iggy", species = "DOG", breed = "Campuran kampung"))
        viewModel.changePet(viewModel.petForm.copy(species = "FISH"))
        assertEquals("Campuran kampung", viewModel.petForm.breed)
        viewModel.next()
        viewModel.next()

        assertNotNull(viewModel.saveWithReason())

        assertEquals("Campuran kampung", petNamed("Iggy").breed)
    }

    @Test
    fun `an existing pet fills the form, keeping an old free-text species`() {
        val old = fixture.patients.registerPet(
            fixture.milo.ownerId, "Rex", "Dog", weightKg = 4.5, dateOfBirth = LocalDate.of(2020, 5, 3),
            allergies = listOf("Penisilin", "debu")
        )

        val form = old.toFormState()

        assertEquals("Dog", form.storedSpecies)
        assertTrue(form.speciesIsOther)
        assertEquals("4,5", form.weight)
        assertEquals("Penisilin, debu", form.allergies)
        assertNull(form.validate(TODAY))
        assertEquals("CAT", fixture.milo.toFormState().storedSpecies)
        assertFalse(fixture.milo.toFormState().speciesIsOther)
    }

    @Test
    fun `opened for a pet it starts at the time with nothing unsaved`() {
        val viewModel = viewModel(fixture.milo.id)

        assertEquals(NewVisitStep.WHEN, viewModel.step)
        assertEquals("Milo", viewModel.chosenPet?.petName)
        assertEquals("Budi Santoso", viewModel.chosenPet?.ownerName)
        assertFalse(viewModel.hasUnsavedChanges)
        // It was opened from the pet's page, so back leaves for that page.
        assertFalse(viewModel.back())
        assertEquals(NewVisitStep.WHEN, viewModel.step)
    }

    @Test
    fun `anything typed or chosen is unsaved, and going back keeps it`() {
        val viewModel = viewModel()
        assertFalse(viewModel.hasUnsavedChanges)
        assertFalse(viewModel.back())
        viewModel.changeQuery("m")
        assertFalse(viewModel.hasUnsavedChanges, "A search is not something to lose")

        viewModel.fillNewOwner()
        assertTrue(viewModel.hasUnsavedChanges)
        viewModel.next()
        viewModel.changeBooking(true)
        viewModel.changeTime("10:00")
        viewModel.next()
        viewModel.changeReason("Batuk")
        viewModel.changeType(VisitType.VACCINATION)
        viewModel.back()
        viewModel.back()

        assertEquals(NewVisitStep.PET, viewModel.step)
        assertTrue(viewModel.formOpen)
        assertEquals("Ibu Sari", viewModel.ownerForm.name)
        assertEquals("Coco", viewModel.petForm.name)
        assertEquals("10:00", viewModel.time.text)
        assertEquals("Batuk", viewModel.reason)
        assertTrue(viewModel.back())
        assertFalse(viewModel.formOpen)
        assertEquals("m", viewModel.query)
    }

    @Test
    fun `a failed save keeps everything and a second try makes no twins`() {
        val viewModel = viewModel()
        viewModel.fillNewOwner()
        viewModel.next()
        viewModel.next()
        faulty.failing = true

        assertNull(viewModel.saveWithReason())
        assertEquals(UiMessage.UNEXPECTED, viewModel.message)
        assertEquals("Batuk", viewModel.reason)
        assertTrue(viewModel.hasUnsavedChanges)

        // A correction made before trying again is saved too.
        viewModel.changePet(viewModel.petForm.copy(name = "Coco Baru"))
        faulty.failing = false
        assertNotNull(viewModel.save())

        assertEquals(2, fixture.owners.listOwners().size)
        assertEquals(listOf("Coco Baru", "Milo"), fixture.patients.listPets().map { it.name }.sorted())
        assertEquals(1, fixture.stored.findAll().size)
    }

    @Test
    fun `a failed load is not answered by telling the user to leave the form`() {
        val viewModel = viewModel("PET-gone")

        assertEquals(UiMessage.LOAD_FAILED_STAY, viewModel.message)
    }

    @Test
    fun `after midnight the booking day is the new day`() {
        fixture.clock.set("2026-12-24T23:59")
        val viewModel = viewModel(fixture.milo.id)
        viewModel.changeBooking(true)
        viewModel.changeTime("10:00")

        fixture.clock.set("2026-12-25T00:01")

        assertEquals(LocalDate.of(2026, 12, 25), viewModel.time.date)
        viewModel.next()
        assertNull(viewModel.message)
        assertEquals(NewVisitStep.WHY, viewModel.step)
    }

    @Test
    fun `the taken time warning stays off the pet step`() {
        fixture.visit("2026-12-24T10:00")
        val viewModel = viewModel()
        viewModel.changeQuery("milo")
        viewModel.choosePet(viewModel.results.pets.single())
        viewModel.changeBooking(true)
        viewModel.changeTime("10:00")
        assertEquals(UiMessage.TIME_TAKEN_WARNING, viewModel.warning)
        viewModel.next()
        assertEquals(UiMessage.TIME_TAKEN_WARNING, viewModel.warning)

        viewModel.back()
        viewModel.back()

        assertEquals(NewVisitStep.PET, viewModel.step)
        assertNull(viewModel.warning)
    }

    @Test
    fun `saving twice makes one visit`() {
        val viewModel = viewModel(fixture.milo.id)
        viewModel.next()

        val first = viewModel.saveWithReason()

        assertEquals(first, viewModel.save())
        assertEquals(1, fixture.stored.findAll().size)
    }
}
