package darcy.veterinary.presentation.desktop.backup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.components.ConfirmDialog
import darcy.veterinary.presentation.desktop.components.MainButton
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.settings.SettingsPage
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.copyTime
import darcy.veterinary.presentation.desktop.text.shortenedPath
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import java.nio.file.Path
import java.time.LocalDateTime

private val PageWidth = 760.dp

/**
 * Where the copies are and when they were last made. [onBack] returns to Pengaturan. [onRestore] leads to bringing one
 * back, also from a folder that was just picked.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupScreen(viewModel: BackupViewModel, onRestore: (Path?) -> Unit = {}, onBack: () -> Unit) {
    val strings = LocalStrings.current
    val folder = viewModel.placeFolder

    SettingsPage(strings.backupTitle, onBack) {
        Column(Modifier.widthIn(max = PageWidth), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(strings.backupExplained, color = DarcyTheme.colors.textSecondary)
            if (viewModel.dataDamaged) Warning(strings.message(UiMessage.BACKUP_DATA_DAMAGED))
            Place(
                strings.backupOnPc, null, lastBackup(viewModel.lastOnPc, viewModel.now),
                strings.backupPcFailed.takeIf { viewModel.pcFailed }
            )
            if (folder == null) {
                val forgotten = viewModel.placeForgotten
                Place(
                    strings.backupSecondPlace, strings.backupNoPlace.takeUnless { forgotten }, null,
                    strings.placeForgotten.takeIf { forgotten }
                )
            } else {
                Place(
                    strings.backupInFolder, shortenedPath(folder), lastBackup(viewModel.lastInPlace, viewModel.now),
                    strings.backupPlaceFailed.takeIf { viewModel.placeFailed }
                )
            }
            // Goes on to the next line rather than pushing a button away.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MainButton(strings.backupNow, viewModel::copyNow, enabled = !viewModel.busy)
                QuietButton(
                    if (folder == null) strings.choosePlace else strings.changePlace,
                    { viewModel.choosePlace(strings.choosePlace) },
                    enabled = !viewModel.choosing
                )
                QuietButton(strings.restoreTitle, { onRestore(null) })
            }
            PlaceProgress(viewModel)
            BackupNotes()
        }
    }
    PlaceDialog(viewModel, onRestore)
}

@Composable
private fun lastBackup(time: LocalDateTime?, now: LocalDateTime): String {
    val strings = LocalStrings.current
    return time?.let { strings.lastBackup(strings.copyTime(it, now)) } ?: strings.noBackupYet
}

/** One place with copies: its name, more about it, when it last got one, and what went wrong since. */
@Composable
private fun Place(name: String, detail: String?, last: String?, problem: String?) {
    val colors = DarcyTheme.colors
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(name, Modifier.weight(1f), fontWeight = FontWeight.Bold)
            // Quiet while all is well.
            last?.let { Text(it, color = colors.textSecondary) }
        }
        detail?.let { Text(it) }
        problem?.let { Warning(it) }
        Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(2.dp).background(colors.border))
    }
}

@Composable
private fun Warning(text: String) = Text(text, color = DarcyTheme.colors.warning)

/** What is being copied now, and what became of the last thing asked for here. */
@Composable
internal fun PlaceProgress(viewModel: BackupViewModel) {
    val strings = LocalStrings.current
    val message = viewModel.message
    val shown = message != null && !viewModel.trying
    LaunchedEffect(message, shown) { if (shown) viewModel.messageShown() }
    when {
        viewModel.trying -> Text(strings.tryingPlace, color = DarcyTheme.colors.textSecondary)
        message == UiMessage.PLACE_ANSWERED -> Text(strings.message(message))
        message != null -> {
            val kept = if (viewModel.placeFolder == null) "" else " ${strings.placeKept}"
            Warning(strings.message(message) + kept)
        }
        viewModel.busy -> Text(strings.savingBackup, color = DarcyTheme.colors.textSecondary)
        viewModel.finished -> Text(strings.backupFinished)
    }
}

/** What to know before keeping copies elsewhere. */
@Composable
internal fun BackupNotes() {
    val strings = LocalStrings.current
    Text(strings.backupNotScrambled, color = DarcyTheme.colors.textSecondary)
    Text(strings.backupCloud, color = DarcyTheme.colors.textSecondary)
}

/** Asks whether to use a folder that has something against it, or to bring back a copy from it if there are no records. */
@Composable
internal fun PlaceDialog(viewModel: BackupViewModel, onRestore: (Path) -> Unit) {
    val question = viewModel.question ?: return
    val strings = LocalStrings.current
    ConfirmDialog(
        title = strings.placeQuestion,
        body = listOfNotNull(
            strings.placeSameDrive.takeIf { question.sameDrive },
            strings.placeOtherClinic.takeIf { question.otherClinic }
        ).joinToString("\n\n"),
        confirm = strings.usePlace,
        dismiss = strings.dropPlace,
        onConfirm = viewModel::usePlace,
        onDismiss = viewModel::dropPlace
    ) {
        if (question.canRestore) {
            Text(strings.placeRestoreHint)
            QuietButton(strings.restoreFromPlace, {
                viewModel.dropPlace()
                onRestore(question.folder)
            })
        }
    }
}

/** In place of the whole app while the last copy is made. Shows no record, as the app may be locked. */
@Composable
internal fun ClosingPage() {
    val strings = LocalStrings.current
    WaitingBlock {
        Text(strings.savingBackup, style = DarcyTheme.pixelType.heading, textAlign = TextAlign.Center)
        Text(strings.closesByItself, color = DarcyTheme.colors.textSecondary)
    }
}
