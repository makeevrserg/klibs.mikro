package ru.astrainteractive.klibs.mikro.exposed.migration

/**
 * Domain errors returned inside [Result.failure] by [DatabaseMigrator.migrate].
 */
sealed class DatabaseMigrationException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause) {
    class VersionDowngrade(
        val currentVersion: Int,
        val targetVersion: Int
    ) : DatabaseMigrationException(
        message = "Cannot downgrade database from version $currentVersion to $targetVersion"
    )

    class MissingMigrationStep(
        val currentVersion: Int,
        val targetVersion: Int
    ) : DatabaseMigrationException(
        message = "No migration step found from version $currentVersion toward $targetVersion"
    )

    class InvalidMigrationStep(
        val fromVersion: Int,
        val toVersion: Int
    ) : DatabaseMigrationException(
        message = "Invalid migration step from version $fromVersion to $toVersion"
    )
}
