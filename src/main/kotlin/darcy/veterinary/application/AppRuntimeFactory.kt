package darcy.veterinary.application

import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.database.DatabaseUpgrader
import darcy.veterinary.infrastructure.security.SecretHasher
import darcy.veterinary.infrastructure.sqlite.SqliteAccessRepository
import darcy.veterinary.infrastructure.sqlite.SqliteAppointmentRepository
import darcy.veterinary.infrastructure.sqlite.SqliteInvoiceRepository
import darcy.veterinary.infrastructure.sqlite.SqliteInvoiceStatusHistoryRepository
import darcy.veterinary.infrastructure.sqlite.SqliteMedicalRecordRepository
import darcy.veterinary.infrastructure.sqlite.SqliteMedicalRecordRevisionRepository
import darcy.veterinary.infrastructure.sqlite.SqliteOwnerRepository
import darcy.veterinary.infrastructure.sqlite.SqlitePetRepository
import darcy.veterinary.infrastructure.sqlite.SqlitePriceListRepository
import darcy.veterinary.infrastructure.sqlite.SqliteSettingsRepository
import darcy.veterinary.infrastructure.storage.NoOpClinicStorage
import java.time.Clock

object AppRuntimeFactory {
    fun sqlite(config: DatabaseConfig = DatabaseConfig(), clock: Clock = Clock.systemDefaultZone()): AppRuntime {
        val connectionFactory = DatabaseConnectionFactory(config)
        DatabaseUpgrader(config).upgrade()

        val ownerRepository = SqliteOwnerRepository(connectionFactory)
        val petRepository = SqlitePetRepository(connectionFactory)
        val appointmentRepository = SqliteAppointmentRepository(connectionFactory)
        val medicalRecordRepository = SqliteMedicalRecordRepository(connectionFactory)
        val invoiceRepository = SqliteInvoiceRepository(connectionFactory)
        val medicalRecordRevisionRepository = SqliteMedicalRecordRevisionRepository(connectionFactory)
        val invoiceStatusHistoryRepository = SqliteInvoiceStatusHistoryRepository(connectionFactory)

        val settingsRepository = SqliteSettingsRepository(connectionFactory)

        val ownerService = OwnerService(ownerRepository)
        val patientService = PatientService(petRepository, ownerRepository)
        val appointmentService = AppointmentService(appointmentRepository, petRepository)
        val medicalRecordService = MedicalRecordService(
            medicalRecordRepository,
            petRepository,
            appointmentRepository,
            revisionRepository = medicalRecordRevisionRepository
        )
        val billingService = BillingService(
            invoiceRepository,
            petRepository,
            statusHistoryRepository = invoiceStatusHistoryRepository,
            clock = clock
        )
        val priceListService = PriceListService(SqlitePriceListRepository(connectionFactory), invoiceRepository)
        val visitService = VisitService(
            appointmentRepository,
            appointmentService,
            medicalRecordService,
            billingService,
            currency = { priceListService.currency },
            clock = clock
        )
        val reportService = ClinicReportService(
            ownerRepository,
            petRepository,
            appointmentRepository,
            invoiceRepository,
            currency = { priceListService.currency }
        )
        val clinicWorkspaceFacade = ClinicWorkspaceFacade(
            ownerService = ownerService,
            patientService = patientService,
            appointmentService = appointmentService,
            recordService = medicalRecordService,
            billingService = billingService
        )
        val appointmentBoardFacade = AppointmentBoardFacade(
            ownerService = ownerService,
            patientService = patientService,
            appointmentService = appointmentService
        )
        val visitBoardFacade = VisitBoardFacade(
            ownerService = ownerService,
            patientService = patientService,
            appointmentService = appointmentService,
            billingService = billingService
        )
        val petFinder = PetFinder(ownerService, patientService)

        return AppRuntime(
            ownerRepository = ownerRepository,
            petRepository = petRepository,
            appointmentRepository = appointmentRepository,
            medicalRecordRepository = medicalRecordRepository,
            invoiceRepository = invoiceRepository,
            medicalRecordRevisionRepository = medicalRecordRevisionRepository,
            invoiceStatusHistoryRepository = invoiceStatusHistoryRepository,
            storage = NoOpClinicStorage,
            ownerService = ownerService,
            patientService = patientService,
            appointmentService = appointmentService,
            medicalRecordService = medicalRecordService,
            billingService = billingService,
            reportService = reportService,
            clinicWorkspaceFacade = clinicWorkspaceFacade,
            appointmentBoardFacade = appointmentBoardFacade,
            visitService = visitService,
            visitBoardFacade = visitBoardFacade,
            petFinder = petFinder,
            settingsRepository = settingsRepository,
            priceListService = priceListService,
            receiptService = ReceiptService(billingService, patientService, ownerService),
            accessService = AccessService(SqliteAccessRepository(connectionFactory), SecretHasher(), clock)
        )
    }
}
