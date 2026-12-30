package darcy.veterinary.presentation.desktop.text

/** What a view model wants to tell the user. [Strings.message] puts it into words. */
enum class UiMessage {
    OWNER_NAME_REQUIRED,
    PHONE_REQUIRED,
    PHONE_TAKEN,
    PET_NAME_REQUIRED,
    SPECIES_REQUIRED,
    WEIGHT_INVALID,
    BIRTH_DATE_INVALID,
    REASON_REQUIRED,
    TIME_REQUIRED,
    TIME_INVALID,
    TIME_PASSED,
    TIME_TAKEN_WARNING,
    DIAGNOSIS_REQUIRED,
    TREATMENT_REQUIRED,
    SERVICE_REQUIRED,
    /** A price typed on a bill, where zero is allowed. */
    BILL_PRICE_INVALID,
    TOTAL_ZERO,
    METHOD_REQUIRED,
    /** What is stored is no longer the bill on the page, so nothing was paid. */
    BILL_CHANGED,
    /** A zero total on a bill without a visit, which can't be closed without charge. */
    BILL_TOTAL_ZERO,
    SERVICE_NAME_REQUIRED,
    SERVICE_NAME_TAKEN,
    PRICE_INVALID,
    UNDO_REASON_REQUIRED,
    REOPEN_REASON_REQUIRED,
    /** A receipt needs the clinic's name and a printer before it can be printed. */
    CLINIC_NAME_MISSING,

    /** At the box for the name, which can't be left empty. */
    CLINIC_NAME_EMPTY,
    PRINTER_NOT_CHOSEN,
    PRINTER_MISSING,
    PRINT_FAILED,
    /** Windows took the job, which is not the same as paper coming out. */
    SENT_TO_PRINTER,
    PASSWORD_TOO_SHORT,
    PASSWORDS_DIFFER,
    PASSWORD_WRONG,
    CODE_WRONG,
    /** A password or code could not be checked or saved. */
    ACCESS_FAILED,
    /** A folder for the second copy. */
    PLACE_INSIDE_DATA,
    PLACE_UNUSABLE,
    /** The folder didn't answer in time. */
    PLACE_SILENT,
    /** After [PLACE_SILENT]: the folder answered, and is in use. */
    PLACE_ANSWERED,
    BACKUP_DATA_DAMAGED,
    /** After a restore that failed with the data file gone: whether the data from before could be put back. */
    RESTORE_FAILED_DATA_BACK,
    RESTORE_FAILED_DATA_GONE,
    /** Why a copy was not brought back. In every case nothing has changed. */
    COPY_DAMAGED,
    COPY_NEWER,
    SAVING_TODAY_FAILED,
    RESTORE_FAILED,
    FOLDER_WITHOUT_COPIES,
    SAVED,
    LOAD_FAILED,
    /** For a form, where going elsewhere would lose what was typed. */
    LOAD_FAILED_STAY,
    UNEXPECTED
}
