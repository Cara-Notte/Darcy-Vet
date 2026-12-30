package darcy.veterinary.presentation.desktop.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import darcy.veterinary.infrastructure.diagnostics.APP_VERSION
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.infrastructure.diagnostics.ProblemReport
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.backup.Said
import darcy.veterinary.presentation.desktop.backup.label
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import java.awt.Desktop
import java.nio.file.Path

/**
 * "Simpan laporan masalah". One for as long as the window, so that every page has it, also when the data can't be
 * opened. Used from the UI thread only; [work] does the rest elsewhere, as the desktop can be a slow network folder.
 */
class HelpViewModel(
    private val report: ProblemReport,
    private val open: (Path) -> Unit = ::openFolder,
    private val work: SlowWork = SlowWork()
) {
    var saving: Boolean by mutableStateOf(false)
        private set

    /** The report that was just saved. */
    var saved: Path? by mutableStateOf(null)
        private set

    var saveFailed: Boolean by mutableStateOf(false)
        private set

    var openFailed: Boolean by mutableStateOf(false)
        private set

    fun save() {
        if (saving) return
        clear()
        saving = true
        work.run(report::save) { result ->
            saving = false
            result.onSuccess { saved = it }.onFailure {
                Errors.note(it, "report")
                saveFailed = true
            }
        }
    }

    /** "Buka folder". */
    fun openFolder() {
        val folder = saved?.parent ?: return
        openFailed = false
        work.run({ open(folder) }) { result ->
            result.onFailure {
                Errors.note(it, "report")
                openFailed = true
            }
        }
    }

    /** The page is left. What it said is not news any more on coming back. */
    fun left() {
        if (!saving) clear()
    }

    private fun clear() {
        saved = null
        saveFailed = false
        openFailed = false
    }
}

/** Shows [folder] in Windows. */
fun openFolder(folder: Path) = Desktop.getDesktop().open(folder.toFile())

/** "Bantuan", the one page that names the software. */
@Composable
fun HelpScreen(help: HelpViewModel, onBack: () -> Unit) {
    val strings = LocalStrings.current
    SettingsPage(strings.helpTitle, onBack) {
        Text(strings.helpVersion(APP_VERSION), fontWeight = FontWeight.Bold)
        Text(strings.helpExplained, color = DarcyTheme.colors.textSecondary)
        SaveReportButton(help, listOf(strings))
        ReportOutcome(help, listOf(strings))
    }
}

@Composable
internal fun SaveReportButton(help: HelpViewModel, languages: List<Strings>) =
    QuietButton(languages.label { saveReport }, help::save, enabled = !help.saving)

/** What became of saving the report. Nothing before the button was pressed. Scrolls itself into view. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReportOutcome(help: HelpViewModel, languages: List<Strings>) {
    val warning = DarcyTheme.colors.warning
    DisposableEffect(help) { onDispose(help::left) }
    if (!help.saving && !help.saveFailed && help.saved == null) return

    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(help.saving, help.saveFailed, help.saved, help.openFailed) { view.bringIntoView() }
    Column(Modifier.bringIntoViewRequester(view), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (help.saving) Said(languages, DarcyTheme.colors.textSecondary) { savingReport }
        if (help.saveFailed) Said(languages, warning) { reportFailed }
        help.saved?.let { file ->
            Said(languages) { reportSaved }
            Text(file.fileName.toString(), fontWeight = FontWeight.Bold)
            QuietButton(languages.label { openFolder }, help::openFolder)
        }
        if (help.openFailed) Said(languages, warning) { openFolderFailed }
    }
}
