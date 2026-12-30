package darcy.veterinary.presentation.desktop.newvisit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import darcy.veterinary.application.FinderResult
import darcy.veterinary.application.PetMatch
import darcy.veterinary.domain.model.Owner
import darcy.veterinary.presentation.desktop.components.OneLine
import darcy.veterinary.presentation.desktop.components.QuietButton
import darcy.veterinary.presentation.desktop.components.focusRing
import darcy.veterinary.presentation.desktop.pixel.PixelImage
import darcy.veterinary.presentation.desktop.pixel.animalPicture
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.kindAndBreed
import darcy.veterinary.presentation.desktop.theme.DarcyTheme

private val OwnerWidth = 280.dp

/**
 * The pets that match a search, then the matching owners who have none, to add one to.
 * With [onEditOwner], each of those owners can be corrected too.
 * With [onAddAnother], each matched owner who has pets gets a row for one more.
 * The rows are as wide as the list, and keep [sides] free inside.
 */
internal fun LazyListScope.finderResults(
    results: FinderResult,
    onPet: (PetMatch) -> Unit,
    onAddPet: (Owner) -> Unit,
    onEditOwner: ((Owner) -> Unit)? = null,
    onAddAnother: ((Owner) -> Unit)? = null,
    sides: PaddingValues = PaddingValues(horizontal = 6.dp)
) {
    items(results.pets, key = { it.petId }) { pet ->
        PetRow(pet.petName, pet.species, pet.breed, sides, { OwnerAndPhone(pet.ownerName, pet.phone) }) { onPet(pet) }
    }
    items(results.ownersWithoutPets, key = { it.id }) { owner ->
        val strings = LocalStrings.current
        Listed {
            ResultRow(sides, { onAddPet(owner) }) {
                Column(Modifier.weight(1f)) {
                    OneLine(owner.fullName, weight = FontWeight.Bold)
                    // Never cut: on a line of its own, where it can go on to the next.
                    Text(owner.phoneNumber)
                    Text(strings.addPetForOwner, color = DarcyTheme.colors.textSecondary)
                }
            }
            // Under the row it belongs to, above the line that ends both.
            if (onEditOwner != null) {
                QuietButton(
                    strings.editOwner, { onEditOwner(owner) },
                    modifier = Modifier.padding(sides).padding(bottom = 10.dp)
                )
            }
        }
    }
    if (onAddAnother != null) {
        items(results.ownersWithPets, key = { "another-${it.id}" }) { owner ->
            val strings = LocalStrings.current
            Listed {
                ResultRow(sides, { onAddAnother(owner) }) {
                    Column(Modifier.weight(1f)) {
                        OneLine(strings.addAnotherPetFor(owner.fullName), weight = FontWeight.Bold)
                        Text(owner.phoneNumber)
                    }
                }
            }
        }
    }
}

/** A pet to choose: its picture, name, kind and breed, and what [beside] says on the right. */
@Composable
internal fun PetRow(
    name: String,
    species: String,
    breed: String?,
    sides: PaddingValues,
    beside: @Composable () -> Unit = {},
    onClick: () -> Unit
) {
    Listed {
        ResultRow(sides, onClick) {
            PetFace(name, species, breed)
            beside()
        }
    }
}

/** The pet a visit is for, with its owner. */
@Composable
internal fun PetSummary(name: String, species: String, breed: String?, ownerName: String, phone: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PetFace(name, species, breed)
        OwnerAndPhone(ownerName, phone)
    }
}

@Composable
private fun RowScope.PetFace(name: String, species: String, breed: String?) {
    // The kind is written beside it.
    PixelImage(animalPicture(species), 64.dp, description = null)
    Column(Modifier.weight(1f)) {
        OneLine(name, style = DarcyTheme.pixelType.name)
        OneLine(LocalStrings.current.kindAndBreed(species, breed), style = DarcyTheme.caption)
    }
}

/** A long name is cut. The phone number never is: it goes on to the next line. */
@Composable
private fun OwnerAndPhone(name: String, phone: String) {
    // As wide in every row, so that owners and numbers line up.
    Column(Modifier.width(OwnerWidth)) {
        OneLine(name, weight = FontWeight.Bold, style = DarcyTheme.caption)
        Text(phone, style = DarcyTheme.caption)
    }
}

@Composable
private fun ResultRow(sides: PaddingValues, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().focusRing(inside = true).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 76.dp).padding(sides).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

/** A thin line under each, and no box around it. */
@Composable
private fun Listed(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        content()
        Spacer(Modifier.fillMaxWidth().height(2.dp).background(DarcyTheme.colors.border))
    }
}
