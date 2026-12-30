package darcy.veterinary.presentation.desktop.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import darcy.veterinary.infrastructure.diagnostics.APP_VERSION
import darcy.veterinary.presentation.desktop.backup.BackupNotice
import darcy.veterinary.presentation.desktop.backup.BackupViewModel
import darcy.veterinary.presentation.desktop.components.ScrollArea
import darcy.veterinary.presentation.desktop.components.focusRing
import darcy.veterinary.presentation.desktop.pixel.PixelIcon
import darcy.veterinary.presentation.desktop.pixel.PixelIconImage
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.copyTime
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.today.PageEnd
import darcy.veterinary.presentation.desktop.today.PageStart

private val RowHeight = 80.dp
private val StateWidth = 230.dp

/** How something is set now, said on its row. [wrong] is red. */
private class RowState(val text: String, val wrong: Boolean = false)

private class SettingsRow(
    val icon: PixelIcon,
    val title: String,
    val about: String,
    /** Null when it can't be read, or there is nothing to say yet. */
    val state: RowState?,
    val page: Screen
)

/**
 * Six rows, each with how it is set now and a page of its own. The keyboard starts on the row of [cameFrom], the
 * page that was just left.
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    security: SecurityViewModel,
    backup: BackupViewModel,
    cameFrom: Screen? = null,
    onOpen: (Screen) -> Unit
) {
    val strings = LocalStrings.current
    // Read once on each visit, so that they are up to date on coming back.
    val prices = remember { viewModel.priceSummary() }
    val settings = viewModel.settings
    val rows = listOf(
        SettingsRow(
            PixelIcon.CLINIC, strings.receiptSettingsTitle, strings.settingsClinicAbout,
            viewModel.clinicName.takeIf { it.isNotEmpty() }?.let { RowState(it) }, Screen.ReceiptSettings()
        ),
        SettingsRow(
            PixelIcon.PRICES, strings.pricesTitle, strings.settingsPricesAbout,
            prices?.let {
                RowState(
                    if (it.unpriced > 0) {
                        strings.serviceCountUnpriced(it.services, it.unpriced)
                    } else {
                        "${strings.serviceCount(it.services)}, ${strings.currencyName(it.currency)}"
                    }
                )
            },
            Screen.PriceList
        ),
        SettingsRow(
            PixelIcon.LANGUAGE, strings.languageTitle, strings.settingsLanguageAbout,
            RowState("${strings.languageName(settings.language)}, ${strings.appearanceName(settings.appearance)}"),
            Screen.Appearance
        ),
        SettingsRow(
            PixelIcon.SHIELD, strings.securityTitle, strings.settingsSecurityAbout,
            security.lockMinutes?.let { RowState(strings.lockState(it)) }, Screen.Security
        ),
        SettingsRow(
            PixelIcon.BACKUP, strings.backupTitle, strings.settingsBackupAbout, backupState(backup, strings),
            Screen.Backup
        ),
        SettingsRow(
            PixelIcon.HELP, strings.helpTitle, strings.settingsHelpAbout,
            RowState(strings.versionState(APP_VERSION)), Screen.Help
        )
    )
    val left = remember { FocusRequester() }
    // By its kind, as the receipt page may have been opened with a notice.
    val from = rows.indexOfFirst { it.page.javaClass == cameFrom?.javaClass }
    LaunchedEffect(Unit) { if (from >= 0) left.requestFocus() }

    Column(Modifier.fillMaxSize()) {
        PageTitle(strings.menuSettings)
        ScrollArea(Modifier.weight(1f).fillMaxWidth(), edgeToEdge = true) {
            Column {
                rows.forEachIndexed { index, row ->
                    Entry(row, if (index == from) Modifier.focusRequester(left) else Modifier) { onOpen(row.page) }
                    Box(Modifier.fillMaxWidth().height(2.dp).background(DarcyTheme.colors.border))
                }
            }
        }
    }
}

/** What is wrong with the copies, in red, or else when the last good one was made. */
private fun backupState(backup: BackupViewModel, strings: Strings): RowState {
    // What failed before is not known to be right until this copy is done.
    if (backup.busy && !backup.dataDamaged) return RowState(strings.backupRunning)
    val wrong = when {
        backup.notice != null -> strings.backupNotice(checkNotNull(backup.notice))
        backup.pcFailed -> strings.backupNotice(BackupNotice.PC_FAILED)
        backup.placeFailed -> strings.backupFolderFailed
        backup.placeForgotten -> strings.backupFolderForgotten
        else -> null
    }
    if (wrong != null) return RowState(wrong, wrong = true)
    val last = listOfNotNull(backup.lastOnPc, backup.lastInPlace).maxOrNull()
    return RowState(last?.let { strings.lastBackup(strings.copyTime(it, backup.now)) } ?: strings.noBackupYet)
}

/** All of the row is the button. */
@Composable
private fun Entry(row: SettingsRow, modifier: Modifier, onClick: () -> Unit) {
    val colors = DarcyTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = RowHeight)
            .focusRing(inside = true)
            .then(modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = PageStart, top = 8.dp, end = PageEnd, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PixelIconImage(row.icon, null, colors.textPrimary, 48.dp)
        Column(Modifier.weight(1f)) {
            Text(row.title, style = DarcyTheme.pixelType.small)
            Text(row.about, color = colors.textSecondary, style = DarcyTheme.caption)
        }
        row.state?.let {
            Text(
                it.text,
                Modifier.widthIn(max = StateWidth),
                color = if (it.wrong) colors.warning else colors.textPrimary,
                fontWeight = if (it.wrong) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        PixelIconImage(PixelIcon.RIGHT, null, colors.textPrimary)
    }
}
