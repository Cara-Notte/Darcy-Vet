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

object IndonesianStrings : Strings {
    override fun status(status: AppointmentStatus): String = when (status) {
        AppointmentStatus.SCHEDULED -> "Belum datang"
        AppointmentStatus.WAITING -> "Menunggu dokter"
        AppointmentStatus.AWAITING_PAYMENT -> "Belum bayar"
        AppointmentStatus.COMPLETED -> "Selesai"
        AppointmentStatus.CANCELLED -> "Dibatalkan"
    }

    override fun visitType(type: VisitType): String = when (type) {
        VisitType.GENERAL -> "Periksa umum"
        VisitType.VACCINATION -> "Vaksinasi"
        VisitType.GROOMING -> "Perawatan bulu"
        VisitType.SURGERY -> "Operasi"
        VisitType.EMERGENCY -> "Darurat"
        VisitType.FOLLOW_UP -> "Kontrol ulang"
    }

    override fun service(service: ClinicService): String = when (service) {
        ClinicService.CONSULTATION -> "Konsultasi"
        ClinicService.GROOMING -> "Perawatan bulu"
        ClinicService.VACCINATION -> "Vaksinasi"
        ClinicService.BASIC_TREATMENT -> "Perawatan dasar"
        ClinicService.EXTENDED_CARE -> "Perawatan lanjutan"
    }

    override fun species(stored: String): String = when (Species.of(stored)) {
        Species.DOG -> "Anjing"
        Species.CAT -> "Kucing"
        Species.RABBIT -> "Kelinci"
        Species.BIRD -> "Burung"
        Species.HAMSTER -> "Hamster"
        Species.GUINEA_PIG -> "Marmut"
        Species.HEDGEHOG -> "Landak mini"
        Species.SUGAR_GLIDER -> "Sugar glider"
        Species.CIVET -> "Musang"
        Species.CHICKEN -> "Ayam"
        Species.TURTLE -> "Kura-kura"
        Species.LIZARD -> "Kadal"
        Species.SNAKE -> "Ular"
        Species.FISH -> "Ikan"
        null -> stored
    }

    override fun sex(sex: PetSex): String = when (sex) {
        PetSex.MALE -> "Jantan"
        PetSex.FEMALE -> "Betina"
        PetSex.UNKNOWN -> "Tidak diketahui"
    }

    override fun message(message: UiMessage): String = when (message) {
        UiMessage.OWNER_NAME_REQUIRED -> "Nama pemilik wajib diisi."
        UiMessage.PHONE_REQUIRED -> "Nomor telepon wajib diisi."
        UiMessage.PHONE_TAKEN -> "Nomor telepon ini sudah dipakai pemilik lain."
        UiMessage.PET_NAME_REQUIRED -> "Nama hewan wajib diisi."
        UiMessage.SPECIES_REQUIRED -> "Pilih atau ketik jenis hewan."
        UiMessage.WEIGHT_INVALID -> "Berat harus berupa angka lebih dari 0, misalnya 4,5."
        UiMessage.BIRTH_DATE_INVALID -> "Tanggal lahir tidak benar. Periksa lagi."
        UiMessage.REASON_REQUIRED -> "Alasan kunjungan wajib diisi."
        UiMessage.TIME_REQUIRED -> "Pilih jam dulu."
        UiMessage.TIME_INVALID -> "Jam tidak benar. Tulis seperti 16.30."
        UiMessage.TIME_PASSED -> "Waktu itu sudah lewat. Pilih waktu lain."
        UiMessage.TIME_TAKEN_WARNING -> "Sudah ada kunjungan lain pada jam ini."
        UiMessage.DIAGNOSIS_REQUIRED -> "Diagnosis wajib diisi."
        UiMessage.TREATMENT_REQUIRED -> "Perawatan wajib diisi."
        UiMessage.SERVICE_REQUIRED -> "Pilih minimal satu layanan."
        UiMessage.BILL_PRICE_INVALID ->
            "Harga belum benar atau terlalu besar. Tulis angka 0 atau lebih, dan periksa titik dan komanya."
        UiMessage.TOTAL_ZERO -> "Totalnya nol, jadi tidak ada yang perlu dibayar. Tekan \"$closeFree\"."
        UiMessage.METHOD_REQUIRED -> "Pilih cara bayar dulu."
        UiMessage.BILL_CHANGED ->
            "Tagihan ini baru saja berubah, jadi belum ada yang dibayar. Periksa lagi totalnya, lalu pilih cara bayar."
        UiMessage.BILL_TOTAL_ZERO ->
            "Totalnya nol, jadi tidak ada yang perlu dibayar. Tagihannya bisa dibatalkan."
        UiMessage.SERVICE_NAME_REQUIRED -> "Nama layanan wajib diisi."
        UiMessage.SERVICE_NAME_TAKEN -> "Sudah ada layanan dengan nama ini. Pakai nama lain."
        UiMessage.PRICE_INVALID -> "Harga tidak benar. Tulis angka lebih dari 0, periksa juga titik dan komanya."
        UiMessage.UNDO_REASON_REQUIRED -> "Tulis alasan pembatalan pembayaran."
        UiMessage.REOPEN_REASON_REQUIRED -> "Tulis alasan membuka lagi kunjungan."
        UiMessage.CLINIC_NAME_MISSING -> "Isi nama klinik dulu, untuk dicetak di struk."
        UiMessage.CLINIC_NAME_EMPTY -> "Isi nama klinik dulu."
        UiMessage.PRINTER_NOT_CHOSEN -> "Pilih printer untuk struk dulu."
        UiMessage.PRINTER_MISSING ->
            "Printer tidak ditemukan. Periksa apakah printer menyala dan tersambung, " +
                "atau pilih printer lain di $menuSettings."
        UiMessage.PRINT_FAILED -> "Struk tidak bisa dikirim ke printer. Periksa printernya, lalu coba lagi."
        UiMessage.SENT_TO_PRINTER -> "Struk dikirim ke printer."
        UiMessage.PASSWORD_TOO_SHORT -> "Kata sandi terlalu pendek. Minimal 6 huruf, angka, atau tanda."
        UiMessage.PASSWORDS_DIFFER -> "Tidak sama dengan kata sandi di atas. Ketik lagi."
        UiMessage.PASSWORD_WRONG -> "Kata sandi salah. Coba lagi."
        UiMessage.CODE_WRONG -> "Kode salah. Periksa lagi, lalu coba lagi."
        UiMessage.ACCESS_FAILED ->
            "Terjadi kesalahan. Coba lagi. Jika masih gagal, tutup aplikasi ini lalu buka lagi."
        UiMessage.PLACE_INSIDE_DATA -> "Folder ini dipakai untuk data klinik. Pilih folder lain."
        UiMessage.PLACE_UNUSABLE ->
            "Cadangan tidak bisa disimpan di folder itu. Pastikan USB atau foldernya bisa dipakai dan belum penuh, atau pilih folder lain."
        UiMessage.PLACE_SILENT ->
            "Folder itu tidak menjawab. Cabut lalu pasang lagi USB-nya, atau pilih folder lain."
        UiMessage.PLACE_ANSWERED -> "Folder yang tadi tidak menjawab sudah bisa dipakai, dan sekarang menjadi tempat kedua."
        UiMessage.BACKUP_DATA_DAMAGED ->
            "File data klinik rusak, jadi tidak bisa dicadangkan. Cadangan yang lama tetap disimpan. Pulihkan data dari cadangan."
        UiMessage.COPY_DAMAGED ->
            "File ini rusak atau bukan cadangan aplikasi ini, jadi tidak bisa dipakai. Tidak ada yang berubah. Pilih cadangan lain."
        UiMessage.COPY_NEWER ->
            "Cadangan ini dari versi aplikasi yang lebih baru. Tidak ada yang berubah. Perbarui aplikasi ini dulu, " +
                "atau pilih cadangan lain."
        UiMessage.SAVING_TODAY_FAILED ->
            "Data yang sekarang tidak bisa disimpan dulu sebagai cadangan, jadi tidak ada yang dipulihkan atau berubah. " +
                "Disk PC ini mungkin penuh. Kosongkan sedikit ruang, lalu coba lagi."
        UiMessage.RESTORE_FAILED ->
            "Data tidak bisa dipulihkan. Tidak ada yang berubah. Kalau cadangannya di USB, pastikan USB terpasang, " +
                "lalu coba lagi atau pilih cadangan lain."
        UiMessage.RESTORE_FAILED_DATA_BACK ->
            "Data tidak bisa dipulihkan. Data yang lama sudah kembali, dan tidak ada yang berubah. Anda bisa mencoba lagi."
        UiMessage.RESTORE_FAILED_DATA_GONE -> "Data tidak bisa dipulihkan. Coba lagi, atau pilih cadangan lain."
        UiMessage.FOLDER_WITHOUT_COPIES -> "Tidak ada cadangan aplikasi ini di folder itu. Pilih folder lain."
        UiMessage.SAVED -> "Tersimpan."
        UiMessage.LOAD_FAILED -> "Data tidak bisa dibuka. Pindah ke menu lain, lalu coba lagi."
        UiMessage.LOAD_FAILED_STAY -> "Data tidak bisa dibuka. Coba lagi di sini."
        UiMessage.UNEXPECTED -> "Terjadi kesalahan. Periksa apakah data sudah tersimpan, lalu coba lagi."
    }

    override fun paymentMethod(method: PaymentMethod): String = when (method) {
        PaymentMethod.CASH -> "Tunai"
        PaymentMethod.QRIS -> "QRIS"
        PaymentMethod.TRANSFER -> "Transfer"
        PaymentMethod.CARD -> "Kartu"
    }

    override val paymentMethodLabel: String = "Cara bayar"
    override val methodNotRecorded: String = "Cara bayar tidak dicatat"

    override fun appearanceName(appearance: AppAppearance): String = when (appearance) {
        AppAppearance.LIGHT -> "Terang"
        AppAppearance.DARK -> "Gelap"
    }

    override val menuToday: String = "Hari Ini"
    override val menuPets: String = "Pemilik & Hewan"
    override val menuReports: String = "Laporan"
    override val menuSettings: String = "Pengaturan"
    override val decimalMark: Char = ','
    override val cut: String = "Potong"
    override val copy: String = "Salin"
    override val paste: String = "Tempel"
    override val selectAll: String = "Pilih semua"
    override val discardTitle: String = "Buang perubahan?"
    override val discardBody: String = "Isian dan pilihan Anda belum disimpan dan akan hilang."
    override val discardConfirm: String = "Buang"
    override val discardStay: String = "Lanjut mengisi"
    override val newVisit: String = "Kunjungan baru"
    override val visitsTitle: String = "Kunjungan"
    override val todaysVisits: String = "Hari ini"
    override val unfinishedEarlier: String = "Belum selesai dari hari sebelumnya"
    override val arrive: String = "Datang"
    override val enterNotes: String = "Isi catatan dokter"
    override val pay: String = "Bayar"
    override val view: String = "Lihat"
    override val previousDay: String = "Hari sebelumnya"
    override val nextDay: String = "Hari berikutnya"
    override val backToToday: String = "Kembali ke hari ini"
    override val close: String = "Tutup"
    override val noVisitsToday: String = "Belum ada kunjungan hari ini."
    override val noVisitsThatDay: String = "Tidak ada kunjungan pada tanggal ini."
    override fun moreWarnings(count: Int): String = "+$count\u00A0lagi"
    override val received: String = "Diterima"
    override val newVisitTitle: String = "Kunjungan baru"
    override val stepPet: String = "Hewan"
    override val stepWhen: String = "Waktu"
    override val stepWhy: String = "Alasan"
    override val whichPet: String = "Hewan yang mana?"
    override val searchLabel: String = "Cari nama hewan, nama pemilik, atau nomor telepon"
    override val noMatches: String = "Tidak ada yang cocok."
    override val addOwnerAndPet: String = "Tambah pemilik & hewan baru"
    override val addPetForOwner: String = "Belum punya hewan. Tambah hewan."
    override fun addAnotherPetFor(owner: String): String = "Tambah hewan lain untuk $owner"
    override val ownerHeading: String = "Pemilik"
    override val petHeading: String = "Hewan"
    override val ownerName: String = "Nama pemilik"
    override val phone: String = "Nomor telepon"
    override val ownerEmail: String = "Email pemilik"
    override val petName: String = "Nama hewan"
    override val speciesLabel: String = "Jenis hewan"
    override val speciesOther: String = "Lainnya"
    override val otherSpeciesLabel: String = "Jenis hewan lainnya"
    override val moreDetails: String = "Detail tambahan"
    override val hideDetails: String = "Tutup detail tambahan"
    override val breed: String = "Ras"
    override val sexLabel: String = "Jenis kelamin"
    override val weightLabel: String = "Berat (kg)"
    override val allergies: String = "Alergi (pisahkan dengan koma)"
    override val conditions: String = "Penyakit (pisahkan dengan koma)"
    override val phoneBelongsTo: String = "Nomor ini sudah dipakai oleh:"
    override val pickExistingPet: String = "Kalau hewannya sudah terdaftar, pilih di sini:"
    override val addPetToOwner: String = "Tambah hewan ke pemilik ini"
    override val changeNumber: String = "Ganti nomor"
    override val whenTitle: String = "Kapan?"
    override val whenNow: String = "Sekarang"
    override val whenBook: String = "Buat janji"
    override val timeLabel: String = "Jam (pilih atau tulis)"
    override val whyTitle: String = "Untuk apa datang?"
    override val visitTypeLabel: String = "Jenis kunjungan"
    override val reasonLabel: String = "Alasan kunjungan"
    override val vetLabel: String = "Nama dokter (boleh kosong)"
    override val back: String = "Kembali"
    override val next: String = "Lanjut"
    override val save: String = "Simpan"
    override val vetNotes: String = "Catatan dokter"
    override val saveAndContinue: String = "Simpan & lanjut"
    override val skip: String = "Lewati"
    override val diagnosis: String = "Diagnosis"
    override val treatment: String = "Perawatan"
    override val notes: String = "Catatan"
    override val vet: String = "Dokter"
    override val noNotes: String = "Belum ada catatan dokter."
    override val vetNotRecorded: String = "tidak dicatat"
    override val changeNotes: String = "Ubah catatan dokter"
    override val pastRecords: String = "Riwayat catatan"
    override val showAll: String = "Lihat semua"
    override val allergiesHeading: String = "Alergi"
    override val conditionsHeading: String = "Penyakit"
    override val reschedule: String = "Ganti jadwal"
    override val cancelVisit: String = "Batalkan kunjungan"
    override val visitCancelled: String = "Kunjungan ini sudah dibatalkan."
    override val closeFree: String = "Tutup tanpa biaya"
    override val noCharge: String = "Tanpa biaya"
    override val total: String = "Total"
    override val paid: String = "Sudah dibayar"
    override val payLater: String = "Bayar nanti"
    override val alreadyPaid: String = "Tagihan ini sudah dibayar. Kunjungannya tinggal diselesaikan."
    override val finishVisit: String = "Selesaikan kunjungan"
    override val undoPayment: String = "Batalkan pembayaran"
    override val undoReason: String = "Alasan"
    override val payTitle: String = "Sudah dibayar?"
    override val payBody: String = "Periksa dulu layanan dan totalnya."
    override val payConfirm: String = "Ya, sudah dibayar"
    override val payDismiss: String = "Belum"
    override val closeFreeTitle: String = "Tutup tanpa biaya?"
    override val closeFreeBody: String = "Kunjungan selesai tanpa pembayaran. Tagihan yang belum dibayar ikut dibatalkan."
    override val arriveEarlyTitle: String = "Sudah datang sekarang?"
    override fun arriveEarlyBody(booked: String): String =
        "Janjinya untuk $booked. Waktu janji itu akan diganti dengan waktu sekarang."
    override val arriveEarlyConfirm: String = "Ya, sudah datang"
    override val cancelTitle: String = "Batalkan kunjungan?"
    override val cancelBody: String = "Kunjungan yang dibatalkan tidak bisa dibuka lagi. Tagihan yang belum dibayar ikut dibatalkan."
    override val undoTitle: String = "Batalkan pembayaran?"
    override val undoBody: String = "Kunjungan kembali ke \"Belum bayar\"."
    override val undoMoney: String = "Uangnya tidak lagi dihitung sebagai uang diterima."
    override val receiptTakeBack: String = "Jika struk sudah dicetak, minta kembali dari pelanggan."
    override val undoBillBody: String
        get() = "Tagihan kembali menjadi \"${billStatus(PaymentStatus.UNPAID)}\"."
    override val reopenVisit: String = "Buka lagi kunjungan"
    override val reopenTitle: String = "Buka lagi kunjungan?"
    override val reopenBody: String = "Kunjungan dibuka lagi dan kembali ke \"Belum bayar\"."
    override fun addOne(service: String): String = "Tambah $service"
    override fun removeOne(service: String): String = "Kurangi $service"
    override val services: String = "Layanan"
    override val bill: String = "Tagihan"
    override val serviceSearchLabel: String = "Cari layanan"
    override val noPricedServices: String =
        "Belum ada layanan yang ada harganya. Isi harga di $menuSettings > Daftar harga & mata uang."
    override fun normalPrice(price: String): String = "Harga normal $price"
    override val changePrice: String = "Ubah harga"
    override val changePriceBody: String = "Harga untuk satu layanan, hanya di tagihan ini."
    override val useNormalPrice: String = "Pakai harga normal"
    override val addPetTitle: String = "Tambah hewan"
    override val editOwner: String = "Ubah data pemilik"
    override val editPet: String = "Ubah data hewan"
    override val otherPets: String = "Hewan lain"
    override val editData: String = "Ubah data"
    override val moreActions: String = "Lainnya"
    override fun bornOn(date: String): String = "lahir $date"
    override fun billsTab(unpaid: Int): String = if (unpaid == 0) bills else "$bills ($unpaid belum dibayar)"
    override fun ageYears(years: Int): String = "$years tahun"
    override fun ageMonths(months: Int): String = "$months bulan"
    override val noVisitsYet: String = "Belum ada kunjungan."
    override val correctRecord: String = "Perbaiki catatan"
    override val showPreviousVersions: String = "Lihat versi sebelumnya"
    override val hidePreviousVersions: String = "Tutup versi sebelumnya"
    override fun replacedOn(moment: String): String = "Sebelum diubah pada $moment"
    override val bills: String = "Tagihan"
    override val noBills: String = "Belum ada tagihan."
    override fun billStatus(status: PaymentStatus): String = when (status) {
        PaymentStatus.UNPAID -> "Belum dibayar"
        PaymentStatus.PAID -> "Lunas"
        PaymentStatus.VOIDED -> "Dibatalkan"
    }
    override val openVisit: String = "Buka kunjungan"
    override val voidBill: String = "Batalkan tagihan"
    override val voidTitle: String = "Batalkan tagihan?"
    override val voidBody: String = "Tagihan yang dibatalkan tidak bisa dibayar lagi."
    override val languageLabel: String = "Bahasa"
    override val appearanceLabel: String = "Tampilan"
    override val languageTitle: String = "Bahasa & tampilan"
    override val pricesTitle: String = "Daftar harga & mata uang"
    override val settingsClinicAbout: String = "Nama klinik, isi struk, dan printer"
    override val settingsPricesAbout: String = "Harga layanan Anda"
    override val settingsLanguageAbout: String = "Bahasa, terang atau gelap"
    override val settingsSecurityAbout: String = "Kata sandi dan kode pemulihan"
    override val settingsBackupAbout: String = "Salinan data klinik"
    override val settingsHelpAbout: String = "Kalau ada masalah"
    override fun serviceCount(count: Int): String = "$count layanan"
    override fun lockState(minutes: Int): String = "Mengunci otomatis setelah $minutes menit"
    override fun versionState(version: String): String = "Versi $version"
    override val backupFolderFailed: String = "Gagal menyimpan cadangan ke folder."
    override val backupFolderForgotten: String = "Pilih lagi folder cadangan."
    override val backupRunning: String = "Sedang menyimpan cadangan..."
    override fun serviceCountUnpriced(count: Int, unpriced: Int): String = "$count layanan, $unpriced belum ada harga"
    override val autoLockTitle: String = "Kunci otomatis"
    override val passwordAndCodeTitle: String = "Kata sandi & kode"
    override val changePasswordAbout: String = "Ganti kata sandi untuk membuka aplikasi ini."
    override val makeNewCodeAbout: String = "Kode pemulihan dipakai kalau Anda lupa kata sandi."
    override val currencyLabel: String = "Mata uang"
    override val currencyLockedReason: String = "Mata uang tidak bisa diganti karena sudah ada tagihan."
    override fun currencyTitle(to: Currency): String = "Ganti mata uang ke ${currencyName(to)}?"
    override val currencyBody: String = "Semua harga di daftar harga akan dikosongkan dan harus diisi lagi."
    override val currencyConfirm: String = "Ya, ganti"
    override val currencyKeep: String = "Jangan ganti"
    override val receiptSettingsTitle: String = "Klinik & struk"
    override val clinicNameLabel: String = "Nama klinik"
    override val clinicNameQuestion: String = "Apa nama klinik Anda?"
    override val clinicNameBody: String =
        "Nama ini tampil di aplikasi ini dan di struk. Bisa diubah nanti di Pengaturan."
    override val untitledWindow: String = "Aplikasi klinik"
    override val clinicAddressLabel: String = "Alamat"
    override val closingLabel: String = "Kalimat penutup"
    override val closingHint: String = "Dicetak paling bawah. Kosongkan jika tidak perlu."
    override val printerLabel: String = "Printer"
    override val searchingPrinters: String = "Mencari printer..."
    override val noPrinters: String =
        "Belum ada printer yang ditemukan. Nyalakan dan sambungkan printer, lalu buka lagi halaman ini."
    override val printersUnavailable: String =
        "Daftar printer tidak bisa dibuka. Buka lagi halaman ini untuk mencoba lagi."
    override fun printerNotFound(name: String): String = "$name (tidak ditemukan)"
    override val paperLabel: String = "Ukuran kertas"
    override val printReceipt: String = "Cetak struk"
    override val printSample: String = "Cetak contoh"
    override val sendingToPrinter: String = "Sedang mengirim ke printer..."
    override val sendingAnotherReceipt: String = "Printer masih mengirim struk lain."
    override val receiptOwner: String = "Pemilik"
    override val receiptPet: String = "Hewan"
    override val receiptBillDate: String = "Tanggal tagihan"
    override fun receiptNormalPrice(price: String): String = "Harga normal $price/layanan"
    override val receiptTotal: String = "TOTAL"
    override val receiptPaid: String = "LUNAS"
    override val receiptThanks: String = "Terima kasih"
    override val receiptSample: String = "CONTOH"

    override val passwordLabel: String = "Kata sandi"
    override val currentPasswordLabel: String = "Kata sandi sekarang"
    override val newPasswordLabel: String = "Kata sandi baru"
    override val passwordAgainLabel: String = "Ketik sekali lagi"
    override val showPassword: String = "Tampilkan kata sandi"
    override val hidePassword: String = "Sembunyikan kata sandi"
    override val setupBackup: String = "Cadangan"
    override val makePasswordTitle: String = "Buat kata sandi"
    override val makePasswordBody: String =
        "Satu kata sandi untuk seluruh klinik. Aplikasi ini memintanya setiap kali dibuka."
    override val passwordRule: String = "Minimal 6 huruf, angka, atau tanda. Huruf besar dan kecil dibedakan."
    override val unlock: String = "Buka"
    override val forgotPassword: String = "Lupa kata sandi?"
    override fun waitSeconds(seconds: Int): String = "Sudah beberapa kali salah. Tunggu $seconds detik, lalu coba lagi."
    override val forgottenBody: String =
        "Ketik kode pemulihan yang dulu dicetak atau ditulis. Huruf kecil boleh, dan tanda hubung tidak perlu diketik."
    override val newPasswordTitle: String = "Buat kata sandi baru"
    override val recoveryCode: String = "Kode pemulihan"
    override val saveCodeTitle: String = "Simpan kode pemulihan"
    override val saveCodeBody: String =
        "Dengan kode ini Anda tetap bisa masuk kalau lupa kata sandi. Cetak atau tulis di kertas, " +
            "lalu simpan di tempat aman. Kode ini tidak bisa dilihat lagi nanti. Kalau ada kode lama, itu tidak berlaku lagi."
    override val makingCode: String = "Menyiapkan kode..."
    override val tryAgain: String = "Coba lagi"
    override val continueHint: String =
        "Anda juga bisa lanjut dulu. Aplikasi ini akan menampilkan kode baru saat dibuka lagi."
    override val continueForNow: String = "Lanjutkan dulu"
    override val nameContinueHint: String =
        "Atau tekan \"$continueForNow\". Nama klinik akan ditanyakan lagi saat aplikasi ini dibuka berikutnya."
    override val print: String = "Cetak"
    override val codeSaved: String = "Sudah saya simpan"
    override val codeSent: String = "Kode dikirim ke printer. Periksa kertasnya dulu sebelum lanjut."
    override val codePrintFailed: String =
        "Kode tidak bisa dikirim ke printer. Tekan \"$print\" untuk memilih printer lain, atau tulis kodenya di kertas."
    override val codeNoPrinters: String =
        "Belum ada printer yang ditemukan. Nyalakan printer lalu tekan \"$print\" lagi, atau tulis kodenya di kertas."
    override val codePaperUse: String = "Pakai kode ini kalau lupa kata sandi aplikasi klinik."
    override val codePaperKeep: String = "Simpan di tempat aman, jangan di dekat komputer."
    override val lockNow: String = "Kunci"
    override val securityTitle: String = "Keamanan"
    override val lockAfterLabel: String = "Kunci sendiri kalau tidak dipakai selama:"
    override fun minutes(count: Int): String = "$count menit"

    override fun pomeranianWaiting(name: String, minutes: Long?): String {
        if (minutes == null) return "$name sedang menunggu."
        val hours = minutes / 60
        val rest = (minutes % 60).toInt()
        val long = listOfNotNull("$hours jam".takeIf { hours > 0 }, minutes(rest).takeIf { rest > 0 })
        return "$name sudah menunggu ${long.joinToString(" ")}."
    }

    override val pomeranianAllDone: String = "Semua selesai hari ini."
    override fun pomeranianPay(methodChosen: Boolean): String =
        if (methodChosen) {
            "Kalau uangnya sudah diterima, tekan \"$paid\"."
        } else {
            "Pilih cara bayar, lalu tekan \"$paid\"."
        }

    override fun allergyAlert(allergy: String): String = "alergi $allergy"
    override fun conditionAlert(condition: String): String = "punya penyakit $condition"
    override fun pomeranianAlerts(name: String, count: Int): String = "Ada $count peringatan untuk $name."
    override fun pomeranianUnpaid(count: Int): String = "$count tagihan belum dibayar."
    override val changePassword: String = "Ganti kata sandi"
    override val changePasswordBody: String = "Kode pemulihan yang sekarang tetap berlaku."
    override val passwordChanged: String = "Kata sandi sudah diganti."
    override val makeNewCode: String = "Buat kode baru"
    override val makeNewCodeBody: String =
        "Setelah kode pemulihan baru dibuat, kode yang lama tidak berlaku lagi."

    override val backupTitle: String = "Cadangan data"
    override val backupExplained: String =
        "Aplikasi ini menyalin data klinik sendiri setiap hari, dan saat ditutup kalau ada yang berubah."
    override val backupOnPc: String = "Di PC ini"
    override val backupInFolder: String = "Disimpan di folder"
    override val backupSecondPlace: String = "Tempat kedua"
    override val backupNoPlace: String =
        "Belum dipilih. Kalau PC ini rusak atau hilang, data klinik ikut hilang."
    override val placeForgotten: String =
        "Aplikasi ini tidak bisa membaca tempat kedua yang dulu dipilih. Pilih lagi foldernya."
    override fun lastBackup(time: String): String = "Terakhir: $time"
    override val noBackupYet: String = "Belum ada cadangan"
    override val copiedToday: String = "hari ini"
    override val copiedYesterday: String = "kemarin"
    override val timeMark: Char = '.'
    override val backupNow: String = "Cadangkan sekarang"
    override val backupPcFailed: String =
        "Cadangan terakhir di PC ini gagal. Disk mungkin penuh atau rusak. Kosongkan sedikit ruang, lalu tekan " +
            "\"$backupNow\". Jika masih gagal, minta bantuan."
    override val backupPlaceFailed: String =
        "Cadangan terakhir ke folder ini gagal. Pastikan USB terpasang atau foldernya masih ada dan belum penuh, " +
            "lalu tekan \"$backupNow\"."
    override val changePlace: String = "Ganti tempat"
    override val savingBackup: String = "Menyimpan cadangan..."
    override val tryingPlace: String = "Mencoba menyimpan cadangan di folder itu..."
    override val backupFinished: String = "Cadangan selesai."
    override val backupNotScrambled: String =
        "Cadangan tidak dikunci dengan kata sandi. Siapa pun yang memegang USB atau akun Google Drive atau " +
            "OneDrive-nya bisa membaca data klinik."
    override val backupCloud: String =
        "Kalau memakai folder Google Drive atau OneDrive, programnya harus menyala di PC ini. " +
            "Aplikasi ini tidak bisa melihat apakah cadangan sudah terkirim ke internet."
    override val choosePlaceTitle: String = "Pilih tempat kedua untuk cadangan"
    override val choosePlaceBody: String =
        "Aplikasi ini menyalin data klinik di PC ini setiap hari. Pilih satu tempat lagi, misalnya USB atau folder " +
            "Google Drive atau OneDrive, supaya data tetap ada kalau PC ini rusak atau hilang."
    override val choosePlace: String = "Pilih folder"
    override val choosePlaceLater: String = "Nanti saja"
    override val placeKept: String = "Tempat yang lama tetap dipakai."
    override val placeQuestion: String = "Pakai folder ini?"
    override val placeSameDrive: String =
        "Folder ini ada di disk yang sama dengan data klinik. Kalau PC ini rusak atau hilang, cadangannya ikut " +
            "hilang. Lebih aman pakai USB atau folder Google Drive atau OneDrive."
    override val placeOtherClinic: String =
        "Folder ini sudah berisi cadangan data klinik lain. Cadangan itu tidak akan diubah atau dihapus."
    override val usePlace: String = "Ya, pakai"
    override val dropPlace: String = "Jangan pakai"
    override fun backupNotice(notice: BackupNotice): String = when (notice) {
        BackupNotice.DATA_DAMAGED -> "File data klinik rusak."
        BackupNotice.PC_FAILED -> "Cadangan di PC ini gagal."
        BackupNotice.PLACE_OVERDUE -> "Tempat kedua: tidak ada cadangan 7 hari terakhir."
    }
    override val seeBackup: String = "Lihat cadangan"
    override val closesByItself: String = "Aplikasi ini akan tertutup sendiri."

    override val restoreTitle: String = "Pulihkan data"
    override val restoreFromBackup: String = "Pulihkan dari cadangan"
    override val restoreExplained: String = "Pilih cadangan dari hari yang datanya ingin dikembalikan."
    override val restoreThis: String = "Pulihkan"
    override fun copyContents(owners: Int, pets: Int): String = "$owners pemilik, $pets hewan"
    override val copyOnPc: String = "PC"
    override val copyInFolder: String = "Folder"
    override val searchingCopies: String = "Mencari cadangan..."
    override val searchingMoreCopies: String = "Masih mencari cadangan lain... Yang di atas sudah bisa dipilih."
    override val noCopiesHere: String = "Tidak ada cadangan di sini."
    override val pickBackupFolder: String = "Pilih folder cadangan"
    override val pickOtherFile: String = "Pilih file lain"
    override fun noCopiesNext(canPickFolder: Boolean): String =
        if (canPickFolder) {
            "Kalau cadangannya di USB, pasang USB itu, lalu tekan \"$pickBackupFolder\". Kalau di Google Drive atau " +
                "OneDrive, pilih foldernya di PC ini."
        } else {
            "Kalau cadangannya di USB, pasang USB itu, lalu tekan \"$pickOtherFile\"."
        }
    override val restorePasswordTitle: String = "Ketik kata sandi dulu"
    override val restorePasswordBody: String = "Memulihkan data mengganti semua data klinik di aplikasi."
    override val restoreQuestion: String = "Pulihkan data?"
    override fun restoreBody(day: String, oldData: OldData): String = "Data akan kembali seperti $day. " + when (oldData) {
        OldData.SAVED_AS_COPY ->
            "Yang dicatat setelah itu tidak ada lagi di aplikasi, tetapi disimpan sebagai cadangan."
        OldData.FILE_KEPT -> "Yang dicatat setelah itu tidak ada lagi di aplikasi. File data yang lama tetap disimpan."
        OldData.NOTHING_THERE -> restoreThenNewPassword
    }
    override val restoreUsesOldPassword: String = "Untuk masuk, pakai kata sandi dari hari cadangan itu dibuat."
    override val restoreThenNewPassword: String = "Setelah itu Anda membuat kata sandi baru."
    override val restoreConfirm: String = "Ya, pulihkan"
    override val restoreDismiss: String = "Jangan"
    override val restoring: String = "Memulihkan data..."
    override val restoringNote: String = "Jangan matikan PC ini. Ini bisa memakan beberapa menit."
    override val restoringLong: String =
        "Kalau terlalu lama, tutup saja jendela ini, lalu buka lagi aplikasi ini. Tidak ada data yang hilang."
    override val closingSoon: String = "Aplikasi ini sedang ditutup. Tunggu paling lama 30 detik."
    override val openingData: String = "Membuka data..."
    override fun restoredTo(day: String): String = "Data sudah dipulihkan, seperti $day."
    override val restoreOffer: String = "Pindah dari PC lain? Data klinik bisa dikembalikan dari cadangan."
    override val dataMissingTitle: String = "Data klinik sepertinya hilang"
    override val dataMissingBody: String =
        "Aplikasi ini kosong, tetapi di PC ini ada cadangan data klinik. Pulihkan dulu cadangannya, supaya Anda " +
            "tidak mulai dari awal."
    override val startEmpty: String = "Mulai dari awal"
    override val placeRestoreHint: String =
        "Klinik di aplikasi ini masih kosong. Kalau cadangan di folder ini milik klinik Anda, pulihkan saja."
    override val restoreFromPlace: String = "Pulihkan dari folder ini"
    override val dataDamagedTitle: String = "File data klinik rusak"
    override val dataDamagedBody: String =
        "Data masih bisa dibuka, tetapi mungkin ada yang hilang atau salah, dan tidak bisa dicadangkan lagi. " +
            "Sebaiknya pulihkan data dari cadangan sekarang."

    override val helpTitle: String = "Bantuan"
    override fun helpVersion(version: String): String = "Darcy Vet, versi $version"
    override val helpExplained: String =
        "Kalau ada yang tidak beres, simpan laporan masalah, lalu kirim filenya ke orang yang membantu Anda. Isinya " +
            "catatan kesalahan aplikasi, tanpa nama pemilik, hewan, atau catatan medis."
    override val saveReport: String = "Simpan laporan masalah"
    override val savingReport: String = "Menyimpan laporan..."
    override val reportSaved: String = "Laporan sudah disimpan di Desktop. Kirim file ini ke orang yang membantu Anda:"
    override val reportFailed: String =
        "Laporan tidak bisa disimpan di Desktop. Disk mungkin penuh. Coba lagi, atau minta bantuan."
    override val openFolder: String = "Buka folder"
    override val openFolderFailed: String = "Foldernya tidak bisa dibuka. Cari file itu di Desktop."
    override val crashTitle: String = "Terjadi kesalahan"
    override val crashBody: String =
        "Aplikasi ini harus ditutup. Data yang sudah disimpan aman, tetapi yang sedang diketik mungkin hilang. Simpan " +
            "laporan masalah, tutup jendela ini, lalu buka lagi aplikasi ini."

    override val addService: String = "Tambah layanan"
    override val addServiceTitle: String = "Tambah layanan"
    override val editServiceTitle: String = "Ubah layanan"
    override val editService: String = "Ubah"
    override val serviceNameLabel: String = "Nama layanan"
    override fun priceLabel(currency: Currency): String = when (currency) {
        Currency.IDR -> "Harga (Rp)"
        Currency.USD -> "Harga (USD)"
    }
    override fun priceReadAs(price: String): String = "Terbaca: $price"
    override val priceUnset: String = "Harga belum diisi"
    override val serviceHidden: String = "Tersembunyi"
    override val hideService: String = "Sembunyikan layanan"
    override val hideServiceNote: String = "Layanan tersembunyi tidak muncul di tagihan baru. Bisa ditampilkan lagi kapan saja."
    override val showService: String = "Tampilkan lagi"
    override val showHiddenServices: String = "Tampilkan layanan tersembunyi"
    override val hideHiddenServices: String = "Tutup layanan tersembunyi"
    override val noServices: String = "Belum ada layanan yang tampil. Tekan \"Tambah layanan\" untuk menambah."

    override val reportNothingToday: String = "Belum ada uang diterima hari ini."
    override val reportLoading: String = "Sedang menghitung..."
    override val reportToday: String = "Hari ini"
    override val reportAllTime: String = "Sejak awal"
    override val reportVisitsToday: String = "Kunjungan hari ini"
    override val reportDoneToday: String = "Kunjungan selesai hari ini"
    override val reportReceivedToday: String = "Uang diterima hari ini"
    override val reportOwners: String = "Pemilik"
    override val reportPets: String = "Hewan"
    override val reportVisits: String = "Semua kunjungan"
    override val reportVisitsDone: String = "Kunjungan selesai"
    override val reportVisitsCancelled: String = "Kunjungan batal"
    override val reportBillsUnpaid: String = "Tagihan belum dibayar"
    override val reportBillsPaid: String = "Tagihan lunas"
    override val reportBillsVoided: String = "Tagihan dibatalkan"
    override val reportMoneyReceived: String = "Uang diterima"
    override val startupFailedTitle: String = "Data tidak dapat diperbarui"
    override val startupDataUnchanged: String = "Data asli Anda tidak berubah."
    override val startupCopyAt: String = "Salinan data ada di:"
    override val startupWhatToDo: String = "Tekan \"$tryAgain\". Jika masih gagal, minta bantuan."
    override val startupCannotOpen: String = "Aplikasi tidak bisa dibuka"
    override val startupAlreadyOpenTitle: String = "Aplikasi ini sudah terbuka"
    override val startupAlreadyOpen: String = "Pakai jendela yang sudah terbuka. Jendela ini boleh ditutup."
    override val startupNewerTitle: String = "Perbarui aplikasi ini dulu"
    override val startupNewerData: String = "Data ini dari versi aplikasi yang lebih baru. Data tidak diubah."
    override val startupNewerWhatToDo: String = "Pasang versi terbaru aplikasi ini, lalu buka lagi. Jika bingung, minta bantuan."
    override val startupDamagedTitle: String = "Data rusak dan tidak bisa dibuka"
    override val startupDamagedData: String = "File data tidak dihapus."
    override val startupDamagedWhatToDo: String = "Pilih cadangan di bawah. Jangan hapus file apa pun. Jika bingung, minta bantuan."

    override val birthDate: String = "Tanggal lahir"
    override val dayLabel: String = "Tanggal"
    override val monthLabel: String = "Bulan"
    override val yearLabel: String = "Tahun"
    override val chooseMonth: String = "Pilih bulan"
    override val calendar: String = "Kalender"
    override val clearChoice: String = "Kosongkan"
    override val previousMonth: String = "Bulan sebelumnya"
    override val nextMonth: String = "Bulan berikutnya"

    override val monthNames: List<String> = listOf(
        "Januari", "Februari", "Maret", "April", "Mei", "Juni",
        "Juli", "Agustus", "September", "Oktober", "November", "Desember"
    )

    override val dayNames: List<String> = listOf("Senin", "Selasa", "Rabu", "Kamis", "Jumat", "Sabtu", "Minggu")
}
