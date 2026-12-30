package darcy.veterinary.presentation.desktop.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.ScrollArea
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.today.PageEnd
import darcy.veterinary.presentation.desktop.today.PageStart

/** The title of Pengaturan or of one of its pages, with the thick line under it. [action] stands at its right. */
@Composable
internal fun PageTitle(title: String, action: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = PageStart, top = 16.dp, end = PageEnd, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, Modifier.weight(1f), style = DarcyTheme.pixelType.title)
        action()
    }
    Box(Modifier.fillMaxWidth().height(4.dp).background(DarcyTheme.colors.line))
}

/**
 * A page opened from Pengaturan: its title, what is on it, which scrolls, and below it "Kembali" with whatever
 * else [footer] puts there. [said] is above the footer, where it stays in view.
 */
@Composable
internal fun SettingsPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {},
    said: @Composable ColumnScope.() -> Unit = {},
    footer: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.fillMaxSize()) {
        PageTitle(title, action)
        // The scrolling column keeps 6 dp of its own, for the focus ring.
        ScrollArea(
            Modifier.weight(1f).fillMaxWidth().padding(start = PageStart - 6.dp, top = 6.dp, end = PageEnd - 12.dp),
            content = content
        )
        Column(
            Modifier.fillMaxWidth().padding(horizontal = PageStart),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = said
        )
        Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(2.dp).background(DarcyTheme.colors.border))
        Row(
            Modifier.fillMaxWidth().padding(start = PageStart, top = 8.dp, end = PageEnd, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            QuietButton(LocalStrings.current.back, onBack)
            Spacer(Modifier.weight(1f))
            footer()
        }
    }
}
