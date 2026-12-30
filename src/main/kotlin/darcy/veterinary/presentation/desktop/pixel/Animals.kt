package darcy.veterinary.presentation.desktop.pixel

import darcy.veterinary.domain.model.Species

/** The software's own mark, exactly as CARA drew it: the dark one on light, the white one on dark. */
val Pomeranian = PixelPicture("pomeranian")

private val Paw = PixelPicture("pixel/paw")
private val pictures = Species.entries.associateWith { PixelPicture("pixel/${it.name.lowercase()}") }

/** The animal of a stored kind. The paw for anything the clinic typed. */
fun animalPicture(species: String): PixelPicture = Species.of(species)?.let(pictures::getValue) ?: Paw
