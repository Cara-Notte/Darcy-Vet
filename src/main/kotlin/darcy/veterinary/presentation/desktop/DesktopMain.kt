package darcy.veterinary.presentation.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocalization
import androidx.compose.ui.platform.PlatformLocalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.LocalWindowExceptionHandlerFactory
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowExceptionHandler
import androidx.compose.ui.window.WindowExceptionHandlerFactory
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.window.application
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.SingleOpening
import darcy.veterinary.infrastructure.diagnostics.ErrorLog
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.infrastructure.diagnostics.ProblemReport
import darcy.veterinary.presentation.desktop.access.AccessGate
import darcy.veterinary.presentation.desktop.backup.ClosingPage
import darcy.veterinary.presentation.desktop.backup.RestoreFrom
import darcy.veterinary.presentation.desktop.backup.WhileWaiting
import darcy.veterinary.presentation.desktop.shell.AppShell
import darcy.veterinary.presentation.desktop.shell.BOTH
import darcy.veterinary.presentation.desktop.shell.CrashText
import darcy.veterinary.presentation.desktop.shell.StartupFailureScreen
import darcy.veterinary.presentation.desktop.shell.handleCrash
import darcy.veterinary.presentation.desktop.shell.handleUncaught
import darcy.veterinary.presentation.desktop.shell.showCrashWindow
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.stringsFor
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.components.pomeranianIcon
import darcy.veterinary.presentation.desktop.theme.DarcyVetTheme
import darcy.veterinary.presentation.desktop.theme.LocalMotion
import darcy.veterinary.presentation.desktop.theme.windowsAnimates
import darcy.veterinary.presentation.print.WindowsReceiptPrinter
import java.awt.AWTEvent
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.Toolkit
import java.awt.event.InputEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** For what happens on other threads. Null until it is made. */
@Volatile
private var openedSession: DesktopSession? = null

/** Kept until the process ends, so no second window can open meanwhile. */
private var heldOpening: SingleOpening? = null

private const val TICK_MILLIS = 5_000L

@OptIn(ExperimentalComposeUiApi::class)
fun main(arguments: Array<String>) {
    val config = DatabaseConfig.fromSystemProperties()
    // First, so that whatever goes wrong from here on is noted and told.
    val log = ErrorLog(config.logDirectory)
    Errors.log = log
    val main = Thread.currentThread()
    val onCrash = { text: CrashText ->
        // The name is part of what may be broken.
        val title = runCatching { openedSession?.clinicName }.getOrNull() ?: IndonesianStrings.untitledWindow
        val dark = runCatching { openedSession?.appearance == AppAppearance.DARK }.getOrDefault(false)
        showCrashWindow(
            text, openedSession?.report ?: ProblemReport(log) { listOf("The window was not made yet") }, title, dark
        )
    }
    Thread.setDefaultUncaughtExceptionHandler { _, error -> handleUncaught(error, openedSession, main, onCrash) }
    log.tidy()

    val session = DesktopSession(
        config, WindowsReceiptPrinter(), resetPassword = asksToResetPassword(arguments), hold = { holdData(config) }
    )
    openedSession = session
    // For whoever is helping. The window itself never shows it.
    when (val startup = session.startup) {
        is Startup.Failed -> startup.error.printStackTrace()
        is Startup.Damaged -> startup.error?.printStackTrace()
        else -> Unit
    }

    Toolkit.getDefaultToolkit().systemEventQueue.push(UseWatcher(session::touched))

    // In place of Compose's own window, which shows the error's message.
    val crashes = WindowExceptionHandlerFactory {
        WindowExceptionHandler { error -> handleCrash(error, session, show = onCrash) }
    }
    application {
        // Asked once and beside the start, which doesn't wait for it. Nothing moves until the answer is there.
        val animates by produceState(false) { value = withContext(Dispatchers.IO) { windowsAnimates() } }
        CompositionLocalProvider(LocalWindowExceptionHandlerFactory provides crashes, LocalMotion provides animates) {
            Window(
                onCloseRequest = { session.close(::exitApplication) },
                title = windowTitle(session),
                icon = windowIcon(session.appearance),
                state = rememberWindowState(placement = WindowPlacement.Maximized, width = 1200.dp, height = 760.dp)
            ) {
                LaunchedEffect(Unit) { window.minimumSize = Dimension(1024, 700) }
                LaunchedEffect(session) {
                    while (true) {
                        delay(TICK_MILLIS)
                        session.tick()
                    }
                }
                SessionWindow(session, onClose = ::exitApplication)
            }
        }
    }
}

/** The Pomeranian as CARA drew it for the mode: the dark one on light, the white one on dark. */
@Composable
internal fun windowIcon(appearance: AppAppearance) = pomeranianIcon(appearance == AppAppearance.DARK)

/** The clinic's name. A start that failed, which is told in both languages, has the Indonesian words instead. */
internal fun windowTitle(session: DesktopSession): String =
    session.clinicName ?: stringsFor(session.language ?: AppLanguage.INDONESIAN).untitledWindow

/** Keeps other windows out until the process ends. Nothing may touch the data before that, so this says why if it can't. */
private fun holdData(config: DatabaseConfig): Startup.Stopped? =
    try {
        // Asked again each time the data is opened anew, when this window has it already.
        if (heldOpening == null) heldOpening = SingleOpening.tryOpen(config.dataDirectory)
        if (heldOpening == null) Startup.AlreadyOpen else null
    } catch (error: Throwable) {
        Startup.Failed(null, error)
    }

/**
 * Asks [touched] at every key, click, wheel and mouse movement whether the window may have it. It is a queue and not
 * an AWTEventListener, because the window also acts on a click that such a listener consumed.
 */
internal class UseWatcher(private val touched: () -> Boolean) : EventQueue() {
    private var failed = false

    override fun dispatchEvent(event: AWTEvent) {
        if (event !is InputEvent || mayPass()) super.dispatchEvent(event)
    }

    /** An error here must not leave the clinic with an app that takes no keys or clicks. */
    private fun mayPass(): Boolean = try {
        touched()
    } catch (error: Exception) {
        // Once, as it would come back at every movement of the mouse.
        if (!failed) Errors.note(error, "lock")
        failed = true
        true
    }
}

/** The app, or why it can't be used. [onClose] closes the window. */
@Composable
internal fun SessionWindow(session: DesktopSession, onClose: () -> Unit = {}) {
    when (val startup = session.startup) {
        is Startup.Ready -> {
            val stage = session.stage
            // Keyed, so that nothing on screen remembers data from before a restore.
            key(startup) { DarcyVetApp(startup.runtime, session.closing, session.waiting, session.waitingNote) }
            SideEffect { session.drew(stage) }
        }
        is Startup.Stopped -> key(startup) {
            SideEffect { Errors.log?.page = startup.javaClass.simpleName }
            Themed(session.appearance) {
                val restore = remember {
                    if (startup !is Startup.Damaged) return@remember null
                    session.restores.page(RestoreFrom.DAMAGED).also { if (session.restoreFailed) it.tellFailed() }
                }
                WhileWaiting(session.waiting, BOTH, session.waitingNote) {
                    StartupFailureScreen(startup, session.help, session::retry, onClose, restore)
                }
            }
        }
    }
}

/**
 * The app in the language and appearance the user chose. Both take effect as soon as they change.
 * While [closing] nothing of it is there any more. While [waiting] it is only hidden.
 */
@Composable
internal fun DarcyVetApp(
    runtime: DesktopRuntime,
    closing: Boolean = false,
    waiting: Waiting? = null,
    waitingNote: WaitingNote? = null
) {
    val settings = runtime.settings.settings
    val strings = stringsFor(settings.language)
    InLanguage(strings) {
        Themed(settings.appearance) {
            if (closing) {
                ClosingPage()
            } else {
                WhileWaiting(waiting, listOf(strings), waitingNote) {
                    AccessGate(runtime.access, runtime.backupPage, runtime.restores, runtime.help) { AppShell(runtime) }
                }
            }
        }
    }
}

/** The app's own text, and that of the right-click menu in text boxes, in one language. */
@Composable
internal fun InLanguage(strings: Strings, content: @Composable () -> Unit) {
    val textMenu = object : PlatformLocalization {
        override val cut = strings.cut
        override val copy = strings.copy
        override val paste = strings.paste
        override val selectAll = strings.selectAll
    }
    CompositionLocalProvider(LocalStrings provides strings, LocalLocalization provides textMenu, content = content)
}

@Composable
private fun Themed(appearance: AppAppearance, content: @Composable () -> Unit) {
    DarcyVetTheme(appearance) {
        Surface(Modifier.fillMaxSize(), color = DarcyTheme.colors.background, content = content)
    }
}
