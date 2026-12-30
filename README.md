# Darcy Vet

Darcy Vet helps a veterinary clinic manage appointments, medical records and payments on one Windows PC. It works in Indonesian and English, with light and dark themes.

[![Download Darcy Vet for Windows](screenshots/download-windows.svg)](https://github.com/Cara-Notte/Darcy-Vet/releases/latest/download/Darcy-Vet-Windows-x64.msi)

Windows x64 · MSI installer · Java included · [Release notes](https://github.com/Cara-Notte/Darcy-Vet/releases/latest)

![Milo waiting for the vet on the daily schedule](screenshots/today-light.png)

[![View in dark mode](screenshots/view-dark.svg)](screenshots/today-dark.png)

## Today’s schedule

See who’s waiting and what each pet needs next. Milo has already checked in, so the amber card takes you straight to the vet’s notes. Unfinished visits from earlier days stay on the list.


## Book a visit or check in a walk-in

Choose **New visit** and search by pet name, owner or phone number. If it’s their first visit, register the owner and pet right there. Pick one of 14 illustrated animals or enter another species, then choose a time and add the reason for the visit.

| Register a new pet | Look up a returning patient |
| --- | --- |
| ![The Indonesian registration screen with 14 animal portraits and an option for other species](screenshots/new-pet.png) | ![Coco’s profile in dark mode showing an allergy, previous treatments and two unpaid bills](screenshots/pet-history.png) |

Under **Owners & Pets**, each pet has a page for medical notes, visits and bills. If an owner brings in a different pet, you can switch between their animals without entering the owner’s details again.

## From the exam room to checkout

Allergy warnings stay visible as the visit moves from check-in to payment. Record the diagnosis, treatment and follow-up notes, or skip this step for a visit that only needs a bill.

![Milo’s visit with a penicillin allergy warning and fields for the vet’s notes](screenshots/visit-notes.png)

Choose services from the clinic’s price list. You can adjust a quantity or price for this visit. Changing the price list later leaves saved bills intact.

![The service list and Milo’s itemized bill for a consultation and two vaccinations](screenshots/payment-dark.png)

Record a payment by cash, QRIS, bank transfer or card. **Pay later** keeps the bill open on the pet’s page. You can also close a visit without charge.

## Receipts and daily totals

| After payment | At the end of the day |
| --- | --- |
| ![Milo’s completed visit with a paid bill and the option to print a receipt](screenshots/paid-visit.png) | ![Daily report showing Rp 1,450,000 received across cash, QRIS and transfers](screenshots/daily-report.png) |
| Print a receipt or undo a mistaken payment on the same day. | Check takings by payment method, count completed visits and see how many bills are still open. |

## Set up Darcy Vet

1. Double-click the installer and select **Next**. Keep the suggested location or choose an empty folder you can write to. Leave the Desktop and Start menu shortcuts checked, then choose **Install**. Keep **Launch Darcy Vet** checked and click **Finish** to open the app. Windows may show a publisher warning because this preview is unsigned.
2. Enter a fictional clinic name, choose a password and save the recovery code. The app starts in Indonesian. Open **Pengaturan → Bahasa & tampilan** to switch to English or dark mode.
3. Set service prices and choose rupiah or US dollars before the first bill. Add the clinic details you want printed on receipts.

Records stay on the PC. Darcy Vet makes daily backups and keeps up to 30 days of copies. You can choose a second location, such as a USB drive, and restore a backup from Settings.

> **Preview for evaluation with fictional records only.** The password locks the desktop app. Records and backups are unencrypted, and the command-line tool can read them without the desktop login. Receipt printing still needs testing on a physical printer.

## Credits

[Jersey 20](src/main/resources/fonts/Jersey20-OFL.txt) and [Schibsted Grotesk](src/main/resources/fonts/SchibstedGrotesk-OFL.txt) are bundled under the SIL Open Font License. The [Gradle license and notices](third-party/gradle/) cover the build tooling. These licenses do not cover Darcy Vet's original code or artwork.
