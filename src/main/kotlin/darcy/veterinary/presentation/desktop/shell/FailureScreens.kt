package darcy.veterinary.presentation.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.Startup
import darcy.veterinary.presentation.desktop.backup.RestoreList
import darcy.veterinary.presentation.desktop.backup.RestoreViewModel
import darcy.veterinary.presentation.desktop.backup.label
import darcy.veterinary.presentation.desktop.components.MainButton
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.ScrollArea
import darcy.veterinary.presentation.desktop.components.WithCarefulClipboard
import darcy.veterinary.presentation.desktop.components.ignoreSecondClick
import darcy.veterinary.presentation.desktop.pixel.PixelImage
import darcy.veterinary.presentation.desktop.pixel.Pomeranian
import darcy.veterinary.presentation.desktop.settings.HelpViewModel
import darcy.veterinary.presentation.desktop.settings.ReportOutcome
import darcy.veterinary.presentation.desktop.settings.SaveReportButton
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.theme.DarcyTheme

/** What the startup window says in one language. */
data class StartupFailureText(val title: String, val lines: List<String>)

fun startupFailureText(strings: Strings, failure: Startup.Stopped): StartupFailureText = when (failure) {
    Startup.AlreadyOpen -> StartupFailureText(strings.startupAlreadyOpenTitle, listOf(strings.startupAlreadyOpen))
    Startup.NewerData -> StartupFailureText(
        strings.startupNewerTitle,
        listOf(strings.startupNewerData, strings.startupNewerWhatToDo)
    )
    is Startup.Damaged -> StartupFailureText(
        strings.startupDamagedTitle,
        listOf(strings.startupDamagedData, strings.startupDamagedWhatToDo)
    )
    is Startup.Failed -> failedText(strings, failure)
}

/** Only a failed upgrade says anything about the data: after any other error we don't know its state. */
private fun failedText(strings: Strings, failure: Startup.Failed): StartupFailureText {
    if (!failure.upgradeFailed) return StartupFailureText(strings.startupCannotOpen, listOf(strings.startupWhatToDo))
    val copy = failure.backupPath?.let { listOf(strings.startupCopyAt, it.toString()) }.orEmpty()
    return StartupFailureText(
        strings.startupFailedTitle,
        listOf(strings.startupDataUnchanged) + copy + strings.startupWhatToDo
    )
}

/**
 * Shown instead of the app when it can't start. The only place with both languages at once, because the saved
 * language can't be read. [restore] is the list of copies, only for data that is surely damaged: in any other case
 * the data may be good, and an older copy must not take its place.
 */
@Composable
fun StartupFailureScreen(
    failure: Startup.Stopped,
    help: HelpViewModel,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    restore: RestoreViewModel? = null
) {
    // Notes every click for the questions of the list, so that the second click of a double-click answers none.
    val guard = Modifier.ignoreSecondClick { restore?.question to restore?.asksPassword }
    ScrollArea(Modifier.fillMaxSize().then(guard).padding(24.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            // Without a name, which can't be read here.
            PixelImage(Pomeranian, 128.dp, description = null)
            Column(Modifier.widthIn(max = 800.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                BOTH.forEachIndexed { index, strings ->
                    if (index > 0) Box(Modifier.fillMaxWidth().height(2.dp).background(DarcyTheme.colors.border))
                    FailureText(startupFailureText(strings, failure))
                }
                Actions(failure, help, onRetry, onClose)
                if (failure != Startup.AlreadyOpen) ReportOutcome(help, BOTH)
                restore?.let { RestoreList(it, BOTH) }
            }
        }
    }
}

/** Indonesian first. */
internal val BOTH: List<Strings> = listOf(IndonesianStrings, EnglishStrings)

@Composable
private fun FailureText(text: StartupFailureText) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text.title, style = DarcyTheme.pixelType.heading)
        // Selectable, so the path of the copy can be sent to whoever is helping.
        WithCarefulClipboard {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    text.lines.forEach { Text(it) }
                }
            }
        }
    }
}

/** What can be done apart from restoring. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(failure: Startup.Stopped, help: HelpViewModel, onRetry: () -> Unit, onClose: () -> Unit) {
    val tryAgain = BOTH.label { tryAgain }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (failure) {
            Startup.AlreadyOpen -> MainButton(BOTH.label { close }, onClose)
            // Trying again seldom helps here. The way out is the list.
            is Startup.Damaged -> QuietButton(tryAgain, onRetry)
            Startup.NewerData, is Startup.Failed -> MainButton(tryAgain, onRetry)
        }
        // The app is open in the other window, which has it too.
        if (failure != Startup.AlreadyOpen) SaveReportButton(help, BOTH)
    }
}
