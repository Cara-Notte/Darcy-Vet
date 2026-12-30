package darcy.veterinary.presentation.desktop.text

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.platform.LocalLocalization
import androidx.compose.ui.platform.PlatformLocalization
import androidx.compose.ui.unit.Density
import darcy.veterinary.presentation.desktop.InLanguage
import kotlin.test.Test
import kotlin.test.assertEquals

class TextMenuTest {
    @Test
    fun `the right-click menu in a text box follows the app's language`() {
        listOf(
            IndonesianStrings to listOf("Potong", "Salin", "Tempel", "Pilih semua"),
            EnglishStrings to listOf("Cut", "Copy", "Paste", "Select all")
        ).forEach { (strings, expected) ->
            var menu: PlatformLocalization? = null
            val scene = ImageComposeScene(10, 10, Density(1f)) {
                InLanguage(strings) { menu = LocalLocalization.current }
            }
            scene.render().close()
            scene.close()

            assertEquals(expected, menu!!.run { listOf(cut, copy, paste, selectAll) })
        }
    }
}
