# Darcy Vet

Darcy Vet is a Kotlin desktop app for a veterinary clinic that runs its front desk from one PC. A receptionist can book a visit, check in a walk-in, find the pet's history and take payment without switching apps.

## Install on Windows (x64)

Download **Darcy Vet-0.3.0.msi** from the repository's **Releases** section. Double-click the installer, then open **Darcy Vet** from the Desktop or Start menu. Java is included. This preview is unsigned, so Windows may show a publisher warning.

Create a fictional clinic and a test password on first launch. The app starts in Indonesian and light mode. Change language and appearance in **Pengaturan**. The installed app keeps records and backups in `%LOCALAPPDATA%\Darcy Vet Portfolio\data`, separately from the program files.

## From check-in to payment

I designed **Today** around one question. Who needs attention next? The amber card highlights the next pet and gives staff one action to take. Unfinished visits from earlier days stay visible.

![Today in light mode with Milo waiting](screenshots/today-light.png)
[View Today in dark mode](screenshots/today-dark.png)

The visit follows the pet from arrival through notes and payment. Staff can skip notes, defer payment or close a visit without charge. A saved bill keeps its original prices even when the clinic updates its service list.

![Payment step in dark mode with service choices and an itemized bill](screenshots/payment-dark.png)

Both screens use fictional records from the [desktop gallery tests](src/test/kotlin/darcy/veterinary/presentation/desktop).

## What I built

- **Piksel interface** in Compose for Desktop, with Indonesian and English copy, light and dark themes, custom animal sprites and my Pomeranian artwork.
- **Clinic workflows** for owner and pet search, appointments, medical notes, receipts and daily totals by payment method.
- **Local storage** with SQLite migrations, automatic backups and restore. Kotlin services keep visit and billing rules separate from the UI.
- **Tests** for business rules, database upgrades, recovery and desktop interactions. GitHub Actions runs the suite on Linux.

## Build from source

Install JDK 17. From the project root, use the included Gradle wrapper. The first build needs internet access for dependencies.

| Task | Windows PowerShell | macOS or Linux |
| --- | --- | --- |
| Launch desktop | `.\gradlew.bat runDesktop` | `sh gradlew runDesktop` |
| Build and test | `.\gradlew.bat build` | `sh gradlew build` |

Development runs use the ignored `data/` directory. To build the MSI on Windows, set `JAVA_HOME` to a 64-bit JDK 17 and run [package-windows.ps1](package-windows.ps1) in PowerShell. The script fetches WiX and writes the installer to `build/installer/`.

## Status

Portfolio snapshot of v0.3.0. The Windows installer is available for testing. Receipt printing still needs a physical printer test. Use fictional data only. The desktop password does not encrypt records or backups, and the developer CLI can access records without the desktop login.

## Third-party materials

[Jersey 20](src/main/resources/fonts/Jersey20-OFL.txt) and [Schibsted Grotesk](src/main/resources/fonts/SchibstedGrotesk-OFL.txt) are bundled under the SIL Open Font License. The [Gradle license and notices](third-party/gradle/) cover the build tooling. These licenses do not cover Darcy Vet's original code or artwork.
