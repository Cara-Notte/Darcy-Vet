package darcy.veterinary.presentation.desktop.access

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import darcy.veterinary.domain.model.PaperSize
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.backup.BackupNotes
import darcy.veterinary.presentation.desktop.backup.BackupViewModel
import darcy.veterinary.presentation.desktop.backup.PlaceDialog
import darcy.veterinary.presentation.desktop.backup.PlaceProgress
import darcy.veterinary.presentation.desktop.backup.RestoreFrom
import darcy.veterinary.presentation.desktop.backup.RestoreList
import darcy.veterinary.presentation.desktop.backup.RestorePages
import darcy.veterinary.presentation.desktop.backup.RestoreViewModel
import darcy.veterinary.presentation.desktop.components.ChoiceRow
import darcy.veterinary.presentation.desktop.components.LabeledField
import darcy.veterinary.presentation.desktop.components.MainButton
import darcy.veterinary.presentation.desktop.components.PasswordField
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.ScrollArea
import darcy.veterinary.presentation.desktop.components.Tooltip
import darcy.veterinary.presentation.desktop.components.VisitBlocks
import darcy.veterinary.presentation.desktop.components.frame
import darcy.veterinary.presentation.desktop.components.ignoreSecondClick
import darcy.veterinary.presentation.desktop.pixel.PixelImage
import darcy.veterinary.presentation.desktop.pixel.Pomeranian
import darcy.veterinary.presentation.desktop.settings.paperName
import darcy.veterinary.presentation.desktop.settings.HelpViewModel
import darcy.veterinary.presentation.desktop.settings.ReportOutcome
import darcy.veterinary.presentation.desktop.settings.SaveReportButton
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.copyDay
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import java.nio.file.Path
import kotlinx.coroutines.delay

private val CardWidth = 600.dp
private val LockWidth = 440.dp
private val SetupTop = 8.dp

// Whole multiples of the Pomeranian's 32 pixels.
private val LockDog = 192.dp
private val StepDog = 256.dp

/** Shows [content] once the app is open. While it is locked again, [content] is kept but hidden. */
@Composable
fun AccessGate(
    access: AccessViewModel,
    backup: BackupViewModel,
    restores: RestorePages,
    help: HelpViewModel,
    content: @Composable () -> Unit
) {
    val stage = access.stage
    val open = stage == AccessStage.OPEN
    // Before the first unlocking there is nothing to keep, so no record is even read.
    var opened by remember { mutableStateOf(false) }
    SideEffect { if (open) opened = true }

    Box(Modifier.fillMaxSize().ignoreSecondClick { access.stage }) {
        if (open || opened) LockedContent(locked = !open, content)
        // Keyed, so that the next step starts with its text hidden and the focus in its own box.
        if (!open) {
            SideEffect { Errors.log?.page = stage.name }
            key(stage, access.forgotten) { AccessPage(access, backup, restores, help, stage) }
        }
    }
}

@Composable
private fun AccessPage(
    access: AccessViewModel,
    backup: BackupViewModel,
    restores: RestorePages,
    help: HelpViewModel,
    stage: AccessStage
) {
    val strings = LocalStrings.current
    // Bringing a copy back takes the place of the step it was asked for in.
    var restore: RestoreViewModel? by remember { mutableStateOf(null) }
    val dog = when {
        restore != null -> DogPlace.NONE
        stage == AccessStage.ENTER_PASSWORD && access.forgotten == null -> DogPlace.ABOVE
        else -> DogPlace.BESIDE
    }
    AccessCard(
        access.clinicName,
        // Also a question that closes, so that its second click doesn't reach what was behind it.
        shown = { listOf(restore, access.dataMissing, restore?.question, restore?.asksPassword, backup.question) },
        dog,
        // The steps of the first start stay where they are, whatever stands below them.
        atTop = restore == null && !access.dataMissing && access.setupStep != null
    ) {
        restore?.let { page ->
            RestoreStep(page, onBack = { restore = null })
            return@AccessCard
        }
        if (!access.dataMissing) access.setupStep?.let { SetupBlocks(it, access.setupDone) }
        if (access.forgotten == null) {
            access.restoreFailed?.let { Text(strings.message(it), color = DarcyTheme.colors.warning) }
        }
        val onFirstRestore = { restore = restores.page(RestoreFrom.FIRST_START) }
        if (access.dataMissing) {
            DataMissing(onFirstRestore, access::startEmpty)
            return@AccessCard
        }
        when (stage) {
            AccessStage.CLINIC_NAME, AccessStage.MAKE_PASSWORD -> {
                if (stage == AccessStage.CLINIC_NAME) ClinicNameStep(access) else MakePassword(access)
                if (access.offersRestore) OfferRestore(onFirstRestore)
            }
            AccessStage.ENTER_PASSWORD -> when (access.forgotten) {
                null -> EnterPassword(access)
                ForgottenStep.CODE -> EnterCode(access)
                ForgottenStep.NEW_PASSWORD -> ResetPassword(access)
            }
            // The password was given just now, so these two don't ask for it again.
            AccessStage.DATA_DAMAGED ->
                DataDamaged(help, onRestore = { restore = restores.page(RestoreFrom.SETTINGS) }, access::continueDamaged)
            AccessStage.SHOW_CODE -> ShowCode(access)
            AccessStage.CHOOSE_PLACE ->
                ChoosePlace(backup) { restore = restores.page(RestoreFrom.SETTINGS, folder = it) }
            AccessStage.OPEN -> Unit
        }
    }
}

/** Where the Pomeranian stands: over the lock screen, beside a step, or nowhere when a list needs the room. */
internal enum class DogPlace { ABOVE, BESIDE, NONE }

/**
 * One step on its own in the middle of the window, with the Pomeranian and the clinic's name, which is empty until
 * there is one. With [atTop] it starts at the same height whatever its own height is. A second click doesn't reach what
 * newly [shown] content brings.
 */
@Composable
internal fun AccessCard(
    clinicName: String,
    shown: () -> Any?,
    dog: DogPlace = DogPlace.NONE,
    atTop: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    @Composable
    fun Step(modifier: Modifier) = Column(
        modifier.ignoreSecondClick(shown).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content
    )

    ScrollArea(Modifier.fillMaxSize().padding(16.dp), centered = !atTop) {
        when (dog) {
            DogPlace.ABOVE -> {
                ClinicName(clinicName, DarcyTheme.pixelType.title, Modifier.widthIn(max = CardWidth))
                PixelImage(Pomeranian, LockDog, description = null)
                Step(Modifier.width(LockWidth))
            }
            DogPlace.BESIDE -> Row(
                if (atTop) Modifier.fillMaxWidth().padding(top = SetupTop) else Modifier,
                horizontalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterHorizontally),
                verticalAlignment = if (atTop) Alignment.Top else Alignment.CenterVertically
            ) {
                Column(
                    Modifier.width(StepDog),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    PixelImage(Pomeranian, StepDog, description = null)
                    ClinicName(clinicName, DarcyTheme.pixelType.clinic)
                }
                Step(Modifier.width(CardWidth))
            }
            DogPlace.NONE -> {
                ClinicName(clinicName, DarcyTheme.pixelType.clinic, Modifier.widthIn(max = CardWidth))
                Step(Modifier.widthIn(max = CardWidth).fillMaxWidth())
            }
        }
    }
}

/** As much of it as four lines take, and all of it under the mouse when that isn't enough. */
@Composable
private fun ClinicName(name: String, style: TextStyle, modifier: Modifier = Modifier) {
    if (name.isEmpty()) return
    var cut by remember(name, style) { mutableStateOf(false) }
    val text: @Composable () -> Unit = {
        Text(
            name, style = style, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis,
            onTextLayout = { cut = it.hasVisualOverflow }
        )
    }
    if (cut) Tooltip(name, modifier, text) else Box(modifier) { text() }
}

/** The steps of the first start by their names, the ones that are [done] filled. */
@Composable
private fun SetupBlocks(step: Int, done: List<Boolean>) {
    val strings = LocalStrings.current
    VisitBlocks(
        step,
        names = listOf(strings.clinicNameLabel, strings.passwordLabel, strings.recoveryCode, strings.setupBackup),
        current = step, filled = done, wide = true
    )
}

/** The way back is at the top, as the list can be long. */
@Composable
internal fun RestoreStep(page: RestoreViewModel, onBack: () -> Unit) {
    val strings = LocalStrings.current
    QuietButton(strings.back, onBack)
    Heading(strings.restoreFromBackup, null)
    RestoreList(page, listOf(strings))
}

/** In place of making a password, so that nobody starts an empty clinic by accident. */
@Composable
private fun DataMissing(onRestore: () -> Unit, onStartEmpty: () -> Unit) {
    val strings = LocalStrings.current
    Heading(strings.dataMissingTitle, strings.dataMissingBody)
    Answers {
        QuietButton(strings.startEmpty, onStartEmpty)
        Spacer(Modifier.weight(1f))
        MainButton(strings.restoreFromBackup, onRestore)
    }
}

/** Under the first step, for a PC that takes the place of another one. */
@Composable
private fun OfferRestore(onRestore: () -> Unit) {
    val strings = LocalStrings.current
    Box(Modifier.fillMaxWidth().height(2.dp).background(DarcyTheme.colors.border))
    Text(strings.restoreOffer, color = DarcyTheme.colors.textSecondary)
    QuietButton(strings.restoreFromBackup, onRestore)
}

@Composable
private fun DataDamaged(help: HelpViewModel, onRestore: () -> Unit, onContinue: () -> Unit) {
    val strings = LocalStrings.current
    Heading(strings.dataDamagedTitle, strings.dataDamagedBody)
    SaveReportButton(help, listOf(strings))
    ReportOutcome(help, listOf(strings))
    Answers {
        QuietButton(strings.continueForNow, onContinue)
        Spacer(Modifier.weight(1f))
        MainButton(strings.restoreTitle, onRestore)
    }
}

/** What a restore came to, on the page that follows it, and which password applies if that has changed. */
@Composable
internal fun RestoredLine(restored: Restored, tellPassword: Boolean = restored.withItsPassword) {
    val strings = LocalStrings.current
    Text(strings.restoredTo(strings.copyDay(restored.to, restored.now)), fontWeight = FontWeight.Bold)
    if (tellPassword) Text(strings.restoreUsesOldPassword)
}

@Composable
private fun ColumnScope.MakePassword(access: AccessViewModel) {
    val strings = LocalStrings.current
    access.restored?.let { RestoredLine(it, tellPassword = false) }
    Heading(strings.makePasswordTitle, strings.makePasswordBody)
    NewPassword(access, strings.passwordLabel, access::makePassword)
    MainButton(strings.next, access::makePassword, enabled = !access.busy, modifier = Modifier.align(Alignment.End))
}

@Composable
private fun EnterPassword(access: AccessViewModel) {
    val strings = LocalStrings.current
    // Otherwise there is nothing to know for unlocking: the password is the same as before.
    access.restored?.takeIf { it.withItsPassword }?.let { RestoredLine(it) }
    PasswordField(
        strings.passwordLabel, access.password, access::changePassword,
        access.errorIf(UiMessage.PASSWORD_WRONG), focusWhenReady(access), access::unlock
    )
    WaitLine(access.wait)
    Failure(access)
    // Beside each other as elsewhere: the way out at the left, the main button at the right.
    Answers {
        QuietButton(strings.forgotPassword, access::forgot, enabled = !access.busy)
        Spacer(Modifier.weight(1f))
        MainButton(strings.unlock, access::unlock, enabled = access.canTry && access.password.isNotEmpty())
    }
}

@Composable
private fun EnterCode(access: AccessViewModel) {
    val strings = LocalStrings.current
    Heading(strings.forgotPassword, strings.forgottenBody)
    LabeledField(
        strings.recoveryCode, access.typedCode, access::changeCode,
        error = access.errorIf(UiMessage.CODE_WRONG), focus = focusWhenReady(access), onEnter = access::checkCode
    )
    WaitLine(access.wait)
    Failure(access)
    Answers {
        QuietButton(strings.back, access::backToPassword, enabled = !access.busy)
        Spacer(Modifier.weight(1f))
        MainButton(strings.next, access::checkCode, enabled = access.canTryCode)
    }
}

@Composable
private fun ResetPassword(access: AccessViewModel) {
    val strings = LocalStrings.current
    Heading(strings.newPasswordTitle, null)
    NewPassword(access, strings.newPasswordLabel, access::resetPassword)
    WaitLine(access.wait)
    Answers {
        QuietButton(strings.back, access::backToPassword, enabled = !access.busy)
        Spacer(Modifier.weight(1f))
        MainButton(strings.save, access::resetPassword, enabled = access.canTry)
    }
}

/** A new password, typed twice. */
@Composable
private fun NewPassword(access: AccessViewModel, label: String, onEnter: () -> Unit) {
    val strings = LocalStrings.current
    Text(strings.passwordRule, color = DarcyTheme.colors.textSecondary)
    PasswordField(
        label, access.password, access::changePassword,
        access.errorIf(UiMessage.PASSWORD_TOO_SHORT), focusWhenReady(access), onEnter
    )
    PasswordField(
        strings.passwordAgainLabel, access.passwordAgain, access::changePasswordAgain,
        access.errorIf(UiMessage.PASSWORDS_DIFFER), onEnter = onEnter
    )
    Failure(access)
}

@Composable
private fun ShowCode(access: AccessViewModel) {
    val strings = LocalStrings.current
    val code = access.code
    if (code == null) {
        // Nothing yet about what a new code does: when it can't be saved, an older one may still work.
        Heading(strings.recoveryCode, null)
        if (access.busy) {
            Text(strings.makingCode, color = DarcyTheme.colors.textSecondary)
            return
        }
        Failure(access)
        ContinueHint(access)
        Answers {
            ContinueButton(access)
            Spacer(Modifier.weight(1f))
            MainButton(strings.tryAgain, access::prepareCode)
        }
        return
    }

    Heading(strings.saveCodeTitle, strings.saveCodeBody)

    Text(
        code,
        Modifier.fillMaxWidth().frame(DarcyTheme.colors.textPrimary, 3.dp).padding(16.dp),
        // Letters of one width are easy to copy by hand. No code has 0, O, 1, I or L, which look alike.
        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 30.sp, textAlign = TextAlign.Center
    )
    CodePrinting(access.codePrinter)
    Failure(access)
    ContinueHint(access)
    Answers {
        // The keyboard starts on neither button, so that an Enter meant for the last page can't confirm this one.
        QuietButton(
            strings.print, { access.codePrinter.print(code, strings) },
            enabled = !access.codePrinter.printerBusy && !access.codePrinter.searching
        )
        if (access.canContinue) Spacer(Modifier.width(12.dp))
        ContinueButton(access)
        Spacer(Modifier.weight(1f))
        MainButton(strings.codeSaved, access::confirmCode, enabled = !access.busy)
    }
}

/** The second copy, before the app is used for the first time. */
@Composable
private fun ChoosePlace(backup: BackupViewModel, onRestore: (Path) -> Unit) {
    val strings = LocalStrings.current
    Heading(strings.choosePlaceTitle, strings.choosePlaceBody)
    if (backup.placeForgotten) Text(strings.placeForgotten, color = DarcyTheme.colors.warning)
    BackupNotes()
    PlaceProgress(backup)
    Answers {
        // Never locked: a folder that hangs must not keep the clinic from its records.
        QuietButton(strings.choosePlaceLater, backup::skipPlace)
        Spacer(Modifier.weight(1f))
        MainButton(strings.choosePlace, { backup.choosePlace(strings.choosePlace) }, enabled = !backup.choosing)
    }
    PlaceDialog(backup, onRestore)
}

@Composable
private fun ContinueHint(access: AccessViewModel) {
    if (access.canContinue) Text(LocalStrings.current.continueHint, color = DarcyTheme.colors.textSecondary)
}

/** The way past a code that can't be saved. Not there otherwise. */
@Composable
internal fun ContinueButton(access: AccessViewModel) {
    if (access.canContinue) QuietButton(LocalStrings.current.continueForNow, access::continueForNow)
}

/** The printers to choose from when that is needed, and what became of printing. */
@Composable
private fun CodePrinting(printer: CodePrinter) {
    val strings = LocalStrings.current
    val quiet = DarcyTheme.colors.textSecondary
    val warning = DarcyTheme.colors.warning

    if (printer.choosing) {
        Text(strings.printerLabel, fontWeight = FontWeight.Bold)
        when {
            printer.searching -> Text(strings.searchingPrinters, color = quiet)
            printer.printers.isEmpty() -> Text(strings.codeNoPrinters, color = quiet)
            else -> ChoiceRow(printer.printers, printer.chosen, { it }, printer::choosePrinter)
        }
        Text(strings.paperLabel, fontWeight = FontWeight.Bold)
        ChoiceRow(PaperSize.entries, printer.paper, ::paperName, printer::choosePaper)
    }
    when {
        printer.sending -> Text(strings.sendingToPrinter, color = quiet)
        printer.printerBusy -> Text(strings.sendingAnotherReceipt, color = quiet)
        else -> when (val message = printer.message) {
            null -> Unit
            UiMessage.SENT_TO_PRINTER -> Text(strings.codeSent)
            UiMessage.PRINTER_NOT_CHOSEN -> Text(strings.message(message), color = warning)
            else -> Text(strings.codePrintFailed, color = warning)
        }
    }
}

@Composable
internal fun Warning(text: String) = Text(text, color = DarcyTheme.colors.warning)

@Composable
internal fun Heading(title: String, body: String?) {
    Text(title, style = DarcyTheme.pixelType.heading)
    body?.let { Text(it, color = DarcyTheme.colors.textSecondary) }
}

@Composable
internal fun Answers(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

/** Says how long the next try has to wait, and counts it down. */
@Composable
internal fun WaitLine(wait: TryWait) {
    val seconds = wait.seconds ?: return
    LaunchedEffect(wait) {
        while (true) {
            wait.update()
            delay(200)
        }
    }
    Text(LocalStrings.current.waitSeconds(seconds), color = DarcyTheme.colors.warning)
}

/** What went wrong when it isn't about one of the boxes. */
@Composable
private fun Failure(access: AccessViewModel) {
    access.errorIf(UiMessage.ACCESS_FAILED)?.let { Text(it, color = DarcyTheme.colors.warning) }
}

@Composable
internal fun AccessViewModel.errorIf(shownHere: UiMessage): String? =
    if (message == shownHere) LocalStrings.current.message(shownHere) else null

/**
 * For the first box of a page: it has the keyboard when the page appears, and gets it back after a try, because a
 * pressed button loses it while it is locked.
 */
@Composable
internal fun focusWhenReady(access: AccessViewModel): FocusRequester {
    val box = remember { FocusRequester() }
    LaunchedEffect(access.busy) { if (!access.busy) box.requestFocus() }
    return box
}
