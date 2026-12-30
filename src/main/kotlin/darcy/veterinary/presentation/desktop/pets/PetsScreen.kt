package darcy.veterinary.presentation.desktop.pets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import darcy.veterinary.domain.model.Owner
import darcy.veterinary.presentation.desktop.access.LocalLocked
import darcy.veterinary.presentation.desktop.components.DiscardDialog
import darcy.veterinary.presentation.desktop.components.LabeledField
import darcy.veterinary.presentation.desktop.components.LazyScrollArea
import darcy.veterinary.presentation.desktop.components.MainButton
import darcy.veterinary.presentation.desktop.components.OwnerLine
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.ScrollArea
import darcy.veterinary.presentation.desktop.components.ignoreSecondClick
import darcy.veterinary.presentation.desktop.newvisit.PetFormFields
import darcy.veterinary.presentation.desktop.newvisit.PetFormWidth
import darcy.veterinary.presentation.desktop.newvisit.finderResults
import darcy.veterinary.presentation.desktop.settings.PageTitle
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.today.PageEnd
import darcy.veterinary.presentation.desktop.today.PageStart

private val PageSides = PaddingValues(start = PageStart, end = PageEnd)

/** A form that scrolls. It keeps room of its own around what is in it, for the focus ring. */
private val FormArea = Modifier.fillMaxSize().padding(start = PageStart - 6.dp, top = 6.dp)

/**
 * Finding an owner or a pet. The main button is at the bottom, outside what scrolls. With [typeAtOnce] the search box
 * has the keyboard as the page opens, which it must not take from a row that is come back to.
 */
@Composable
fun PetsScreen(
    viewModel: PetsViewModel,
    onBack: (() -> Unit)? = null,
    typeAtOnce: Boolean = true,
    onOpen: (Screen) -> Unit
) {
    val strings = LocalStrings.current
    val owner = viewModel.owner
    val editing = viewModel.editing
    val searchBox = remember { FocusRequester() }
    val locked = LocalLocked.current
    // Only as the page opens, not after a form on it, and never from behind the lock screen.
    LaunchedEffect(Unit) { if (typeAtOnce && !locked && owner == null && editing == null) searchBox.requestFocus() }

    Column(
        Modifier
            .fillMaxSize()
            .ignoreSecondClick { Triple(viewModel.owner, viewModel.editing, viewModel.pendingDiscard) }
    ) {
        PageTitle(
            when {
                owner != null -> strings.addPetTitle
                editing != null -> strings.editOwner
                else -> strings.menuPets
            }
        )
        // Keyed, so a form starts at its top.
        key(owner, editing) {
            Column(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    owner != null -> AddPet(viewModel, owner)
                    editing != null -> EditOwner(viewModel)
                    else -> Search(viewModel, searchBox, onOpen)
                }
            }
        }
        Footer(viewModel, onOpen, onBack ?: viewModel::closeForm)
    }

    if (viewModel.pendingDiscard) {
        DiscardDialog(viewModel::discard, viewModel::keepTyping)
    }
}

@Composable
private fun Search(viewModel: PetsViewModel, box: FocusRequester, onOpen: (Screen) -> Unit) {
    val strings = LocalStrings.current

    Column(Modifier.padding(PageSides).padding(top = 12.dp, bottom = 8.dp)) {
        LabeledField(strings.searchLabel, viewModel.query, viewModel::changeQuery, focus = box)
    }
    LazyScrollArea(Modifier.fillMaxSize(), edgeToEdge = true) {
        finderResults(
            viewModel.results,
            // An old row, still there while a search is out, opens nothing.
            onPet = { if (viewModel.resultsAreCurrent) onOpen(Screen.PetDetail(it.petId)) },
            onAddPet = viewModel::startPetFor,
            onEditOwner = viewModel::editOwner,
            sides = PageSides
        )
        if (viewModel.nothingFound) {
            item {
                Text(strings.noMatches, Modifier.padding(PageSides).padding(top = 12.dp), color = DarcyTheme.colors.textSecondary)
            }
        }
    }
}

@Composable
private fun AddPet(viewModel: PetsViewModel, owner: Owner) {
    Column(Modifier.padding(PageSides).padding(top = 12.dp, bottom = 4.dp)) { OwnerLine(owner.fullName, owner.phoneNumber) }
    ScrollArea(FormArea) {
        Column(Modifier.widthIn(max = PetFormWidth)) {
            PetFormFields(viewModel.petForm, viewModel::changePet, viewModel::breedsUsed, viewModel.message)
        }
    }
}

@Composable
private fun EditOwner(viewModel: PetsViewModel) {
    ScrollArea(FormArea) {
        Column(Modifier.widthIn(max = PetFormWidth), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OwnerCorrection(viewModel.ownerForm, viewModel.message, viewModel::changeOwner)
        }
    }
}

/** What was said and the buttons, under a line of their own. While searching it is only there when it has something. */
@Composable
private fun Footer(viewModel: PetsViewModel, onOpen: (Screen) -> Unit, onBack: () -> Unit) {
    val strings = LocalStrings.current
    val colors = DarcyTheme.colors
    val inForm = viewModel.owner != null || viewModel.editing != null
    if (!inForm && viewModel.message == null && !viewModel.nothingFound) return

    Spacer(Modifier.fillMaxWidth().height(2.dp).background(colors.border))
    Column(Modifier.padding(PageSides).padding(top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        viewModel.message?.let {
            Text(strings.message(it), color = if (it == UiMessage.SAVED) colors.textPrimary else colors.warning)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (inForm) QuietButton(strings.back, onBack)
            Spacer(Modifier.weight(1f))
            when {
                viewModel.editing != null -> MainButton(strings.save, viewModel::saveOwner)
                viewModel.owner != null ->
                    MainButton(strings.save, { viewModel.save()?.let { onOpen(Screen.PetDetail(it)) } })
                viewModel.nothingFound -> MainButton(strings.newVisit, { onOpen(Screen.NewVisit()) })
            }
        }
    }
}
