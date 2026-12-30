package darcy.veterinary.presentation.desktop.shell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.text.UiMessage
import java.nio.file.Path

sealed interface Screen {
    data object Today : Screen
    data class NewVisit(val petId: String? = null) : Screen
    data class VisitDetail(val visitId: String) : Screen
    data object Pets : Screen
    data class PetDetail(val petId: String) : Screen

    /** The form for one more pet of an owner, opened from the page of one they have. */
    data class AddPet(val ownerId: String) : Screen
    data object Reports : Screen
    data object Settings : Screen

    /** Opened from Pengaturan, as are [Appearance], [Security] and [Help]. */
    data object PriceList : Screen

    data object Appearance : Screen
    data object Security : Screen
    data object Help : Screen

    /** Opened from Pengaturan. [notice] says why, when the user was sent here to finish setting up. */
    data class ReceiptSettings(val notice: UiMessage? = null) : Screen

    /** Opened from Pengaturan, and from a notice on Hari ini. */
    data object Backup : Screen

    /** Bringing a copy back, opened from [Backup]. [folder] is one with copies that the user has just picked. */
    data class Restore(val folder: Path? = null) : Screen
}

/** For the error notes. What kind of page it is, and never which visit or pet. */
val Screen.pageName: String get() = javaClass.simpleName

/** The entries of the side menu, each with the screen it opens. */
enum class MenuItem(val target: Screen) {
    TODAY(Screen.Today),
    PETS(Screen.Pets),
    REPORTS(Screen.Reports),
    SETTINGS(Screen.Settings)
}

/** The section of the app a screen belongs to. */
val Screen.menuItem: MenuItem
    get() = when (this) {
        Screen.Today, is Screen.NewVisit, is Screen.VisitDetail -> MenuItem.TODAY
        Screen.Pets, is Screen.PetDetail, is Screen.AddPet -> MenuItem.PETS
        Screen.Reports -> MenuItem.REPORTS
        Screen.Settings, Screen.PriceList, is Screen.ReceiptSettings, Screen.Appearance, Screen.Security,
        Screen.Backup, is Screen.Restore, Screen.Help -> MenuItem.SETTINGS
    }

/** Which screen is showing, and the question asked before unsaved typing would be lost. */
class AppShellViewModel {
    var screen: Screen by mutableStateOf(Screen.Today)
        private set

    /** Whether the screen showing was come back to, so that it may be as it was left. */
    var cameBack = false
        private set

    /** The screen that was left by going back to the one showing, so that it can point to where one was. */
    var cameFrom: Screen? = null
        private set

    /** The screens passed through to get here, for going back. */
    private val way = mutableListOf<Screen>()

    /** What was asked for while there was unsaved typing, kept until the user answers. */
    private var waiting: (() -> Unit)? by mutableStateOf(null)

    val pendingLeave: Boolean
        get() = waiting != null

    /**
     * Set by a screen with a form, so that leaving it asks first. Reset after every navigation.
     * A screen that has just saved must report false here before it calls [open] or [replace].
     */
    var hasUnsavedChanges: () -> Boolean = { false }

    /** Goes on to [screen], so that [back] returns here. */
    fun open(screen: Screen) = go(screen) { way += this.screen }

    /** Shows [screen] in place of this one, such as what a finished form made. */
    fun replace(screen: Screen) = go(screen) {}

    /** Starts at a section of the side menu, with nothing to go back to. */
    fun openFromMenu(screen: Screen) = go(screen) { way.clear() }

    /** Where the user came from, or the section's first screen. */
    fun back() = leave {
        val left = screen
        show(way.removeLastOrNull() ?: screen.menuItem.target)
        cameBack = true
        cameFrom = left
    }

    fun requestExit(onExit: () -> Unit) = leave(onExit)

    fun discardAndLeave() {
        val action = waiting ?: return
        waiting = null
        action()
    }

    fun stay() {
        waiting = null
    }

    private fun go(screen: Screen, remember: () -> Unit) {
        if (screen == this.screen) return
        leave {
            remember()
            show(screen)
        }
    }

    private fun show(screen: Screen) {
        this.screen = screen
        cameBack = false
        cameFrom = null
        // Before the page is made, as that can already fail.
        Errors.log?.page = screen.pageName
        hasUnsavedChanges = { false }
    }

    private fun leave(action: () -> Unit) {
        if (hasUnsavedChanges()) waiting = action else action()
    }
}
