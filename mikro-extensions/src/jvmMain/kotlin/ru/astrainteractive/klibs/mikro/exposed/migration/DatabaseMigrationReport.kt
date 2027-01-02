package ru.astrainteractive.klibs.mikro.exposed.migration

/**
 * Outcome summary produced by [DatabaseMigrator.migrate].
 */
data class DatabaseMigrationReport(
    val initialVersion: Int,
    val finalVersion: Int,
    val appliedMigrations: Int
)
