package darcy.veterinary.domain.model

/** The services the app comes with. [startingPrice] is in rupiah, and the clinic can change it in its price list. */
enum class ClinicService(
    val displayName: String,
    val startingPrice: Long
) {
    CONSULTATION("Consultation", 100_000),
    GROOMING("Grooming", 150_000),
    VACCINATION("Vaccination", 250_000),
    BASIC_TREATMENT("Basic Treatment", 75_000),
    EXTENDED_CARE("Extended Care", 500_000);

    companion object {
        fun fromCode(code: String): ClinicService? = values().firstOrNull {
            it.name.equals(code.trim(), ignoreCase = true)
        }
    }
}

/** A bill line at the starting price, for old files, which hold no prices of their own. */
fun ClinicService.toItem(quantity: Int = 1): InvoiceItem =
    InvoiceItem("SRV-$name", ServiceName.Starter(this), startingPrice, quantity = quantity)
