package darcy.veterinary.presentation.desktop.text

import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.PetSex
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.Species
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.presentation.desktop.backup.BackupNotice
import darcy.veterinary.presentation.desktop.backup.OldData
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StringsTest {
    @Test
    fun `each language has its own strings`() {
        assertEquals(IndonesianStrings, stringsFor(AppLanguage.INDONESIAN))
        assertEquals(EnglishStrings, stringsFor(AppLanguage.ENGLISH))
    }

    @Test
    fun `every value has text in both languages`() {
        AppLanguage.entries.map(::stringsFor).forEach { strings ->
            val texts = AppointmentStatus.entries.map(strings::status) +
                VisitType.entries.map(strings::visitType) +
                ClinicService.entries.map(strings::service) +
                PetSex.entries.map(strings::sex) +
                Species.entries.map { strings.species(it.name) } +
                UiMessage.entries.map(strings::message) +
                AppLanguage.entries.map(strings::languageName) +
                AppAppearance.entries.map(strings::appearanceName) +
                listOf(
                    strings.cut, strings.copy, strings.paste, strings.selectAll, strings.menuToday, strings.menuPets, strings.menuReports, strings.menuSettings,
                    strings.discardTitle, strings.discardBody, strings.discardConfirm, strings.discardStay,
                    strings.languageLabel, strings.appearanceLabel, strings.reportToday, strings.reportAllTime,
                    strings.reportVisitsToday, strings.reportOwners, strings.reportPets, strings.reportVisits,
                    strings.reportVisitsDone, strings.reportVisitsCancelled, strings.reportBillsUnpaid,
                    strings.reportBillsPaid, strings.reportBillsVoided, strings.reportMoneyReceived,
                    strings.startupFailedTitle, strings.startupDataUnchanged, strings.startupCopyAt,
                    strings.startupWhatToDo, strings.startupCannotOpen, strings.startupAlreadyOpenTitle,
                    strings.startupAlreadyOpen, strings.startupNewerTitle, strings.startupNewerData,
                    strings.startupNewerWhatToDo, strings.startupDamagedTitle, strings.startupDamagedData,
                    strings.startupDamagedWhatToDo
                ) +
                listOf(
                    strings.newVisit, strings.visitsTitle, strings.todaysVisits, strings.unfinishedEarlier,
                    strings.arrive, strings.enterNotes, strings.pay, strings.view, strings.previousDay,
                    strings.nextDay, strings.backToToday, strings.close, strings.noVisitsToday,
                    strings.noVisitsThatDay, strings.received, strings.moreWarnings(2)
                ) +
                listOf(
                    strings.newVisitTitle, strings.stepPet, strings.stepWhen, strings.stepWhy,
                    strings.whichPet, strings.searchLabel, strings.noMatches, strings.addOwnerAndPet,
                    strings.addPetForOwner, strings.addAnotherPetFor("x"), strings.ownerHeading, strings.petHeading, strings.ownerName,
                    strings.phone, strings.ownerEmail, strings.petName, strings.speciesLabel,
                    strings.speciesOther, strings.otherSpeciesLabel, strings.moreDetails, strings.hideDetails,
                    strings.breed, strings.sexLabel, strings.weightLabel, strings.allergies,
                    strings.conditions, strings.phoneBelongsTo, strings.pickExistingPet, strings.addPetToOwner, strings.changeNumber,
                    strings.whenTitle, strings.whenNow, strings.whenBook, strings.timeLabel,
                    strings.whyTitle, strings.visitTypeLabel, strings.reasonLabel, strings.vetLabel,
                    strings.back, strings.next, strings.save
                ) +
                listOf(
                    strings.vetNotes, strings.saveAndContinue, strings.skip, strings.diagnosis,
                    strings.treatment, strings.notes, strings.vet, strings.noNotes, strings.vetNotRecorded,
                    strings.changeNotes, strings.pastRecords, strings.showAll, strings.allergiesHeading,
                    strings.conditionsHeading, strings.reschedule, strings.cancelVisit, strings.visitCancelled,
                    strings.closeFree, strings.noCharge, strings.total, strings.paid,
                    strings.payLater, strings.alreadyPaid, strings.finishVisit, strings.undoPayment,
                    strings.undoReason, strings.payTitle, strings.payBody, strings.payConfirm, strings.paymentMethodLabel, strings.methodNotRecorded,
                    strings.receiptTakeBack, strings.undoBillBody, strings.reportReceivedToday,
                    strings.payDismiss, strings.closeFreeTitle, strings.closeFreeBody, strings.cancelTitle, strings.arriveEarlyTitle, strings.arriveEarlyBody("x"), strings.arriveEarlyConfirm,
                    strings.cancelBody, strings.undoTitle, strings.undoBody, strings.undoMoney, strings.reopenVisit, strings.reopenTitle, strings.reopenBody, strings.addOne("x"),
                    strings.removeOne("x")
                ) +
                listOf(
                    strings.birthDate, strings.dayLabel, strings.monthLabel, strings.yearLabel,
                    strings.chooseMonth, strings.clearChoice, strings.previousMonth, strings.nextMonth
                ) +
                listOf(
                    strings.addPetTitle, strings.editOwner, strings.editPet,
                    strings.otherPets, strings.editData, strings.moreActions, strings.bornOn("1 Jan 2024"), strings.billsTab(2), strings.ageYears(2), strings.ageMonths(2),
                    strings.noVisitsYet, strings.correctRecord, strings.showPreviousVersions,
                    strings.hidePreviousVersions, strings.replacedOn("x"), strings.bills, strings.noBills,
                    strings.openVisit, strings.voidBill, strings.voidTitle, strings.voidBody
                ) +
                listOf(
                    strings.currencyLabel, strings.currencyLockedReason, strings.currencyBody,
                    strings.currencyConfirm, strings.currencyKeep,
                    strings.addService, strings.addServiceTitle, strings.editServiceTitle, strings.editService,
                    strings.serviceNameLabel, strings.priceReadAs("x"), strings.priceUnset, strings.serviceHidden,
                    strings.hideService, strings.hideServiceNote, strings.showService, strings.showHiddenServices,
                    strings.hideHiddenServices, strings.noServices
                ) +
                listOf(
                    strings.reportNothingToday, strings.reportLoading, strings.languageTitle, strings.pricesTitle,
                    strings.settingsClinicAbout, strings.settingsPricesAbout, strings.settingsLanguageAbout,
                    strings.settingsSecurityAbout, strings.settingsBackupAbout, strings.settingsHelpAbout,
                    strings.serviceCount(2), strings.lockState(5), strings.versionState("1"),
                    strings.backupFolderFailed, strings.backupFolderForgotten, strings.backupRunning,
                    strings.reportDoneToday, strings.serviceCountUnpriced(5, 2), strings.autoLockTitle,
                    strings.passwordAndCodeTitle, strings.changePasswordAbout, strings.makeNewCodeAbout
                ) +
                listOf(
                    strings.receiptSettingsTitle, strings.clinicNameLabel,
                    strings.clinicAddressLabel, strings.closingLabel, strings.closingHint, strings.printerLabel,
                    strings.searchingPrinters, strings.noPrinters, strings.printersUnavailable,
                    strings.printerNotFound("x"), strings.paperLabel, strings.printSample, strings.sendingToPrinter,
                    strings.sendingAnotherReceipt
                ) +
                listOf(
                    strings.passwordLabel, strings.currentPasswordLabel, strings.newPasswordLabel,
                    strings.passwordAgainLabel, strings.showPassword, strings.hidePassword, strings.makePasswordTitle,
                    strings.makePasswordBody, strings.passwordRule, strings.unlock, strings.forgotPassword,
                    strings.waitSeconds(1), strings.waitSeconds(30), strings.forgottenBody, strings.newPasswordTitle,
                    strings.recoveryCode, strings.saveCodeTitle, strings.saveCodeBody, strings.makingCode,
                    strings.tryAgain, strings.continueHint, strings.continueForNow, strings.nameContinueHint, strings.print, strings.codeSaved, strings.codeSent, strings.codePrintFailed,
                    strings.codeNoPrinters, strings.codePaperUse, strings.codePaperKeep, strings.lockNow,
                    strings.securityTitle, strings.lockAfterLabel, strings.minutes(5), strings.pomeranianWaiting("x", null), strings.pomeranianWaiting("x", 80),
                    strings.pomeranianAllDone, strings.pomeranianPay(false), strings.pomeranianPay(true),
                    strings.allergyAlert("x"), strings.conditionAlert("x"), strings.pomeranianAlerts("x", 2),
                    strings.pomeranianUnpaid(2), strings.changePassword,
                    strings.changePasswordBody, strings.passwordChanged, strings.makeNewCode, strings.makeNewCodeBody
                ) +
                listOf(
                    strings.backupTitle, strings.backupExplained, strings.backupOnPc,
                    strings.backupInFolder, strings.backupSecondPlace, strings.backupNoPlace, strings.lastBackup("x"),
                    strings.noBackupYet, strings.copiedToday, strings.copiedYesterday, strings.backupPcFailed,
                    strings.backupPlaceFailed, strings.backupNow, strings.changePlace, strings.savingBackup, strings.tryingPlace, strings.placeForgotten,
                    strings.backupFinished, strings.backupNotScrambled, strings.backupCloud, strings.choosePlaceTitle,
                    strings.choosePlaceBody, strings.choosePlace, strings.choosePlaceLater, strings.placeKept,
                    strings.placeQuestion, strings.placeSameDrive, strings.placeOtherClinic, strings.usePlace,
                    strings.dropPlace, strings.seeBackup, strings.closesByItself
                ) +
                BackupNotice.entries.map(strings::backupNotice) +
                listOf(
                    strings.restoreTitle, strings.restoreFromBackup, strings.restoreExplained, strings.restoreThis,
                    strings.copyContents(1, 1), strings.copyOnPc, strings.copyInFolder, strings.searchingCopies,
                    strings.searchingMoreCopies,
                    strings.noCopiesHere, strings.noCopiesNext(true), strings.noCopiesNext(false),
                    strings.pickBackupFolder, strings.pickOtherFile, strings.restorePasswordTitle,
                    strings.restorePasswordBody, strings.restoreQuestion, strings.restoreUsesOldPassword,
                    strings.restoreConfirm, strings.restoreDismiss, strings.restoring, strings.restoringNote,
                    strings.restoringLong, strings.closingSoon, strings.restoreThenNewPassword,
                    strings.openingData, strings.restoredTo("x"), strings.restoreOffer, strings.dataMissingTitle,
                    strings.dataMissingBody, strings.startEmpty, strings.placeRestoreHint, strings.restoreFromPlace,
                    strings.dataDamagedTitle, strings.dataDamagedBody
                ) +
                listOf(
                    strings.helpTitle, strings.helpExplained, strings.helpVersion("1"), strings.clinicNameQuestion, strings.clinicNameBody, strings.untitledWindow, strings.saveReport, strings.savingReport,
                    strings.reportSaved, strings.reportFailed, strings.openFolder, strings.openFolderFailed,
                    strings.crashTitle, strings.crashBody
                ) +
                OldData.entries.map { strings.restoreBody("x", it) } +
                listOf(
                    strings.receiptOwner, strings.receiptPet, strings.receiptBillDate, strings.receiptNumber(1),
                    strings.receiptNormalPrice("x"), strings.receiptTotal, strings.receiptPaid,
                    strings.receiptThanks, strings.receiptSample
                ) +
                Currency.entries.flatMap { listOf(strings.currencyName(it), strings.currencyTitle(it), strings.priceLabel(it)) } +
                PaymentStatus.entries.map(strings::billStatus) +
                strings.monthNames +
                strings.dayNames

            texts.forEach { assertTrue(it.isNotBlank()) }
            assertEquals(12, strings.monthNames.size)
            assertEquals(7, strings.dayNames.size)
        }
    }

    @Test
    fun `Darcy Vet is in no text of either language except Bantuan's`() {
        val folder = "src/main/kotlin/darcy/veterinary/presentation/desktop/text"
        for (file in listOf("IndonesianStrings.kt", "EnglishStrings.kt")) {
            val named = File("$folder/$file").readLines().filter { "Darcy" in it && !it.trimStart().startsWith("import") && !it.startsWith("package") }
            assertEquals(1, named.size, "$file: $named")
            assertTrue("helpVersion" in named.single(), "$file: $named")
        }
        assertEquals("Darcy Vet, versi 1.2", IndonesianStrings.helpVersion("1.2"))
        assertEquals("Darcy Vet, version 1.2", EnglishStrings.helpVersion("1.2"))
    }

    @Test
    fun `statuses use the agreed words`() {
        assertEquals(
            listOf("Belum datang", "Menunggu dokter", "Belum bayar", "Selesai", "Dibatalkan"),
            AppointmentStatus.entries.map(IndonesianStrings::status)
        )
        assertEquals(
            listOf("Not here yet", "Waiting for the vet", "To pay", "Done", "Cancelled"),
            AppointmentStatus.entries.map(EnglishStrings::status)
        )
    }

    @Test
    fun `the side menu uses the agreed words`() {
        assertEquals(
            listOf("Hari Ini", "Pemilik & Hewan", "Laporan", "Pengaturan"),
            with(IndonesianStrings) { listOf(menuToday, menuPets, menuReports, menuSettings) }
        )
    }

    @Test
    fun `species codes are translated`() {
        val codes = Species.entries.map { it.name }
        assertEquals(
            listOf(
                "Anjing", "Kucing", "Kelinci", "Burung", "Hamster", "Marmut", "Landak mini", "Sugar glider",
                "Musang", "Ayam", "Kura-kura", "Kadal", "Ular", "Ikan"
            ),
            codes.map(IndonesianStrings::species)
        )
        assertEquals(
            listOf(
                "Dog", "Cat", "Rabbit", "Bird", "Hamster", "Guinea pig", "Hedgehog", "Sugar glider",
                "Civet", "Chicken", "Turtle", "Lizard", "Snake", "Fish"
            ),
            codes.map(EnglishStrings::species)
        )
    }

    @Test
    fun `species the clinic typed is shown as typed`() {
        listOf("Dog", "dog", " DOG", "Hamster").forEach {
            assertEquals(it, IndonesianStrings.species(it))
            assertEquals(it, EnglishStrings.species(it))
        }
    }

    @Test
    fun `a starting service is translated and a typed name is not`() {
        val starter = ServiceName.Starter(ClinicService.GROOMING)
        assertEquals("Perawatan bulu", IndonesianStrings.serviceName(starter))
        assertEquals("Grooming", EnglishStrings.serviceName(starter))
        listOf(IndonesianStrings, EnglishStrings).forEach {
            assertEquals("Potong kuku", it.serviceName(ServiceName.Typed("Potong kuku")))
        }
    }
}
