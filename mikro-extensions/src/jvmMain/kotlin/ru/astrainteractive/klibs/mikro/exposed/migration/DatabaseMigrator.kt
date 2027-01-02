package ru.astrainteractive.klibs.mikro.exposed.migration

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.exists
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import ru.astrainteractive.klibs.mikro.core.coroutines.propagateCancellationException

/**
 * Dialect-agnostic versioned schema migrator backed by a single-row version table.
 *
 * Fresh databases without existing user tables are stamped directly at [latestVersion] with zero
 * applied migrations. Legacy databases that already contain user tables without [versionTableName]
 * are stamped at [initialLegacyVersion] and migrated forward step by step to [latestVersion].
 */
class DatabaseMigrator(
    private val database: Database,
    private val migrations: List<DatabaseMigration>,
    private val latestVersion: Int,
    private val initialLegacyVersion: Int = DEFAULT_INITIAL_LEGACY_VERSION,
    versionTableName: String = DEFAULT_VERSION_TABLE_NAME
) {
    private val versionTable = object : Table(versionTableName) {
        val version = integer("version")
    }

    /**
     * Validates [migrations], initializes [versionTableName] if absent, and applies pending steps
     * iteratively until [latestVersion] is reached.
     *
     * @return failure with [DatabaseMigrationException] on invalid steps, missing steps, or version
     * downgrade, or with the underlying SQL/migration error while leaving the stored version unchanged
     */
    suspend fun migrate(): Result<DatabaseMigrationReport> {
        validateMigrations()?.let { failure -> return Result.failure(failure) }
        val initialVersion = initializeAndReadVersion().getOrElse { t -> return Result.failure(t) }
        if (initialVersion > latestVersion) {
            return Result.failure(
                DatabaseMigrationException.VersionDowngrade(
                    currentVersion = initialVersion,
                    targetVersion = latestVersion
                )
            )
        }
        return applyPendingMigrations(initialVersion)
    }

    private fun validateMigrations(): DatabaseMigrationException.InvalidMigrationStep? {
        val targetBySource = mutableMapOf<Int, Int>()
        migrations.forEach { migration ->
            if (migration.toVersion <= migration.fromVersion) {
                return DatabaseMigrationException.InvalidMigrationStep(
                    fromVersion = migration.fromVersion,
                    toVersion = migration.toVersion
                )
            }
            val existingTarget = targetBySource[migration.fromVersion]
            if (existingTarget != null && existingTarget != migration.toVersion) {
                return DatabaseMigrationException.InvalidMigrationStep(
                    fromVersion = migration.fromVersion,
                    toVersion = migration.toVersion
                )
            }
            targetBySource[migration.fromVersion] = migration.toVersion
        }
        return null
    }

    private fun initializeAndReadVersion(): Result<Int> {
        return runCatching {
            transaction(db = database) {
                if (!versionTable.exists()) {
                    val hasExistingTables = hasUserTables()
                    SchemaUtils.create(versionTable)
                    val initialVersion = if (hasExistingTables) initialLegacyVersion else latestVersion
                    versionTable.insert { statement -> statement[version] = initialVersion }
                    return@transaction initialVersion
                }
                val storedVersion = versionTable.selectAll()
                    .firstOrNull()
                    ?.get(versionTable.version)
                if (storedVersion != null) return@transaction storedVersion
                val initialVersion = if (hasUserTables()) initialLegacyVersion else latestVersion
                versionTable.insert { statement -> statement[version] = initialVersion }
                initialVersion
            }
        }.propagateCancellationException()
    }

    private fun hasUserTables(): Boolean {
        return SchemaUtils.listTables().any { tableName ->
            !tableName.substringAfterLast('.').equals(versionTable.tableName, ignoreCase = true)
        }
    }

    private suspend fun applyPendingMigrations(initialVersion: Int): Result<DatabaseMigrationReport> {
        var currentVersion = initialVersion
        var appliedCount = 0
        while (currentVersion < latestVersion) {
            val steps = migrations.filter { migration -> migration.fromVersion == currentVersion }
            if (steps.isEmpty()) {
                return Result.failure(
                    DatabaseMigrationException.MissingMigrationStep(
                        currentVersion = currentVersion,
                        targetVersion = latestVersion
                    )
                )
            }
            val nextVersion = steps.first().toVersion
            if (nextVersion > latestVersion) {
                return Result.failure(
                    DatabaseMigrationException.InvalidMigrationStep(
                        fromVersion = currentVersion,
                        toVersion = nextVersion
                    )
                )
            }
            executeStepGroup(steps, nextVersion).getOrElse { t -> return Result.failure(t) }
            currentVersion = nextVersion
            appliedCount += steps.size
        }
        return Result.success(
            DatabaseMigrationReport(
                initialVersion = initialVersion,
                finalVersion = currentVersion,
                appliedMigrations = appliedCount
            )
        )
    }

    private suspend fun executeStepGroup(
        steps: List<DatabaseMigration>,
        nextVersion: Int
    ): Result<Unit> {
        return runCatching {
            steps.forEach { migration -> migration.migrate(database) }
            transaction(db = database) {
                versionTable.update { statement -> statement[version] = nextVersion }
            }
            Unit
        }.propagateCancellationException()
    }

    companion object {
        const val DEFAULT_VERSION_TABLE_NAME: String = "DB_VERSION"
        private const val DEFAULT_INITIAL_LEGACY_VERSION: Int = 0
    }
}
