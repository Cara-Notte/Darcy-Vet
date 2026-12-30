package darcy.veterinary.presentation.desktop.shell

import darcy.veterinary.presentation.desktop.shell.PageFacts.Pay
import darcy.veterinary.presentation.desktop.shell.PageFacts.Pet
import darcy.veterinary.presentation.desktop.shell.PageFacts.Reports
import darcy.veterinary.presentation.desktop.shell.PageFacts.Today
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.Strings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What the Pomeranian says, one row of the design's table after the other. */
class PomeranianTest {
    private fun said(facts: PageFacts?, indonesian: String?, english: String?) {
        assertEquals(indonesian, IndonesianStrings.pomeranianSays(facts))
        assertEquals(english, EnglishStrings.pomeranianSays(facts))
    }

    private fun waiting(minutes: Long?) = Today("Milo", minutes, open = 1, finished = 0)

    @Test
    fun `who has waited longest on Hari Ini`() {
        said(waiting(80), "Milo sudah menunggu 1 jam 20 menit.", "Milo has been waiting 1 hour 20 minutes.")
    }

    @Test
    fun `minutes below 60, hours and minutes above, and no time without a known arrival`() {
        said(waiting(1), "Milo sudah menunggu 1 menit.", "Milo has been waiting 1 minute.")
        said(waiting(59), "Milo sudah menunggu 59 menit.", "Milo has been waiting 59 minutes.")
        said(waiting(60), "Milo sudah menunggu 1 jam.", "Milo has been waiting 1 hour.")
        said(waiting(121), "Milo sudah menunggu 2 jam 1 menit.", "Milo has been waiting 2 hours 1 minute.")
        for (unknown in listOf(null, 0L, -5L)) said(waiting(unknown), "Milo sedang menunggu.", "Milo is waiting.")
    }

    @Test
    fun `nothing left on Hari Ini`() {
        said(Today(null, null, open = 0, finished = 3), "Semua selesai hari ini.", "All done for today.")
        said(Today(null, null, open = 0, finished = 0), null, null)
        said(Today(null, null, open = 2, finished = 1), null, null)
    }

    @Test
    fun `how to pay`() {
        said(
            Pay(methodChosen = false, payable = true),
            "Pilih cara bayar, lalu tekan \"${IndonesianStrings.paid}\".",
            "Choose how they pay, then press \"${EnglishStrings.paid}\"."
        )
        said(
            Pay(methodChosen = true, payable = true),
            "Kalau uangnya sudah diterima, tekan \"${IndonesianStrings.paid}\".",
            "Once you have the money, press \"${EnglishStrings.paid}\"."
        )
        said(Pay(methodChosen = false, payable = false), null, null)
    }

    private fun Strings.pet(vararg allergies: String) = pomeranianSays(Pet("Coco", allergies.map(::allergyAlert)))

    @Test
    fun `what to be careful about with a pet`() {
        assertEquals("Coco alergi penisilin.", IndonesianStrings.pet("penisilin"))
        assertEquals("Coco is allergic to penicillin.", EnglishStrings.pet("penicillin"))
        assertEquals("Coco alergi penisilin.", IndonesianStrings.pet("penisilin."))
        assertEquals(
            "Coco punya penyakit diabetes.",
            IndonesianStrings.pomeranianSays(Pet("Coco", listOf(IndonesianStrings.conditionAlert("diabetes"))))
        )
        assertEquals(
            "Coco has the condition diabetes.",
            EnglishStrings.pomeranianSays(Pet("Coco", listOf(EnglishStrings.conditionAlert("diabetes"))))
        )
        said(Pet("Coco", emptyList()), null, null)
    }

    @Test
    fun `several alerts are counted, and one too long to say is too`() {
        said(Pet("Coco", listOf("a", "b")), "Ada 2 peringatan untuk Coco.", "Coco has 2 health warnings.")
        said(Pet("Coco", listOf("x".repeat(41))), "Ada 1 peringatan untuk Coco.", "Coco has 1 health warning.")
    }

    @Test
    fun `bills that are not paid on Laporan`() {
        said(Reports(1), "1 tagihan belum dibayar.", "1 bill is not paid yet.")
        said(Reports(2), "2 tagihan belum dibayar.", "2 bills are not paid yet.")
        said(Reports(0), null, null)
    }

    @Test
    fun `no bubble without facts`() {
        said(null, null, null)
    }

    @Test
    fun `a long name is cut in the bubble, never the sentence's end`() {
        val long = "Sir Reginald Fluffington the Third"
        said(
            Today(long, 5, open = 1, finished = 0),
            "Sir Reginald Fluffi… sudah menunggu 5 menit.",
            "Sir Reginald Fluffi… has been waiting 5 minutes."
        )
        // Twenty letters and emoji stay whole, and none is cut in half.
        val twenty = "\uD83D\uDC36".repeat(20)
        said(Today(twenty, null, 1, 0), "$twenty sedang menunggu.", "$twenty is waiting.")
        said(
            Today(twenty + "a", null, 1, 0),
            "${"\uD83D\uDC36".repeat(19)}… sedang menunggu.",
            "${"\uD83D\uDC36".repeat(19)}… is waiting."
        )
    }

    @Test
    fun `no full stop follows a name that was cut`() {
        said(
            Pet("Si Belang Kecil Kesayangan", listOf("a", "b")),
            "Ada 2 peringatan untuk Si Belang Kecil Kes…", "Si Belang Kecil Kes… has 2 health warnings."
        )
    }
}
