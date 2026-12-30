package darcy.veterinary.presentation.desktop.visit

import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.toItem

internal fun VisitViewModel.add(service: ClinicService) = add(service.toItem().serviceId)

internal fun VisitViewModel.remove(service: ClinicService) = remove(service.toItem().serviceId)

internal fun VisitViewModel.quantity(service: ClinicService): Int =
    draft.items.filter { it.serviceId == service.toItem().serviceId }.sumOf { it.quantity }
