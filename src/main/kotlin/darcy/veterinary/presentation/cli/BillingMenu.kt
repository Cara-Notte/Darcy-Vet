package darcy.veterinary.presentation.cli

import darcy.veterinary.application.BillingService
import darcy.veterinary.application.PatientService
import darcy.veterinary.application.PriceListService
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.InvoiceStatusHistory
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.Pet
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.presentation.desktop.text.formatMoney

class BillingMenu(
    private val billingService: BillingService,
    private val patientService: PatientService,
    private val priceListService: PriceListService,
    private val input: InputReader
) {
    private val selector = CliListSelector(input)

    fun show() {
        println("\nBilling")
        println("0. Back")
        println("1. Create invoice")
        println("2. Mark invoice as paid")
        println("3. Void invoice")
        println("4. View invoice status history")
        println("5. List invoices")
        when (input.choice("Choose menu: ", 0..5)) {
            0 -> return
            1 -> create()
            2 -> markPaid()
            3 -> voidInvoice()
            4 -> viewHistory()
            5 -> list()
        }
    }

    private fun create() {
        val pet = selector.choose(
            title = "Available pets",
            items = patientService.listPets().sortedBy { it.name.lowercase() },
            emptyMessage = "No pets registered yet. Register a pet before creating an invoice.",
            prompt = "Select pet: ",
            formatter = { it.summary() }
        ) ?: return

        val selections = readServices()
        if (selections.isEmpty()) {
            println("Invoice creation cancelled because no valid services were selected.")
            return
        }

        val invoice = billingService.createInvoice(pet.id, selections, currency = priceListService.currency)
        println("Invoice created: ${invoice.id} | Total: ${formatMoney(invoice.total())}")
    }

    private fun markPaid() {
        val invoice = selector.choose(
            title = "Unpaid invoices",
            items = billingService.listInvoices().filter { it.paymentStatus == PaymentStatus.UNPAID }.sortedBy { it.issuedAt },
            emptyMessage = "No unpaid invoices available.",
            prompt = "Select invoice: ",
            formatter = { it.summary() }
        ) ?: return

        val method = selector.choose(
            title = "Payment methods",
            items = PaymentMethod.entries,
            emptyMessage = "No payment methods.",
            prompt = "How was it paid: ",
            formatter = { it.label() }
        ) ?: return

        if (!input.confirm("Mark invoice ${invoice.id} as paid")) {
            println("Payment update cancelled.")
            return
        }

        val paid = billingService.markAsPaid(invoice.id, method)
        println("Invoice marked as paid: ${paid.id}")
    }

    private fun voidInvoice() {
        val invoice = selector.choose(
            title = "Voidable invoices",
            items = billingService.listInvoices().filter { it.paymentStatus == PaymentStatus.UNPAID }.sortedBy { it.issuedAt },
            emptyMessage = "No unpaid invoices available to void.",
            prompt = "Select invoice: ",
            formatter = { it.summary() }
        ) ?: return

        if (!input.confirm("Void invoice ${invoice.id}")) {
            println("Invoice void cancelled.")
            return
        }

        val voided = billingService.voidInvoice(invoice.id)
        println("Invoice voided: ${voided.id}")
    }

    private fun viewHistory() {
        val invoice = selector.choose(
            title = "Invoices",
            items = billingService.listInvoices().sortedBy { it.issuedAt },
            emptyMessage = "No invoices created yet.",
            prompt = "Select invoice: ",
            formatter = { it.summary() }
        ) ?: return

        selector.show(
            title = "Status history for ${invoice.id}",
            items = billingService.listStatusHistory(invoice.id).sortedBy { it.changedAt },
            emptyMessage = "No status history recorded for this invoice.",
            formatter = { it.summary() }
        )
    }

    private fun list() {
        selector.show(
            title = "Invoices",
            items = billingService.listInvoices().sortedBy { it.issuedAt },
            emptyMessage = "No invoices created yet.",
            formatter = { it.summary() }
        )
    }

    private fun readServices(): List<InvoiceItem> {
        val currency = priceListService.currency
        val services = priceListService.billable().map { it.toItem() }
        selector.show(
            title = "Available services:",
            items = services,
            emptyMessage = "No service has a price yet.",
            formatter = { "${it.name.text()} - ${formatMoney(Money(it.price, currency))}" }
        )
        if (services.isEmpty()) return emptyList()

        while (true) {
            val raw = input.optionalText("Service numbers, separated by comma (blank to cancel): ") ?: return emptyList()
            val selections = raw.split(",")
                .mapNotNull { it.trim().toIntOrNull() }
                .distinct()
                .mapNotNull { services.getOrNull(it - 1) }

            if (selections.isNotEmpty()) return selections
            println("Select at least one valid service number.")
        }
    }

    private fun PaymentMethod.label(): String = when (this) {
        PaymentMethod.CASH -> "Cash"
        PaymentMethod.QRIS -> "QRIS"
        PaymentMethod.TRANSFER -> "Bank transfer"
        PaymentMethod.CARD -> "Card"
    }

    private fun ServiceName.text(): String = when (this) {
        is ServiceName.Starter -> service.displayName
        is ServiceName.Typed -> text
    }

    private fun Pet.summary(): String = "$id | $name | $species | Owner: $ownerId"

    private fun Invoice.summary(): String = "$id | Pet: $petId | ${formatMoney(total())} | $paymentStatus"

    private fun InvoiceStatusHistory.summary(): String = "$id | ${fromStatus ?: "NONE"} -> $toStatus | $changedAt | $reason"
}
