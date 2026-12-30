package darcy.veterinary.presentation.desktop.text

import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.PetSex
import darcy.veterinary.domain.model.Species
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.presentation.desktop.backup.BackupNotice
import darcy.veterinary.presentation.desktop.backup.OldData

object EnglishStrings : Strings {
    override fun status(status: AppointmentStatus): String = when (status) {
        AppointmentStatus.SCHEDULED -> "Not here yet"
        AppointmentStatus.WAITING -> "Waiting for the vet"
        AppointmentStatus.AWAITING_PAYMENT -> "To pay"
        AppointmentStatus.COMPLETED -> "Done"
        AppointmentStatus.CANCELLED -> "Cancelled"
    }

    override fun visitType(type: VisitType): String = when (type) {
        VisitType.GENERAL -> "General check-up"
        VisitType.VACCINATION -> "Vaccination"
        VisitType.GROOMING -> "Grooming"
        VisitType.SURGERY -> "Surgery"
        VisitType.EMERGENCY -> "Emergency"
        VisitType.FOLLOW_UP -> "Follow-up"
    }

    override fun service(service: ClinicService): String = when (service) {
        ClinicService.CONSULTATION -> "Consultation"
        ClinicService.GROOMING -> "Grooming"
        ClinicService.VACCINATION -> "Vaccination"
        ClinicService.BASIC_TREATMENT -> "Basic treatment"
        ClinicService.EXTENDED_CARE -> "Extended care"
    }

    override fun species(stored: String): String = when (Species.of(stored)) {
        Species.DOG -> "Dog"
        Species.CAT -> "Cat"
        Species.RABBIT -> "Rabbit"
        Species.BIRD -> "Bird"
        Species.HAMSTER -> "Hamster"
        Species.GUINEA_PIG -> "Guinea pig"
        Species.HEDGEHOG -> "Hedgehog"
        Species.SUGAR_GLIDER -> "Sugar glider"
        Species.CIVET -> "Civet"
        Species.CHICKEN -> "Chicken"
        Species.TURTLE -> "Turtle"
        Species.LIZARD -> "Lizard"
        Species.SNAKE -> "Snake"
        Species.FISH -> "Fish"
        null -> stored
    }

    override fun sex(sex: PetSex): String = when (sex) {
        PetSex.MALE -> "Male"
        PetSex.FEMALE -> "Female"
        PetSex.UNKNOWN -> "Unknown"
    }

    override fun message(message: UiMessage): String = when (message) {
        UiMessage.OWNER_NAME_REQUIRED -> "Enter the owner's name."
        UiMessage.PHONE_REQUIRED -> "Enter a phone number."
        UiMessage.PHONE_TAKEN -> "Another owner already uses this phone number."
        UiMessage.PET_NAME_REQUIRED -> "Enter the pet's name."
        UiMessage.SPECIES_REQUIRED -> "Choose or type the kind of animal."
        UiMessage.WEIGHT_INVALID -> "Weight must be a number above 0, for example 4.5."
        UiMessage.BIRTH_DATE_INVALID -> "The birth date is not right. Check it again."
        UiMessage.REASON_REQUIRED -> "Enter the reason for the visit."
        UiMessage.TIME_REQUIRED -> "Choose a time first."
        UiMessage.TIME_INVALID -> "The time is not right. Write it like 16:30."
        UiMessage.TIME_PASSED -> "That time has passed. Choose another time."
        UiMessage.TIME_TAKEN_WARNING -> "There is already another visit at this time."
        UiMessage.DIAGNOSIS_REQUIRED -> "Enter the diagnosis."
        UiMessage.TREATMENT_REQUIRED -> "Enter the treatment."
        UiMessage.SERVICE_REQUIRED -> "Choose at least one service."
        UiMessage.BILL_PRICE_INVALID ->
            "The price is not right or is too large. Write 0 or more, and check the dots and commas."
        UiMessage.TOTAL_ZERO -> "The total is zero, so there is nothing to pay. Press \"$closeFree\"."
        UiMessage.METHOD_REQUIRED -> "Choose how it was paid first."
        UiMessage.BILL_CHANGED ->
            "This bill has just changed, so nothing was paid. Check the total again, then choose how it was paid."
        UiMessage.BILL_TOTAL_ZERO ->
            "The total is zero, so there is nothing to pay. The bill can be cancelled instead."
        UiMessage.SERVICE_NAME_REQUIRED -> "Enter the service's name."
        UiMessage.SERVICE_NAME_TAKEN -> "There is already a service with this name. Use another name."
        UiMessage.PRICE_INVALID -> "The price is not right. Write a number above 0, and check the dots and commas."
        UiMessage.UNDO_REASON_REQUIRED -> "Write why the payment is being undone."
        UiMessage.REOPEN_REASON_REQUIRED -> "Write why the visit is being reopened."
        UiMessage.CLINIC_NAME_MISSING -> "Enter the clinic's name first, so it can be printed on the receipt."
        UiMessage.CLINIC_NAME_EMPTY -> "Enter the clinic's name first."
        UiMessage.PRINTER_NOT_CHOSEN -> "Choose a printer for receipts first."
        UiMessage.PRINTER_MISSING ->
            "The printer was not found. Check that it is on and connected, " +
                "or choose another one in $menuSettings."
        UiMessage.PRINT_FAILED -> "The receipt could not be sent to the printer. Check the printer, then try again."
        UiMessage.SENT_TO_PRINTER -> "Receipt sent to the printer."
        UiMessage.PASSWORD_TOO_SHORT -> "The password is too short. Use at least 6 letters, numbers or signs."
        UiMessage.PASSWORDS_DIFFER -> "This is not the same as the password above. Type it again."
        UiMessage.PASSWORD_WRONG -> "The password is wrong. Try again."
        UiMessage.CODE_WRONG -> "The code is wrong. Check it, then try again."
        UiMessage.ACCESS_FAILED ->
            "Something went wrong. Try again. If it still fails, close this app and open it again."
        UiMessage.PLACE_INSIDE_DATA -> "This app uses this folder for the clinic's data. Choose another folder."
        UiMessage.PLACE_UNUSABLE ->
            "The backup could not be saved in that folder. Make sure the USB drive or folder works and is not full, or choose another folder."
        UiMessage.PLACE_SILENT ->
            "That folder does not answer. Unplug the USB drive and plug it in again, or choose another folder."
        UiMessage.PLACE_ANSWERED -> "The folder that did not answer works after all, and is now the second place."
        UiMessage.BACKUP_DATA_DAMAGED ->
            "The clinic's data file is damaged, so it can't be backed up. Older backups are kept. Restore the data from a backup."
        UiMessage.COPY_DAMAGED ->
            "This file is damaged or is not a backup of this app, so it can't be used. Nothing was changed. Choose another backup."
        UiMessage.COPY_NEWER ->
            "This backup is from a newer version of this app. Nothing was changed. Update this app first, " +
                "or choose another backup."
        UiMessage.SAVING_TODAY_FAILED ->
            "The present data could not be saved as a backup first, so nothing was restored or changed. " +
                "The disk of this PC may be full. Free up some space, then try again."
        UiMessage.RESTORE_FAILED ->
            "The data could not be restored. Nothing was changed. If the backup is on a USB drive, make sure it is " +
                "plugged in, then try again or choose another backup."
        UiMessage.RESTORE_FAILED_DATA_BACK ->
            "The data could not be restored. The old data is back, and nothing was changed. You can try again."
        UiMessage.RESTORE_FAILED_DATA_GONE -> "The data could not be restored. Try again, or choose another backup."
        UiMessage.FOLDER_WITHOUT_COPIES -> "There are no backups of this app in that folder. Choose another folder."
        UiMessage.SAVED -> "Saved."
        UiMessage.LOAD_FAILED -> "The data could not be opened. Go to another menu, then try again."
        UiMessage.LOAD_FAILED_STAY -> "The data could not be opened. Try again here."
        UiMessage.UNEXPECTED -> "Something went wrong. Check whether the data was saved, then try again."
    }

    override fun paymentMethod(method: PaymentMethod): String = when (method) {
        PaymentMethod.CASH -> "Cash"
        PaymentMethod.QRIS -> "QRIS"
        PaymentMethod.TRANSFER -> "Transfer"
        PaymentMethod.CARD -> "Card"
    }

    override val paymentMethodLabel: String = "Payment method"
    override val methodNotRecorded: String = "Payment method not recorded"

    override fun appearanceName(appearance: AppAppearance): String = when (appearance) {
        AppAppearance.LIGHT -> "Light"
        AppAppearance.DARK -> "Dark"
    }

    override val menuToday: String = "Today"
    override val menuPets: String = "Owners & Pets"
    override val menuReports: String = "Reports"
    override val menuSettings: String = "Settings"
    override val decimalMark: Char = '.'
    override val cut: String = "Cut"
    override val copy: String = "Copy"
    override val paste: String = "Paste"
    override val selectAll: String = "Select all"
    override val discardTitle: String = "Discard your changes?"
    override val discardBody: String = "What you typed or chose has not been saved and will be lost."
    override val discardConfirm: String = "Discard"
    override val discardStay: String = "Keep editing"
    override val newVisit: String = "New visit"
    override val visitsTitle: String = "Visits"
    override val todaysVisits: String = "Today"
    override val unfinishedEarlier: String = "Unfinished from earlier days"
    override val arrive: String = "Arrived"
    override val enterNotes: String = "Enter vet's notes"
    override val pay: String = "Pay"
    override val view: String = "View"
    override val previousDay: String = "Previous day"
    override val nextDay: String = "Next day"
    override val backToToday: String = "Back to today"
    override val close: String = "Close"
    override val noVisitsToday: String = "No visits today yet."
    override val noVisitsThatDay: String = "No visits on this date."
    override fun moreWarnings(count: Int): String = "+$count\u00A0more"
    override val received: String = "Received"
    override val newVisitTitle: String = "New visit"
    override val stepPet: String = "Pet"
    override val stepWhen: String = "Time"
    override val stepWhy: String = "Reason"
    override val whichPet: String = "Which pet?"
    override val searchLabel: String = "Search pet name, owner name or phone number"
    override val noMatches: String = "Nothing matches."
    override val addOwnerAndPet: String = "Add new owner & pet"
    override val addPetForOwner: String = "No pets yet. Add a pet."
    override fun addAnotherPetFor(owner: String): String = "Add another pet for $owner"
    override val ownerHeading: String = "Owner"
    override val petHeading: String = "Pet"
    override val ownerName: String = "Owner name"
    override val phone: String = "Phone number"
    override val ownerEmail: String = "Owner email"
    override val petName: String = "Pet name"
    override val speciesLabel: String = "Species"
    override val speciesOther: String = "Other"
    override val otherSpeciesLabel: String = "Which other species"
    override val moreDetails: String = "More details"
    override val hideDetails: String = "Hide more details"
    override val breed: String = "Breed"
    override val sexLabel: String = "Sex"
    override val weightLabel: String = "Weight (kg)"
    override val allergies: String = "Allergies (separate with commas)"
    override val conditions: String = "Medical conditions (separate with commas)"
    override val phoneBelongsTo: String = "This number already belongs to:"
    override val pickExistingPet: String = "If the pet is already listed, pick it:"
    override val addPetToOwner: String = "Add the pet to this owner"
    override val changeNumber: String = "Change number"
    override val whenTitle: String = "When?"
    override val whenNow: String = "Now"
    override val whenBook: String = "Book"
    override val timeLabel: String = "Time (pick or type)"
    override val whyTitle: String = "What is the visit for?"
    override val visitTypeLabel: String = "Visit type"
    override val reasonLabel: String = "Reason for the visit"
    override val vetLabel: String = "Vet's name (optional)"
    override val back: String = "Back"
    override val next: String = "Continue"
    override val save: String = "Save"
    override val vetNotes: String = "Vet's notes"
    override val saveAndContinue: String = "Save & continue"
    override val skip: String = "Skip"
    override val diagnosis: String = "Diagnosis"
    override val treatment: String = "Treatment"
    override val notes: String = "Notes"
    override val vet: String = "Vet"
    override val noNotes: String = "No vet's notes yet."
    override val vetNotRecorded: String = "not recorded"
    override val changeNotes: String = "Change vet's notes"
    override val pastRecords: String = "Past records"
    override val showAll: String = "See all"
    override val allergiesHeading: String = "Allergies"
    override val conditionsHeading: String = "Medical conditions"
    override val reschedule: String = "Reschedule"
    override val cancelVisit: String = "Cancel visit"
    override val visitCancelled: String = "This visit was cancelled."
    override val closeFree: String = "Close without charge"
    override val noCharge: String = "No charge"
    override val total: String = "Total"
    override val paid: String = "Paid"
    override val payLater: String = "Pay later"
    override val alreadyPaid: String = "This bill is already paid. The visit only needs to be finished."
    override val finishVisit: String = "Finish visit"
    override val undoPayment: String = "Undo payment"
    override val undoReason: String = "Reason"
    override val payTitle: String = "Has it been paid?"
    override val payBody: String = "Check the services and the total first."
    override val payConfirm: String = "Yes, paid"
    override val payDismiss: String = "Not yet"
    override val closeFreeTitle: String = "Close without charge?"
    override val closeFreeBody: String = "The visit is finished without a payment. An unpaid bill is cancelled too."
    override val arriveEarlyTitle: String = "Arrived now?"
    override fun arriveEarlyBody(booked: String): String =
        "The booking is for $booked. That time will be replaced by the time now."
    override val arriveEarlyConfirm: String = "Yes, arrived"
    override val cancelTitle: String = "Cancel this visit?"
    override val cancelBody: String = "A cancelled visit cannot be opened again. An unpaid bill is cancelled too."
    override val undoTitle: String = "Undo the payment?"
    override val undoBody: String = "The visit goes back to \"To pay\"."
    override val undoMoney: String = "The money no longer counts as received."
    override val receiptTakeBack: String = "If a receipt was printed, take it back from the customer."
    override val undoBillBody: String
        get() = "The bill goes back to \"${billStatus(PaymentStatus.UNPAID)}\"."
    override val reopenVisit: String = "Reopen visit"
    override val reopenTitle: String = "Reopen this visit?"
    override val reopenBody: String = "The visit is opened again and goes back to \"To pay\"."
    override fun addOne(service: String): String = "Add $service"
    override fun removeOne(service: String): String = "Remove $service"
    override val services: String = "Services"
    override val bill: String = "Bill"
    override val serviceSearchLabel: String = "Search services"
    override val noPricedServices: String =
        "No service has a price yet. Set prices in $menuSettings > Price list & currency."
    override fun normalPrice(price: String): String = "Normal price $price"
    override val changePrice: String = "Change price"
    override val changePriceBody: String = "The price for one, on this bill only."
    override val useNormalPrice: String = "Use normal price"
    override val addPetTitle: String = "Add a pet"
    override val editOwner: String = "Edit owner"
    override val editPet: String = "Edit pet"
    override val otherPets: String = "Other pets"
    override val editData: String = "Edit details"
    override val moreActions: String = "More"
    override fun bornOn(date: String): String = "born $date"
    override fun billsTab(unpaid: Int): String = if (unpaid == 0) bills else "$bills ($unpaid unpaid)"
    override fun ageYears(years: Int): String = if (years == 1) "1 year" else "$years years"
    override fun ageMonths(months: Int): String = if (months == 1) "1 month" else "$months months"
    override val noVisitsYet: String = "No visits yet."
    override val correctRecord: String = "Correct these notes"
    override val showPreviousVersions: String = "Show earlier versions"
    override val hidePreviousVersions: String = "Hide earlier versions"
    override fun replacedOn(moment: String): String = "Before the change on $moment"
    override val bills: String = "Bills"
    override val noBills: String = "No bills yet."
    override fun billStatus(status: PaymentStatus): String = when (status) {
        PaymentStatus.UNPAID -> "Not paid"
        PaymentStatus.PAID -> "Paid"
        PaymentStatus.VOIDED -> "Cancelled"
    }
    override val openVisit: String = "Open visit"
    override val voidBill: String = "Cancel bill"
    override val voidTitle: String = "Cancel this bill?"
    override val voidBody: String = "A cancelled bill cannot be paid any more."
    override val languageLabel: String = "Language"
    override val appearanceLabel: String = "Appearance"
    override val languageTitle: String = "Language & appearance"
    override val pricesTitle: String = "Price list & currency"
    override val settingsClinicAbout: String = "Clinic name, receipt and printer"
    override val settingsPricesAbout: String = "Your services and prices"
    override val settingsLanguageAbout: String = "Language, light or dark"
    override val settingsSecurityAbout: String = "Password and recovery code"
    override val settingsBackupAbout: String = "Copies of the clinic's data"
    override val settingsHelpAbout: String = "When something is wrong"
    override fun serviceCount(count: Int): String = if (count == 1) "1 service" else "$count services"
    override fun lockState(minutes: Int): String = "Locks by itself after $minutes minutes"
    override fun versionState(version: String): String = "Version $version"
    override val backupFolderFailed: String = "The copy in the folder failed."
    override val backupFolderForgotten: String = "Choose the backup folder again."
    override val backupRunning: String = "Saving a backup..."
    override fun serviceCountUnpriced(count: Int, unpriced: Int): String =
        "${serviceCount(count)}, $unpriced without a price"
    override val autoLockTitle: String = "Automatic lock"
    override val passwordAndCodeTitle: String = "Password & code"
    override val changePasswordAbout: String = "Change the password that opens this app."
    override val makeNewCodeAbout: String = "The recovery code is for when you forget the password."
    override val currencyLabel: String = "Currency"
    override val currencyLockedReason: String = "The currency cannot be changed because there is already a bill."
    override fun currencyTitle(to: Currency): String = "Change the currency to ${currencyName(to)}?"
    override val currencyBody: String = "Every price in the price list will be cleared and has to be entered again."
    override val currencyConfirm: String = "Yes, change it"
    override val currencyKeep: String = "Keep it"
    override val receiptSettingsTitle: String = "Clinic & receipt"
    override val clinicNameLabel: String = "Clinic name"
    override val clinicNameQuestion: String = "What is your clinic called?"
    override val clinicNameBody: String =
        "This name is shown in this app and on receipts. You can change it later in Settings."
    override val untitledWindow: String = "Clinic app"
    override val clinicAddressLabel: String = "Address"
    override val closingLabel: String = "Closing line"
    override val closingHint: String = "Printed at the bottom. Leave it empty if you don't want one."
    override val printerLabel: String = "Printer"
    override val searchingPrinters: String = "Looking for printers..."
    override val noPrinters: String =
        "No printer was found. Turn the printer on and connect it, then open this page again."
    override val printersUnavailable: String =
        "The list of printers could not be opened. Open this page again to try again."
    override fun printerNotFound(name: String): String = "$name (not found)"
    override val paperLabel: String = "Paper size"
    override val printReceipt: String = "Print receipt"
    override val printSample: String = "Print a sample"
    override val sendingToPrinter: String = "Sending to the printer..."
    override val sendingAnotherReceipt: String = "The printer is still sending another receipt."
    override val receiptOwner: String = "Owner"
    override val receiptPet: String = "Pet"
    override val receiptBillDate: String = "Bill date"
    override fun receiptNormalPrice(price: String): String = "Normal price $price/service"
    override val receiptTotal: String = "TOTAL"
    override val receiptPaid: String = "PAID"
    override val receiptThanks: String = "Thank you"
    override val receiptSample: String = "SAMPLE"

    override val passwordLabel: String = "Password"
    override val currentPasswordLabel: String = "Current password"
    override val newPasswordLabel: String = "New password"
    override val passwordAgainLabel: String = "Type it once more"
    override val showPassword: String = "Show password"
    override val hidePassword: String = "Hide password"
    override val setupBackup: String = "Backup"
    override val makePasswordTitle: String = "Make a password"
    override val makePasswordBody: String =
        "One password for the whole clinic. This app asks for it every time it is opened."
    override val passwordRule: String = "At least 6 letters, numbers or signs. Capitals and small letters are different."
    override val unlock: String = "Open"
    override val forgotPassword: String = "Forgot the password?"
    override fun waitSeconds(seconds: Int): String =
        "Wrong several times. Wait $seconds ${if (seconds == 1) "second" else "seconds"}, then try again."
    override val forgottenBody: String =
        "Type the recovery code that was printed or written down. Small letters are fine, and the dashes are not needed."
    override val newPasswordTitle: String = "Make a new password"
    override val recoveryCode: String = "Recovery code"
    override val saveCodeTitle: String = "Keep the recovery code"
    override val saveCodeBody: String =
        "With this code you can still get in if the password is forgotten. Print it or write it on paper, " +
            "then keep it somewhere safe. It can't be shown again later. An older code no longer works."
    override val makingCode: String = "Making the code..."
    override val tryAgain: String = "Try again"
    override val continueHint: String =
        "You can also continue for now. This app will show a new code the next time it is opened."
    override val continueForNow: String = "Continue for now"
    override val nameContinueHint: String =
        "Or press \"$continueForNow\". You will be asked for the clinic's name again the next time this app is opened."
    override val print: String = "Print"
    override val codeSaved: String = "I have kept it"
    override val codeSent: String = "Code sent to the printer. Check the paper before you go on."
    override val codePrintFailed: String =
        "The code could not be sent to the printer. Press \"$print\" to choose another printer, or write the code on paper."
    override val codeNoPrinters: String =
        "No printer was found. Turn the printer on and press \"$print\" again, or write the code on paper."
    override val codePaperUse: String = "Use this code if the password of the clinic app is forgotten."
    override val codePaperKeep: String = "Keep it somewhere safe, not near the computer."
    override val lockNow: String = "Lock"
    override val securityTitle: String = "Security"
    override val lockAfterLabel: String = "Lock by itself when not used for:"
    override fun minutes(count: Int): String = counted(count, "minute")

    private fun counted(count: Int, one: String) = if (count == 1) "1 $one" else "$count ${one}s"

    override fun pomeranianWaiting(name: String, minutes: Long?): String {
        if (minutes == null) return "$name is waiting."
        val hours = (minutes / 60).toInt()
        val rest = (minutes % 60).toInt()
        val long = listOfNotNull(counted(hours, "hour").takeIf { hours > 0 }, minutes(rest).takeIf { rest > 0 })
        return "$name has been waiting ${long.joinToString(" ")}."
    }

    override val pomeranianAllDone: String = "All done for today."
    override fun pomeranianPay(methodChosen: Boolean): String =
        if (methodChosen) {
            "Once you have the money, press \"$paid\"."
        } else {
            "Choose how they pay, then press \"$paid\"."
        }

    override fun allergyAlert(allergy: String): String = "is allergic to $allergy"
    override fun conditionAlert(condition: String): String = "has the condition $condition"
    override fun pomeranianAlerts(name: String, count: Int): String =
        "$name has ${counted(count, "health warning")}."

    override fun pomeranianUnpaid(count: Int): String =
        if (count == 1) "1 bill is not paid yet." else "$count bills are not paid yet."
    override val changePassword: String = "Change password"
    override val changePasswordBody: String = "The current recovery code keeps working."
    override val passwordChanged: String = "The password was changed."
    override val makeNewCode: String = "Make a new code"
    override val makeNewCodeBody: String = "Once the new recovery code is made, the old one stops working."

    override val backupTitle: String = "Backups"
    override val backupExplained: String =
        "This app copies the clinic's data by itself every day, and on closing if anything changed."
    override val backupOnPc: String = "On this PC"
    override val backupInFolder: String = "Saved in the folder"
    override val backupSecondPlace: String = "Second place"
    override val backupNoPlace: String =
        "Not chosen yet. If this PC breaks or is lost, the clinic's data is lost with it."
    override val placeForgotten: String =
        "This app can't read which second place was chosen before. Choose the folder again."
    override fun lastBackup(time: String): String = "Last: $time"
    override val noBackupYet: String = "No backup yet"
    override val copiedToday: String = "today"
    override val copiedYesterday: String = "yesterday"
    override val timeMark: Char = ':'
    override val backupNow: String = "Back up now"
    override val backupPcFailed: String =
        "The last backup on this PC failed. The disk may be full or broken. Free up some space, then press " +
            "\"$backupNow\". If it still fails, ask for help."
    override val backupPlaceFailed: String =
        "The last backup to this folder failed. Make sure the USB drive is plugged in, or that the folder is still " +
            "there and not full, then press \"$backupNow\"."
    override val changePlace: String = "Change place"
    override val savingBackup: String = "Saving a backup..."
    override val tryingPlace: String = "Trying to save a backup in that folder..."
    override val backupFinished: String = "The backup is done."
    override val backupNotScrambled: String =
        "Backups are not locked with a password. Anyone who has the USB drive, or the Google Drive or OneDrive " +
            "account, can read the clinic's data."
    override val backupCloud: String =
        "If you use a Google Drive or OneDrive folder, its program must be running on this PC. " +
            "This app can't see whether a backup was sent to the internet."
    override val choosePlaceTitle: String = "Choose a second place for backups"
    override val choosePlaceBody: String =
        "This app copies the clinic's data on this PC every day. Choose one more place, such as a USB drive or a " +
            "Google Drive or OneDrive folder, so the data is still there if this PC breaks or is lost."
    override val choosePlace: String = "Choose folder"
    override val choosePlaceLater: String = "Later"
    override val placeKept: String = "The earlier place is still used."
    override val placeQuestion: String = "Use this folder?"
    override val placeSameDrive: String =
        "This folder is on the same disk as the clinic's data. If this PC breaks or is lost, the backups are lost " +
            "with it. A USB drive or a Google Drive or OneDrive folder is safer."
    override val placeOtherClinic: String =
        "This folder already holds backups of another clinic's data. Those will not be changed or deleted."
    override val usePlace: String = "Yes, use it"
    override val dropPlace: String = "Don't use it"
    override fun backupNotice(notice: BackupNotice): String = when (notice) {
        BackupNotice.DATA_DAMAGED -> "The clinic's data file is damaged."
        BackupNotice.PC_FAILED -> "The backup on this PC failed."
        BackupNotice.PLACE_OVERDUE -> "Second place: no backup in the last 7 days."
    }
    override val seeBackup: String = "See backups"
    override val closesByItself: String = "This app will close by itself."

    override val restoreTitle: String = "Restore data"
    override val restoreFromBackup: String = "Restore from a backup"
    override val restoreExplained: String = "Choose the backup of the day whose data you want back."
    override val restoreThis: String = "Restore"
    override fun copyContents(owners: Int, pets: Int): String =
        "$owners ${if (owners == 1) "owner" else "owners"}, $pets ${if (pets == 1) "pet" else "pets"}"
    override val copyOnPc: String = "PC"
    override val copyInFolder: String = "Folder"
    override val searchingCopies: String = "Looking for backups..."
    override val searchingMoreCopies: String = "Still looking for other backups... You can choose one of those above."
    override val noCopiesHere: String = "There are no backups here."
    override val pickBackupFolder: String = "Choose backup folder"
    override val pickOtherFile: String = "Choose another file"
    override fun noCopiesNext(canPickFolder: Boolean): String =
        if (canPickFolder) {
            "If the backups are on a USB drive, plug it in, then press \"$pickBackupFolder\". If they are in Google Drive " +
                "or OneDrive, choose its folder on this PC."
        } else {
            "If the backups are on a USB drive, plug it in, then press \"$pickOtherFile\"."
        }
    override val restorePasswordTitle: String = "Type the password first"
    override val restorePasswordBody: String = "Restoring replaces all of the clinic's data in the app."
    override val restoreQuestion: String = "Restore the data?"
    override fun restoreBody(day: String, oldData: OldData): String = "The data will be as it was $day. " + when (oldData) {
        OldData.SAVED_AS_COPY -> "What was recorded after that is no longer in the app, but is kept as a backup."
        OldData.FILE_KEPT -> "What was recorded after that is no longer in the app. The old data file is kept."
        OldData.NOTHING_THERE -> restoreThenNewPassword
    }
    override val restoreUsesOldPassword: String = "To get in, use the password from the day the backup was made."
    override val restoreThenNewPassword: String = "After that you make a new password."
    override val restoreConfirm: String = "Yes, restore"
    override val restoreDismiss: String = "No"
    override val restoring: String = "Restoring the data..."
    override val restoringNote: String = "Do not turn off this PC. This can take a few minutes."
    override val restoringLong: String =
        "If this takes too long, close this window and open this app again. No data is lost."
    override val closingSoon: String = "This app is closing. This takes 30 seconds at most."
    override val openingData: String = "Opening the data..."
    override fun restoredTo(day: String): String = "The data was restored, as it was $day."
    override val restoreOffer: String = "Moving from another PC? The clinic's data can be brought back from a backup."
    override val dataMissingTitle: String = "The clinic's data seems to be missing"
    override val dataMissingBody: String =
        "This app is empty, but there are backups of a clinic's data on this PC. Restore a backup first, so that you " +
            "don't start from nothing."
    override val startEmpty: String = "Start from nothing"
    override val placeRestoreHint: String =
        "The clinic in this app is still empty. If the backups in this folder are your clinic's, restore one instead."
    override val restoreFromPlace: String = "Restore from this folder"
    override val dataDamagedTitle: String = "The clinic's data file is damaged"
    override val dataDamagedBody: String =
        "The data still opens, but some of it may be missing or wrong, and it can't be backed up any more. " +
            "It is best to restore the data from a backup now."

    override val helpTitle: String = "Help"
    override fun helpVersion(version: String): String = "Darcy Vet, version $version"
    override val helpExplained: String =
        "If something is not right, save a problem report, then send the file to whoever is helping you. It holds the " +
            "app's error notes, without names of owners or pets, or medical notes."
    override val saveReport: String = "Save problem report"
    override val savingReport: String = "Saving the report..."
    override val reportSaved: String = "The report was saved to the Desktop. Send this file to whoever is helping you:"
    override val reportFailed: String =
        "The report could not be saved to the Desktop. The disk may be full. Try again, or ask for help."
    override val openFolder: String = "Open folder"
    override val openFolderFailed: String = "The folder could not be opened. Look for the file on the Desktop."
    override val crashTitle: String = "Something went wrong"
    override val crashBody: String =
        "This app has to close. Saved work is safe, but what was being typed may be lost. Save a problem report, " +
            "close this window, then open this app again."

    override val addService: String = "Add service"
    override val addServiceTitle: String = "Add service"
    override val editServiceTitle: String = "Edit service"
    override val editService: String = "Edit"
    override val serviceNameLabel: String = "Service name"
    override fun priceLabel(currency: Currency): String = when (currency) {
        Currency.IDR -> "Price (Rp)"
        Currency.USD -> "Price (USD)"
    }
    override fun priceReadAs(price: String): String = "Read as: $price"
    override val priceUnset: String = "No price yet"
    override val serviceHidden: String = "Hidden"
    override val hideService: String = "Hide service"
    override val hideServiceNote: String = "A hidden service is not offered on new bills. It can be shown again at any time."
    override val showService: String = "Show again"
    override val showHiddenServices: String = "Show hidden services"
    override val hideHiddenServices: String = "Close hidden services"
    override val noServices: String = "No services are showing. Press \"Add service\" to add one."

    override val reportNothingToday: String = "No money has been received today."
    override val reportLoading: String = "Counting..."
    override val reportToday: String = "Today"
    override val reportAllTime: String = "All time"
    override val reportVisitsToday: String = "Visits today"
    override val reportDoneToday: String = "Visits done today"
    override val reportReceivedToday: String = "Money received today"
    override val reportOwners: String = "Owners"
    override val reportPets: String = "Pets"
    override val reportVisits: String = "All visits"
    override val reportVisitsDone: String = "Visits done"
    override val reportVisitsCancelled: String = "Visits cancelled"
    override val reportBillsUnpaid: String = "Unpaid bills"
    override val reportBillsPaid: String = "Paid bills"
    override val reportBillsVoided: String = "Cancelled bills"
    override val reportMoneyReceived: String = "Money received"
    override val startupFailedTitle: String = "The data could not be updated"
    override val startupDataUnchanged: String = "Your original data is unchanged."
    override val startupCopyAt: String = "A copy of the data is at:"
    override val startupWhatToDo: String = "Press \"$tryAgain\". If it still fails, ask for help."
    override val startupCannotOpen: String = "The app could not be opened"
    override val startupAlreadyOpenTitle: String = "This app is already open"
    override val startupAlreadyOpen: String = "Use the window that is already open. You can close this one."
    override val startupNewerTitle: String = "Update this app first"
    override val startupNewerData: String = "This data is from a newer version of this app. The data was not changed."
    override val startupNewerWhatToDo: String = "Install the latest version of this app, then open it again. If you are not sure how, ask for help."
    override val startupDamagedTitle: String = "The data is damaged and can't be opened"
    override val startupDamagedData: String = "The data file was not deleted."
    override val startupDamagedWhatToDo: String = "Choose a backup below. Do not delete any files. If you are not sure, ask for help."

    override val birthDate: String = "Birth date"
    override val dayLabel: String = "Day"
    override val monthLabel: String = "Month"
    override val yearLabel: String = "Year"
    override val chooseMonth: String = "Choose month"
    override val calendar: String = "Calendar"
    override val clearChoice: String = "Clear"
    override val previousMonth: String = "Previous month"
    override val nextMonth: String = "Next month"

    override val monthNames: List<String> = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December"
    )

    override val dayNames: List<String> =
        listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
}
