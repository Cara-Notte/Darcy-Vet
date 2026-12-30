package darcy.veterinary.presentation.desktop

const val PASSWORD = "rahasia 1"

const val CLINIC = "Klinik Uji"

/** The app past its first start: with a name, [CLINIC] unless it has one, [PASSWORD] a code that was written down, no second place, and unlocked. */
fun DesktopRuntime.opened(): DesktopRuntime = apply {
    settings.saveClinicName(appRuntime.settingsRepository.load().clinic.name.ifBlank { CLINIC })
    appRuntime.accessService.run {
        setPassword(PASSWORD)
        newCode()
        confirmCode()
    }
    backup.skipPlace()
    access.startUnlocked()
}
