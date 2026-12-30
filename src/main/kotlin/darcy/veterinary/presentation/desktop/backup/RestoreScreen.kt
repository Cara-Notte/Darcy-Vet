package darcy.veterinary.presentation.desktop.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import darcy.veterinary.infrastructure.backup.RestorableCopy
import darcy.veterinary.presentation.desktop.Waiting
import darcy.veterinary.presentation.desktop.WaitingNote
import darcy.veterinary.presentation.desktop.access.LockedContent
import darcy.veterinary.presentation.desktop.access.WaitLine
import darcy.veterinary.presentation.desktop.components.ConfirmDialog
import darcy.veterinary.presentation.desktop.components.PasswordField
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.ignoreClickAfterMoving
import darcy.veterinary.presentation.desktop.pixel.PixelImage
import darcy.veterinary.presentation.desktop.pixel.Pomeranian
import darcy.veterinary.presentation.desktop.settings.SettingsPage
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.copyDay
import darcy.veterinary.presentation.desktop.text.copyTime
import darcy.veterinary.presentation.desktop.theme.DarcyTheme

private val PageWidth = 760.dp

/** "Pulihkan data" in Pengaturan. [onBack] returns to the page about the copies. */
@Composable
fun RestoreScreen(viewModel: RestoreViewModel, onBack: () -> Unit) {
    val strings = LocalStrings.current
    SettingsPage(strings.restoreTitle, onBack) {
        Column(Modifier.widthIn(max = PageWidth)) { RestoreList(viewModel, listOf(strings)) }
    }
}

/**
 * The copies to choose from, with the questions that follow. Written in each of [languages], as it is also part of
 * the window that has to show both.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RestoreList(viewModel: RestoreViewModel, languages: List<Strings>) {
    val copies = viewModel.copies
    DisposableEffect(viewModel) { onDispose { viewModel.left() } }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Said(languages) { restoreExplained }
        // Above the list, which can be long.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (viewModel.canPickFolder) {
                val pickFolder = languages.label { pickBackupFolder }
                QuietButton(pickFolder, { viewModel.pickFolder(pickFolder) })
            }
            val pickFile = languages.label { pickOtherFile }
            QuietButton(pickFile, { viewModel.pickFile(pickFile) })
        }
        viewModel.message?.let { message -> Said(languages, DarcyTheme.colors.warning) { message(message) } }
        val lines = copies.map { it.takenAt to it.digest }
        if (copies.isNotEmpty()) {
            Column(
                // The message is above them, so it moves them too.
                Modifier.ignoreClickAfterMoving(listOfNotNull(viewModel.message) + lines),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Keyed, so that a press that began on one copy can't end on another.
                copies.forEachIndexed { index, copy -> key(lines[index]) { CopyLine(copy, viewModel, languages) } }
            }
        }
        // Below them, so that its going away moves nothing.
        when {
            viewModel.searching && copies.isEmpty() -> Said(languages) { searchingCopies }
            viewModel.searching -> Said(languages) { searchingMoreCopies }
            copies.isEmpty() -> {
                Said(languages, style = TextStyle(fontWeight = FontWeight.Bold)) { noCopiesHere }
                Said(languages) { noCopiesNext(viewModel.canPickFolder) }
            }
        }
    }
    if (viewModel.asksPassword) PasswordQuestion(viewModel)
    viewModel.question?.let { RestoreQuestion(it, viewModel, languages) }
}

@Composable
private fun CopyLine(copy: RestorableCopy, viewModel: RestoreViewModel, languages: List<Strings>) {
    val colors = DarcyTheme.colors
    // A line under each, and no box around it.
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                val line = 2.dp.roundToPx().toFloat()
                drawRect(colors.border, Offset(0f, size.height - line), Size(size.width, line))
            }
            .padding(top = 4.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                languages.label { copyTime(copy.takenAt, viewModel.now).replaceFirstChar(Char::uppercaseChar) },
                style = DarcyTheme.pixelType.small
            )
            Text(languages.label { places(copy) }, color = colors.textSecondary)
            Text(languages.label { copyContents(copy.owners, copy.pets) })
        }
        QuietButton(languages.label { restoreThis }, { viewModel.choose(copy) })
    }
}

private fun Strings.places(copy: RestorableCopy): String =
    listOfNotNull(copyOnPc.takeIf { copy.onPc }, copyInFolder.takeIf { copy.inPlace }).joinToString(", ")

@Composable
private fun PasswordQuestion(viewModel: RestoreViewModel) {
    val strings = LocalStrings.current
    val message = viewModel.passwordMessage
    val box = remember { FocusRequester() }
    ConfirmDialog(
        title = strings.restorePasswordTitle,
        body = strings.restorePasswordBody,
        confirm = strings.next,
        dismiss = strings.back,
        onConfirm = viewModel::checkPassword,
        onDismiss = viewModel::drop,
        confirmEnabled = viewModel.canTry,
        firstFocus = box
    ) {
        // Back to the box that was emptied, as the button that had the focus was locked meanwhile.
        LaunchedEffect(message) { if (message != null) box.requestFocus() }
        PasswordField(
            strings.passwordLabel, viewModel.password, viewModel::changePassword,
            message?.let(strings::message), box, viewModel::checkPassword
        )
        WaitLine(viewModel.wait)
    }
}

@Composable
private fun RestoreQuestion(copy: RestorableCopy, viewModel: RestoreViewModel, languages: List<Strings>) {
    ConfirmDialog(
        title = languages.label { restoreQuestion },
        body = languages.joinToString("\n\n") { strings ->
            val body = strings.restoreBody(strings.copyDay(copy.takenAt, viewModel.now), viewModel.oldData)
            val password = if (copy.hasPassword) strings.restoreUsesOldPassword else strings.restoreThenNewPassword
            listOfNotNull(body, password.takeIf { viewModel.from == RestoreFrom.DAMAGED }).joinToString(" ")
        },
        confirm = languages.label { restoreConfirm },
        dismiss = languages.label { restoreDismiss },
        onConfirm = viewModel::confirm,
        onDismiss = viewModel::drop
    ) {
        Text(languages.label { copyContents(copy.owners, copy.pets) }, fontWeight = FontWeight.Bold)
    }
}

/**
 * Keeps [content] and all it remembers, but shows only what is being done while the window is [waiting]. It shows no
 * record either.
 */
@Composable
internal fun WhileWaiting(
    waiting: Waiting?,
    languages: List<Strings>,
    note: WaitingNote? = null,
    content: @Composable () -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        LockedContent(locked = waiting != null, content)
        if (waiting != null) WaitingPage(waiting, languages, note)
    }
}

@Composable
internal fun WaitingPage(waiting: Waiting, languages: List<Strings>, note: WaitingNote? = null) {
    WaitingBlock {
        val title = DarcyTheme.pixelType.heading
        when (waiting) {
            Waiting.OPENING -> Said(languages, style = title, centered = true) { openingData }
            Waiting.RESTORING -> {
                Said(languages, style = title, centered = true) { restoring }
                Said(languages, DarcyTheme.colors.textSecondary, centered = true) { restoringNote }
            }
        }
        when (note) {
            null -> Unit
            WaitingNote.LONG -> Said(languages, centered = true) { restoringLong }
            WaitingNote.CLOSING -> Said(languages, centered = true) { closingSoon }
        }
    }
}

private const val NOT_YET_MILLIS = 300L

/**
 * The Pomeranian and what is being waited for, in the middle of the window. It is there for a screen reader at once, but
 * seen only after a moment, so that a short wait doesn't flash a page.
 */
@Composable
internal fun WaitingBlock(content: @Composable ColumnScope.() -> Unit) {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // By the time of the pictures, so that it needs no clock of its own.
        val start = withFrameMillis { it }
        while (withFrameMillis { it } - start < NOT_YET_MILLIS) Unit
        late = true
    }
    Column(
        Modifier.fillMaxSize().graphicsLayer { alpha = if (late) 1f else 0f }.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PixelImage(Pomeranian, 192.dp, description = null)
        content()
    }
}

/** One short text in each language, side by side, for where there is room for only one line. */
internal fun List<Strings>.label(text: Strings.() -> String): String = map(text).distinct().joinToString(" / ")

/** A sentence in each language, the later ones below in quieter text. [centered] is for the middle of a window. */
@Composable
internal fun Said(
    languages: List<Strings>,
    color: Color = DarcyTheme.colors.textPrimary,
    style: TextStyle = TextStyle.Default,
    centered: Boolean = false,
    text: Strings.() -> String
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    ) {
        languages.forEachIndexed { index, strings ->
            val isLater = index > 0 && color == DarcyTheme.colors.textPrimary
            Text(
                strings.text(),
                color = if (isLater) DarcyTheme.colors.textSecondary else color,
                textAlign = if (centered) TextAlign.Center else null,
                style = DarcyTheme.body.merge(style)
            )
        }
    }
}
