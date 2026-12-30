package darcy.veterinary.presentation.desktop.today

import androidx.compose.ui.geometry.Offset
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.shell.pomeranianSays
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/** What the rows and the amber block of Hari Ini say, and how much of it fits. */
class TodayRowsTest {
    private val fixture = TodayFixture()
    private val s = IndonesianStrings
    private val opened = mutableListOf<Screen>()
    private var phone = 0

    /** The page beside the menu, in a window of 1024 x 700. */
    private fun screen(viewModel: TodayViewModel = fixture.viewModel(), width: Int = 798) =
        TestScreen(width, 700) { TodayScreen(viewModel) { opened += it } }

    private fun pet(name: String, kind: String, owner: String, breed: String? = null, allergies: List<String> = emptyList()) =
        fixture.patients.registerPet(fixture.owners.registerOwner(owner, "0899${phone++}").id, name, kind, breed, allergies = allergies).id

    /** Paid, but the app stopped before the visit was finished. */
    private fun paidButOpen(at: String, petId: String = fixture.milo.id): String =
        fixture.visit(at, AppointmentStatus.AWAITING_PAYMENT, petId).also {
            fixture.billing.markAsPaid(fixture.visits.saveBill(it, listOf(ClinicService.GROOMING.toItem())).id, PaymentMethod.QRIS)
        }

    private fun assertPaidAndOpen(id: String) {
        val viewModel = fixture.viewModel()
        screen(viewModel).use { screen ->
            val texts = screen.texts()
            assertTrue("Lunas" in texts, "$texts")
            assertFalse("Belum bayar" in texts, "$texts")
            assertFalse(s.pay in texts, "$texts")
            assertEquals(listOf(3), screen.filledSteps())
            assertTrue(screen.lines(s.finishVisit) <= 2, "${screen.lines(s.finishVisit)} lines")
            assertEquals(emptyList(), screen.tornTexts())
            assertNull(s.pomeranianSays(viewModel.facts))

            screen.click(s.finishVisit)
            assertEquals(listOf<Screen>(Screen.VisitDetail(id)), opened)
            assertEquals(AppointmentStatus.AWAITING_PAYMENT, fixture.visits.get(id).appointment.status, "it only opens")
        }
    }

    @Test
    fun `a paid visit that is not finished says so in the amber block, and asks for no money`() =
        assertPaidAndOpen(paidButOpen("2026-12-24T07:30"))

    @Test
    fun `a paid visit that is not finished says so in a row, and asks for no money`() =
        assertPaidAndOpen(paidButOpen("2026-12-23T07:30"))

    @Test
    fun `an unpaid visit still says Belum bayar and offers Bayar`() {
        fixture.visit("2026-12-24T07:30", AppointmentStatus.AWAITING_PAYMENT)
        screen().use { screen ->
            assertTrue("Belum bayar" in screen.texts())
            assertTrue(s.pay in screen.texts())
            assertFalse(s.finishVisit in screen.texts())
        }
    }

    private fun TestScreen.left(text: String) = checkNotNull(textBounds(text).minOfOrNull { it.left }) { text }

    @Test
    fun `ordinary names are whole in the smallest window, and the rows line up`() {
        fixture.visit("2026-12-24T08:05")
        val names = listOf(
            Triple("Snowball", "RABBIT", "Dewi Kartika Sari"), Triple("Chocolate", "DOG", "Bambang Setiawan"),
            Triple("Si Manis", "CAT", "Maya Putri")
        )
        val reasons = listOf("Vaksinasi", "Batuk sejak tiga hari", "Periksa")
        names.forEachIndexed { index, (name, kind, owner) ->
            fixture.visit("2026-12-24T1$index:00", petId = pet(name, kind, owner), reason = reasons[index])
        }
        screen().use { screen ->
            for ((name, _, owner) in names) {
                assertFalse(screen.isEllipsized(name), name)
                assertFalse(screen.isEllipsized(owner), owner)
            }
            assertEquals(1, names.map { screen.left(it.first) }.toSet().size, "the names")
            assertEquals(1, reasons.map { screen.left(it) }.toSet().size, "the reasons")
            assertEquals(emptyList(), screen.tornTexts())
        }
    }

    @Test
    fun `a row with a warning keeps the larger share for it`() {
        fixture.visit("2026-12-24T08:05")
        fixture.visit("2026-12-24T09:00", petId = pet("Snowball", "RABBIT", "Dewi", allergies = listOf("Penisilin")))
        fixture.visit("2026-12-24T10:00", petId = pet("Bruno", "DOG", "Sari"), reason = "Vaksinasi")
        screen().use { screen ->
            assertTrue(screen.left("Vaksinasi") > screen.left("Alergi: Penisilin") + 20)
        }
    }

    @Test
    fun `a cut name, kind or owner has all of it in a tooltip, in a row and on top`() {
        val name = "Si Belang Kecil Kesayangan Keluarga Besar Hadiningrat"
        val breed = "Netherland Dwarf campuran Holland Lop"
        val owner = "Raden Ajeng Kusumawardhani Prameswari Hadiningrat Putri"
        val reason = "Tidak mau makan sejak tiga hari yang lalu, muntah dua kali, lemas sekali dan hanya mau tidur saja di pojok"
        val long = pet(name, "RABBIT", owner, breed)
        fixture.visit("2026-12-24T08:05", petId = long, reason = reason)
        fixture.visit("2026-12-24T09:00", petId = long, reason = reason)
        fixture.visit("2026-12-24T10:00", petId = pet("Bruno", "DOG", "Sari"), reason = "Vaksinasi")
        screen().use { screen ->
            for (text in listOf(name, "Kelinci, $breed", owner, "· $owner", reason)) {
                val places = screen.places(text)
                for (place in places) {
                    screen.rest(Offset(place.x, place.y))
                    val shown = screen.places(text).size + if (text.startsWith("· ")) screen.places(owner).size - 1 else 0
                    assertEquals(places.size + 1, shown, "$text at $place")
                    screen.rest(Offset(5f, 5f))
                }
            }
            for (text in listOf("Bruno", "Sari", "Vaksinasi")) {
                screen.rest(screen.places(text).single())
                assertEquals(1, screen.places(text).size, "$text fits and needs no tooltip")
            }
        }
    }
}
