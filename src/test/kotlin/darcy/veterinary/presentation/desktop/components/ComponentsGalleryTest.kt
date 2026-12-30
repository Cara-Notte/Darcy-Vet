package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import darcy.veterinary.domain.model.Species
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.presentation.desktop.assertDialogOpaque
import darcy.veterinary.presentation.desktop.pixel.PixelIcon
import darcy.veterinary.presentation.desktop.pixel.PixelIconImage
import darcy.veterinary.presentation.desktop.pixel.PixelImage
import darcy.veterinary.presentation.desktop.pixel.animalPicture
import darcy.veterinary.presentation.desktop.renderGallery
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.OnMenu
import darcy.veterinary.presentation.desktop.theme.OnNext
import darcy.veterinary.presentation.desktop.theme.OnSoft
import darcy.veterinary.presentation.desktop.theme.tabular
import java.io.File
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertTrue

class ComponentsGalleryTest {
    @Test
    fun `every component is drawn in both languages and modes`() {
        renderGallery("components", height = 1000) { Components() }

        assertDrawn("components")
    }

    @Test
    fun `the confirm dialog is drawn in both languages and modes`() {
        renderGallery("dialog") {
            val strings = LocalStrings.current
            Components()
            ConfirmDialog(
                title = strings.status(darcy.veterinary.domain.model.AppointmentStatus.CANCELLED),
                body = "Milo, Siti Rahmawati. " + strings.message(UiMessage.TIME_TAKEN_WARNING),
                confirm = strings.status(darcy.veterinary.domain.model.AppointmentStatus.CANCELLED),
                dismiss = strings.clearChoice,
                onConfirm = {},
                onDismiss = {}
            )
        }

        assertDrawn("dialog")
        assertDialogOpaque("dialog")
    }

    @Test
    fun `every piece of the look is drawn in both languages and modes`() {
        renderGallery("pieces", height = 1040) { Pieces() }
        renderGallery("pieces-150", height = 1040, density = 1.5f) { Pieces() }
        renderGallery("pieces-125", height = 1040, density = 1.25f) { Pieces() }

        assertDrawn("pieces")
    }

    @Test
    fun `all animals and icons are drawn at 100, 125 and 150 percent`() {
        for (percent in listOf(100, 125, 150)) {
            renderGallery("pixels-$percent", width = 900, height = 900, density = percent / 100f) { Pixels() }
            assertDrawn("pixels-$percent")
        }
    }

    @Test
    fun `the focus ring is drawn on white, soft, amber, red and black`() {
        val grounds = listOf<Pair<String, @Composable (@Composable () -> Unit) -> Unit>>(
            "page" to { it() },
            "soft" to { content -> Ground(DarcyTheme.colors.soft) { OnSoft(content) } },
            "amber" to { content -> Ground(DarcyTheme.colors.next) { OnNext(content) } },
            "red" to { content -> Ground(DarcyTheme.colors.alert) { content() } },
            "menu" to { content -> Ground(DarcyTheme.colors.menu) { OnMenu(content) } }
        )
        for ((name, ground) in grounds) {
            renderGallery("focus-$name", width = 320, height = 90) {
                val focused = remember { FocusRequester() }
                LaunchedEffect(Unit) { focused.requestFocus() }
                ground {
                    Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        StrongButton("Datang", {}, modifier = Modifier.focusRequester(focused))
                        QuietButton("Lihat", {})
                    }
                }
            }
            assertDrawn("focus-$name")
        }
    }

    @Composable
    private fun Ground(color: Color, content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().background(color)) { content() }
    }

    @Composable
    private fun Pieces() {
        val strings = LocalStrings.current
        val type = DarcyTheme.pixelType
        val colors = DarcyTheme.colors
        val steps = listOf("Datang", "Catatan dokter", "Bayar", "Selesai")
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.padding(start = 28.dp, top = 20.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
                Text("Hari Ini", style = type.title)
                Text("Senin, 28 Desember")
                IconButton(PixelIcon.LEFT, strings.previousMonth, {})
                IconButton(PixelIcon.RIGHT, strings.nextMonth, {}, enabled = false)
                StrongButton("Kunjungan baru", {}, icon = PixelIcon.PLUS)
                MoreMenu("Lainnya", listOf("Batalkan" to {}))
            }
            Box(Modifier.fillMaxWidth().background(colors.next)) {
                OnNext {
                    Row(Modifier.padding(24.dp), Arrangement.spacedBy(26.dp), Alignment.CenterVertically) {
                        PixelImage(animalPicture("CAT"), 160.dp, null)
                        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                            Text("Milo", style = type.big)
                            Text("Kucing Persia, Budi Santoso")
                            AlertBlock("Alergi penisilin")
                            VisitBlocks(1, onAmber = true)
                            Text("Menunggu dokter", fontWeight = FontWeight.Bold)
                        }
                        QuietButton("Lihat", {})
                        StrongButton("Isi catatan dokter", {}, large = true)
                    }
                }
            }
            Row(Modifier.padding(horizontal = 28.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
                Text("08.30", style = type.name)
                PixelImage(animalPicture("DOG"), 64.dp, null)
                Column {
                    Text("Bruno", style = type.name)
                    Text("Anjing, Beagle", style = MaterialTheme.typography.caption)
                }
                VisitBlocks(2)
                VisitBlocks(2, names = steps, current = 2)
                StrongButton("Bayar", {})
                QuietButton("Lihat", {})
                QuietButton("Mati", {}, enabled = false)
            }
            Row(Modifier.padding(horizontal = 28.dp), Arrangement.spacedBy(24.dp)) {
                Column(Modifier.width(710.dp), Arrangement.spacedBy(14.dp)) {
                    IconChoice(
                        Species.entries.map { it.name } + "", "RABBIT", ::animalPicture,
                        { if (it.isEmpty()) strings.speciesOther else strings.species(it) }, {}
                    )
                    LabeledField("Ras", "Rex", {})
                    Text("1234567890 1.750.000 S5 O0 38 17", style = type.name)
                }
                Column(Modifier.width(400.dp).background(colors.soft).padding(24.dp), Arrangement.spacedBy(14.dp)) {
                    OnSoft {
                        Text("Tagihan", style = type.heading)
                        for (amount in listOf("Rp 1.111.000", "Rp 2.250.000")) {
                            Text(tabular(amount), Modifier.fillMaxWidth(), textAlign = TextAlign.End)
                        }
                        Text("Rp 300.000", Modifier.fillMaxWidth(), textAlign = TextAlign.End, style = type.big)
                        ChoiceRow(listOf("Tunai", "QRIS", "Transfer", "Kartu"), "QRIS", { it }) {}
                        MainButton("Sudah dibayar", {}, modifier = Modifier.fillMaxWidth(), large = true)
                        MainButton("Sudah dibayar", {}, enabled = false, modifier = Modifier.fillMaxWidth(), large = true)
                        QuietButton("Bayar nanti", {}, modifier = Modifier.fillMaxWidth())
                        Text("Catatan belum disimpan.", color = colors.warning)
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Pixels() {
        val strings = LocalStrings.current
        Column(Modifier.padding(20.dp), Arrangement.spacedBy(16.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                (Species.entries.map { it.name } + strings.speciesOther).forEach {
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            PixelImage(animalPicture(it), 96.dp, null)
                            PixelImage(animalPicture(it), 64.dp, null)
                        }
                        Text(strings.species(it), style = DarcyTheme.pixelType.small)
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PixelIcon.entries.forEach {
                    Column(Modifier.width(110.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                            PixelIconImage(it, null, DarcyTheme.colors.textPrimary)
                            PixelIconImage(it, null, DarcyTheme.colors.textPrimary, 48.dp)
                        }
                        Text(it.name, style = MaterialTheme.typography.caption)
                    }
                }
            }
        }
    }

    private fun assertDrawn(name: String) {
        listOf("id-light", "id-dark", "en-light", "en-dark").forEach {
            assertTrue(File("build/screens/$name-$it.png").length() > 0, "$name-$it.png is missing or empty")
        }
    }

    // Sample values stand in for text a screen would pass in.
    @Composable
    private fun Components() {
        val strings = LocalStrings.current
        val focused = remember { FocusRequester() }
        LaunchedEffect(Unit) { focused.requestFocus() }

        Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            Column(Modifier.width(720.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MainButton(strings.status(darcy.veterinary.domain.model.AppointmentStatus.WAITING), {})
                    MainButton("Fokus / Focus", {}, modifier = Modifier.focusRequester(focused))
                    QuietButton(strings.clearChoice, {})
                    MainButton("Mati / Off", {}, enabled = false)
                    QuietButton("Mati", {}, enabled = false)
                }
                Text("Teks biasa / Body text", color = DarcyTheme.colors.textSecondary)
                LabeledField(strings.dayLabel, "Siti Rahmawati", {})
                LabeledField(strings.yearLabel, "", {}, error = strings.message(UiMessage.PHONE_REQUIRED))
                LabeledField(strings.monthLabel, "Baris satu\nBaris dua", {}, singleLine = false)
                ChoiceRow(VisitType.entries, VisitType.VACCINATION, strings::visitType) {}
                SuggestField("drh.", "", listOf("drh. Andini", "drh. Bagus"), {})
                BirthDateFields("31", 2, "2024", { _, _, _ -> }, strings.message(UiMessage.BIRTH_DATE_INVALID))
                BirthDateFields("", null, "", { _, _, _ -> }, null)
            }
            CalendarPicker(LocalDate.of(2026, 12, 24), {}, earliest = LocalDate.of(2026, 12, 10))
        }
    }
}
