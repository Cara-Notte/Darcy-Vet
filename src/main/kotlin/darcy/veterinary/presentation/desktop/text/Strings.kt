package darcy.veterinary.presentation.desktop.text

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.PetSex
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.Species
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.presentation.desktop.backup.BackupNotice
import darcy.veterinary.presentation.desktop.backup.OldData

/** Every piece of text the desktop app shows, in one language. */
interface Strings {
    fun status(status: AppointmentStatus): String
    fun visitType(type: VisitType): String
    fun service(service: ClinicService): String

    /** A name the clinic typed is never translated. */
    fun serviceName(name: ServiceName): String = when (name) {
        is ServiceName.Starter -> service(name.service)
        is ServiceName.Typed -> name.text
    }

    /** Translates the code of a [Species]. Anything else is text the clinic typed, returned unchanged. */
    fun species(stored: String): String
    fun sex(sex: PetSex): String
    fun message(message: UiMessage): String

    fun paymentMethod(method: PaymentMethod): String
    val paymentMethodLabel: String
    val methodNotRecorded: String

    /** How a paid bill was paid. Payments from before this was asked have no method. */
    fun paidBy(method: PaymentMethod?): String =
        method?.let { "$paymentMethodLabel: ${paymentMethod(it)}" } ?: methodNotRecorded

    /** A language's own name, so it can be found by someone who can't read the current one. */
    fun languageName(language: AppLanguage): String = when (language) {
        AppLanguage.INDONESIAN -> "Indonesia"
        AppLanguage.ENGLISH -> "English"
    }

    fun appearanceName(appearance: AppAppearance): String

    val menuToday: String
    val menuPets: String
    val menuReports: String
    val menuSettings: String

    val decimalMark: Char

    // The right-click menu in a text box.
    val cut: String
    val copy: String
    val paste: String
    val selectAll: String

    val discardTitle: String
    val discardBody: String
    val discardConfirm: String
    val discardStay: String

    val newVisit: String
    val visitsTitle: String
    val todaysVisits: String
    val unfinishedEarlier: String
    val arrive: String
    val enterNotes: String
    val pay: String
    val view: String
    val previousDay: String
    val nextDay: String
    val backToToday: String
    val close: String
    val noVisitsToday: String
    val noVisitsThatDay: String

    /** After the warnings that fit: how many there are besides. With a space that no line ends at. */
    fun moreWarnings(count: Int): String

    /** Before today's money at the top of Hari Ini. */
    val received: String

    val newVisitTitle: String
    val stepPet: String
    val stepWhen: String
    val stepWhy: String
    val whichPet: String
    val searchLabel: String
    val noMatches: String
    val addOwnerAndPet: String
    val addPetForOwner: String
    fun addAnotherPetFor(owner: String): String
    val ownerHeading: String
    val petHeading: String
    val ownerName: String
    val phone: String
    val ownerEmail: String
    val petName: String
    val speciesLabel: String
    val speciesOther: String
    val otherSpeciesLabel: String
    val moreDetails: String
    val hideDetails: String
    val breed: String
    val sexLabel: String
    val weightLabel: String
    val allergies: String
    val conditions: String
    val phoneBelongsTo: String
    val pickExistingPet: String
    val addPetToOwner: String
    val changeNumber: String
    val whenTitle: String
    val whenNow: String
    val whenBook: String
    val timeLabel: String
    val whyTitle: String
    val visitTypeLabel: String
    val reasonLabel: String
    val vetLabel: String
    val back: String
    val next: String
    val save: String

    // One visit. [arrive], [vetNotes], [pay] and "done" are also the names of its steps.
    val vetNotes: String
    val saveAndContinue: String
    val skip: String
    val diagnosis: String
    val treatment: String
    val notes: String
    val vet: String
    val noNotes: String

    /** In place of the vet's name on an earlier version that has none. */
    val vetNotRecorded: String
    val changeNotes: String
    val pastRecords: String
    val showAll: String
    val allergiesHeading: String
    val conditionsHeading: String
    val reschedule: String
    val cancelVisit: String
    val visitCancelled: String
    val closeFree: String
    val noCharge: String
    val total: String
    val paid: String
    val payLater: String
    val alreadyPaid: String
    val finishVisit: String
    val undoPayment: String
    val undoReason: String
    val payTitle: String
    val payBody: String
    val payConfirm: String
    val payDismiss: String
    val closeFreeTitle: String
    val closeFreeBody: String
    /** Asked when someone arrives before the day they booked. */
    val arriveEarlyTitle: String
    fun arriveEarlyBody(booked: String): String
    val arriveEarlyConfirm: String
    val cancelTitle: String
    val cancelBody: String
    val undoTitle: String
    val undoBody: String

    /** Added to [undoBody]. */
    val undoMoney: String

    /** Added to both questions that undo a payment. */
    val receiptTakeBack: String

    /** In place of [undoBody] for an old bill without a visit. */
    val undoBillBody: String

    // The same for a visit closed without charge, where there is no payment to undo.
    val reopenVisit: String
    val reopenTitle: String
    val reopenBody: String

    /** What the buttons beside a service do, for those who can't see them. */
    fun addOne(service: String): String
    fun removeOne(service: String): String

    // Making a bill.

    /** The two halves of Bayar. */
    val services: String
    val bill: String
    val serviceSearchLabel: String

    /** In place of the services when the clinic has set no price yet. */
    val noPricedServices: String

    /** Beside a price that was changed, with what one normally costs. */
    fun normalPrice(price: String): String
    val changePrice: String
    val changePriceBody: String
    val useNormalPrice: String

    // Owners and pets. [visitsTitle] and [vetNotes] head their lists on a pet's page too.
    val addPetTitle: String
    val editOwner: String
    val editPet: String
    val otherPets: String
    /** Opens the choice between the pet's data and the owner's. */
    val editData: String
    /** Opens what is done rarely with one line of a list. */
    val moreActions: String
    /** After the date of birth of a pet. */
    fun bornOn(date: String): String
    /** The tab of a pet's bills, which says in words how many are [unpaid]. */
    fun billsTab(unpaid: Int): String
    fun ageYears(years: Int): String
    fun ageMonths(months: Int): String
    val noVisitsYet: String
    val correctRecord: String
    val showPreviousVersions: String
    val hidePreviousVersions: String

    /** Heads an older version of a record, with when it was replaced. */
    fun replacedOn(moment: String): String
    val bills: String
    val noBills: String
    fun billStatus(status: PaymentStatus): String
    val openVisit: String
    val voidBill: String
    val voidTitle: String
    val voidBody: String

    val languageLabel: String
    val appearanceLabel: String

    // The rows of Pengaturan: what is behind each, and how it is set now.
    val languageTitle: String
    val pricesTitle: String
    val settingsClinicAbout: String
    val settingsPricesAbout: String
    val settingsLanguageAbout: String
    val settingsSecurityAbout: String
    val settingsBackupAbout: String
    val settingsHelpAbout: String
    fun serviceCount(count: Int): String
    fun lockState(minutes: Int): String
    /** Without the software's name, which is only in Bantuan. */
    fun versionState(version: String): String
    val backupFolderFailed: String
    val backupFolderForgotten: String
    /** On the row of the backups while one is being made. */
    val backupRunning: String
    /** As [serviceCount], when [unpriced] of them can't be put on a bill yet. */
    fun serviceCountUnpriced(count: Int, unpriced: Int): String
    val autoLockTitle: String
    val passwordAndCodeTitle: String
    val changePasswordAbout: String
    val makeNewCodeAbout: String

    val currencyLabel: String
    fun currencyName(currency: Currency): String = when (currency) {
        Currency.IDR -> "Rupiah"
        Currency.USD -> "USD"
    }
    val currencyLockedReason: String
    fun currencyTitle(to: Currency): String
    val currencyBody: String
    val currencyConfirm: String
    val currencyKeep: String

    // Setting up the receipt and the printer.
    val receiptSettingsTitle: String
    val clinicNameLabel: String

    /** The heading of the first step, over the box for the name. */
    val clinicNameQuestion: String

    /** Under that heading: where the name is shown. */
    val clinicNameBody: String

    /** The window's title while the clinic's name isn't known. */
    val untitledWindow: String
    val clinicAddressLabel: String
    val closingLabel: String
    val closingHint: String
    val printerLabel: String
    val searchingPrinters: String
    val noPrinters: String
    val printersUnavailable: String

    /** Beside the chosen printer when the computer no longer has it. */
    fun printerNotFound(name: String): String
    val paperLabel: String
    val printReceipt: String
    val printSample: String
    val sendingToPrinter: String

    /** Why nothing can be printed here just now. */
    val sendingAnotherReceipt: String

    // The printed receipt.
    val receiptOwner: String
    val receiptPet: String

    /** In place of the time of payment when none was recorded. */
    val receiptBillDate: String
    fun receiptNumber(number: Int): String = "No. ${number.toString().padStart(4, '0')}"

    /** Under a changed price, with what one normally costs. */
    fun receiptNormalPrice(price: String): String
    val receiptTotal: String
    val receiptPaid: String

    /** The last line until the clinic types its own. */
    val receiptThanks: String

    /** Marks a test print, which is no proof of payment. */
    val receiptSample: String

    // The password and the recovery code.
    val passwordLabel: String
    val currentPasswordLabel: String
    val newPasswordLabel: String
    val passwordAgainLabel: String
    /** What the eye in a password box will do. */
    val showPassword: String
    val hidePassword: String

    /** The last block of the first start, after the name, the password and the code. */
    val setupBackup: String
    val makePasswordTitle: String
    val makePasswordBody: String
    val passwordRule: String
    val unlock: String
    val forgotPassword: String

    /** In place of a try, after too many wrong ones. */
    fun waitSeconds(seconds: Int): String
    val forgottenBody: String
    val newPasswordTitle: String
    val recoveryCode: String
    val saveCodeTitle: String
    val saveCodeBody: String
    val makingCode: String
    val tryAgain: String

    /** With [continueForNow], after the code or its confirmation could not be saved. */
    val continueHint: String
    val continueForNow: String

    /** With [continueForNow], after the clinic's name could not be saved. */
    val nameContinueHint: String
    val print: String
    val codeSaved: String
    val codeSent: String
    val codePrintFailed: String

    /** In place of the printers, on the page with the code. */
    val codeNoPrinters: String

    // On the printed code.
    val codePaperUse: String
    val codePaperKeep: String

    val lockNow: String
    val securityTitle: String
    val lockAfterLabel: String
    fun minutes(count: Int): String

    // What the Pomeranian says. See [darcy.veterinary.presentation.desktop.shell.pomeranianSays].
    /** [minutes] is null when the time of arrival is not known. */
    fun pomeranianWaiting(name: String, minutes: Long?): String
    val pomeranianAllDone: String
    fun pomeranianPay(methodChosen: Boolean): String

    /** An allergy or illness as it is said after a pet's name. */
    fun allergyAlert(allergy: String): String
    fun conditionAlert(condition: String): String
    fun pomeranianAlert(name: String, alert: String): String = "$name $alert."
    fun pomeranianAlerts(name: String, count: Int): String
    fun pomeranianUnpaid(count: Int): String
    val changePassword: String
    val changePasswordBody: String
    val passwordChanged: String
    val makeNewCode: String
    val makeNewCodeBody: String

    // Copies of the data. Never says that a copy is safe online, because that can't be seen.
    val backupTitle: String
    val backupExplained: String
    val backupOnPc: String

    /** In front of the folder. */
    val backupInFolder: String
    val backupSecondPlace: String
    val backupNoPlace: String

    /** When what this PC knew about the second place can't be read. */
    val placeForgotten: String
    fun lastBackup(time: String): String
    val noBackupYet: String
    val copiedToday: String
    val copiedYesterday: String

    /** Between the hours and the minutes in a list, and of a copy. */
    val timeMark: Char
    val backupPcFailed: String
    val backupPlaceFailed: String
    val backupNow: String
    val changePlace: String
    val savingBackup: String
    val tryingPlace: String
    val backupFinished: String
    val backupNotScrambled: String
    val backupCloud: String
    val choosePlaceTitle: String
    val choosePlaceBody: String

    /** Also the title of the window with the folders. */
    val choosePlace: String
    val choosePlaceLater: String

    /** After a folder that can't be used, when there was one before it. */
    val placeKept: String
    val placeQuestion: String
    val placeSameDrive: String
    val placeOtherClinic: String
    val usePlace: String
    val dropPlace: String
    fun backupNotice(notice: BackupNotice): String
    val seeBackup: String
    val closesByItself: String

    // Bringing a copy back.
    val restoreTitle: String
    val restoreFromBackup: String
    val restoreExplained: String
    val restoreThis: String

    /** What is in a copy. */
    fun copyContents(owners: Int, pets: Int): String

    /** Where a copy is, in a list. */
    val copyOnPc: String
    val copyInFolder: String
    val searchingCopies: String

    /** The same, below those that were found already. */
    val searchingMoreCopies: String
    val noCopiesHere: String

    /** What to do when there are no copies. */
    fun noCopiesNext(canPickFolder: Boolean): String
    val pickBackupFolder: String
    val pickOtherFile: String
    val restorePasswordTitle: String
    val restorePasswordBody: String
    val restoreQuestion: String
    fun restoreBody(day: String, oldData: OldData): String

    /** With data that can't be opened, whose own password can't be read. */
    val restoreUsesOldPassword: String

    /** The same, for a copy that has no password. */
    val restoreThenNewPassword: String
    val restoreConfirm: String
    val restoreDismiss: String
    val restoring: String
    val restoringNote: String

    /** After a minute. */
    val restoringLong: String

    /** The window was closed meanwhile. */
    val closingSoon: String
    val openingData: String
    fun restoredTo(day: String): String

    /** At the first start. */
    val restoreOffer: String
    val dataMissingTitle: String
    val dataMissingBody: String
    val startEmpty: String

    /** When a clinic without records picks a folder with copies. */
    val placeRestoreHint: String
    val restoreFromPlace: String
    val dataDamagedTitle: String
    val dataDamagedBody: String

    // "Bantuan", and the window after an error that the app can't go on after.
    val helpTitle: String

    /** The only place that says what the software is called. */
    fun helpVersion(version: String): String
    val helpExplained: String
    val saveReport: String
    val savingReport: String

    /** The file's name follows below it. */
    val reportSaved: String
    val reportFailed: String
    val openFolder: String
    val openFolderFailed: String
    val crashTitle: String
    val crashBody: String

    val addService: String
    val addServiceTitle: String
    val editServiceTitle: String
    val editService: String
    val serviceNameLabel: String
    fun priceLabel(currency: Currency): String

    /** Under the price box, with what was typed as the app reads it. */
    fun priceReadAs(price: String): String
    val priceUnset: String
    val serviceHidden: String
    val hideService: String
    val hideServiceNote: String
    val showService: String
    val showHiddenServices: String
    val hideHiddenServices: String
    val noServices: String

    /** In place of the bars of Laporan on a day without money. */
    val reportNothingToday: String
    /** While Laporan's numbers are being counted. */
    val reportLoading: String
    val reportToday: String
    val reportAllTime: String
    val reportVisitsToday: String
    /** Under "Hari ini" on Laporan. */
    val reportDoneToday: String
    val reportReceivedToday: String
    val reportOwners: String
    val reportPets: String
    val reportVisits: String
    val reportVisitsDone: String
    val reportVisitsCancelled: String
    val reportBillsUnpaid: String
    val reportBillsPaid: String
    val reportBillsVoided: String
    val reportMoneyReceived: String

    val startupFailedTitle: String
    val startupDataUnchanged: String
    val startupCopyAt: String
    val startupWhatToDo: String
    val startupCannotOpen: String
    val startupAlreadyOpenTitle: String
    val startupAlreadyOpen: String
    val startupNewerTitle: String
    val startupNewerData: String
    val startupNewerWhatToDo: String
    val startupDamagedTitle: String
    val startupDamagedData: String
    val startupDamagedWhatToDo: String

    val birthDate: String
    val dayLabel: String
    val monthLabel: String
    val yearLabel: String
    val chooseMonth: String
    val calendar: String
    val clearChoice: String
    val previousMonth: String
    val nextMonth: String

    val monthNames: List<String>

    /** Monday first. */
    val dayNames: List<String>
}

fun stringsFor(language: AppLanguage): Strings = when (language) {
    AppLanguage.INDONESIAN -> IndonesianStrings
    AppLanguage.ENGLISH -> EnglishStrings
}

val LocalStrings: ProvidableCompositionLocal<Strings> = staticCompositionLocalOf { IndonesianStrings }
