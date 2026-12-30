package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.theme.DarcyTheme

@Composable
internal fun pomeranianIcon(dark: Boolean) = remember(dark) {
    val file = if (dark) "/pomeranian-dark.png" else "/pomeranian-light.png"
    val bytes = checkNotNull(DarcyTheme::class.java.getResourceAsStream(file)).use { it.readBytes() }
    val bitmap = org.jetbrains.skia.Image.makeFromEncoded(bytes).use { it.toComposeImageBitmap() }
    BitmapPainter(bitmap, filterQuality = FilterQuality.None)
}

@Composable
internal fun DarcyTitle(modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(pomeranianIcon(!MaterialTheme.colors.isLight), contentDescription = null, modifier = Modifier.size(32.dp))
        Text("Darcy Vet", style = MaterialTheme.typography.h5)
    }
}
