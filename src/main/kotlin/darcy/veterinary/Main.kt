package darcy.veterinary

import darcy.veterinary.application.CliRuntimeFactory
import darcy.veterinary.infrastructure.database.DatabaseConfig

fun main() {
    CliRuntimeFactory.sqlite(DatabaseConfig.fromSystemProperties()).consoleUI.start()
}
