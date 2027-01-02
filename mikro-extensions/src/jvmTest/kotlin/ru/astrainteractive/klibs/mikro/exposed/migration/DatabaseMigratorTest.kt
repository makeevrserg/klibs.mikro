package ru.astrainteractive.klibs.mikro.exposed.migration

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.runTest
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.TransactionManager
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import ru.astrainteractive.klibs.mikro.exposed.model.DatabaseConfiguration
import ru.astrainteractive.klibs.mikro.exposed.util.connect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class DatabaseMigratorTest {

    private object LegacyUsersTable : Table("LEGACY_USERS") {
        val name = varchar("name", 64)
    }

    private object VersionTable : Table(DatabaseMigrator.DEFAULT_VERSION_TABLE_NAME) {
        val version = integer("version")
    }

    private class TestMigration(
        override val fromVersion: Int,
        override val toVersion: Int,
        private val action: suspend (Database) -> Unit = {}
    ) : DatabaseMigration {
        override suspend fun migrate(database: Database) {
            action(database)
        }
    }

    private fun readStoredVersion(database: Database): Int {
        return transaction(db = database) {
            VersionTable.selectAll().single()[VersionTable.version]
        }
    }

    @Test
    fun GIVEN_fresh_database_WHEN_migrate_called_THEN_stamps_latest_version_with_zero_applied(): TestResult {
        return runTest {
            val database = DatabaseConfiguration.H2(path = "mem:migrator-fresh;DB_CLOSE_DELAY=-1").connect()
            val executed = mutableListOf<String>()

            try {
                val migrator = DatabaseMigrator(
                    database = database,
                    migrations = listOf(
                        TestMigration(0, 1) { _ -> executed += "0->1" },
                        TestMigration(1, 2) { _ -> executed += "1->2" }
                    ),
                    latestVersion = 2
                )

                val report = migrator.migrate().getOrThrow()

                val expected = DatabaseMigrationReport(
                    initialVersion = 2,
                    finalVersion = 2,
                    appliedMigrations = 0
                )
                assertEquals(expected, report)
                assertEquals(emptyList(), executed)
                assertEquals(2, readStoredVersion(database))
            } finally {
                TransactionManager.closeAndUnregister(database)
            }
        }
    }

    @Test
    fun GIVEN_legacy_database_with_existing_table_WHEN_migrate_called_THEN_applies_all_steps_in_order(): TestResult {
        return runTest {
            val database = DatabaseConfiguration.H2(path = "mem:migrator-legacy;DB_CLOSE_DELAY=-1").connect()
            val executed = mutableListOf<String>()

            try {
                transaction(db = database) {
                    SchemaUtils.create(LegacyUsersTable)
                }

                val migrator = DatabaseMigrator(
                    database = database,
                    migrations = listOf(
                        TestMigration(0, 1) { _ -> executed += "0->1" },
                        TestMigration(1, 2) { _ -> executed += "1->2" }
                    ),
                    latestVersion = 2
                )

                val report = migrator.migrate().getOrThrow()

                val expected = DatabaseMigrationReport(
                    initialVersion = 0,
                    finalVersion = 2,
                    appliedMigrations = 2
                )
                assertEquals(expected, report)
                assertEquals(listOf("0->1", "1->2"), executed)
                assertEquals(2, readStoredVersion(database))
            } finally {
                TransactionManager.closeAndUnregister(database)
            }
        }
    }

    @Test
    fun GIVEN_up_to_date_database_WHEN_migrate_called_THEN_applies_zero_migrations(): TestResult {
        return runTest {
            val database = DatabaseConfiguration.H2(path = "mem:migrator-up-to-date;DB_CLOSE_DELAY=-1").connect()
            val executed = mutableListOf<String>()

            try {
                transaction(db = database) {
                    SchemaUtils.create(VersionTable)
                    VersionTable.insert { row -> row[version] = 2 }
                }

                val migrator = DatabaseMigrator(
                    database = database,
                    migrations = listOf(
                        TestMigration(0, 1) { _ -> executed += "0->1" },
                        TestMigration(1, 2) { _ -> executed += "1->2" }
                    ),
                    latestVersion = 2
                )

                val report = migrator.migrate().getOrThrow()

                val expected = DatabaseMigrationReport(
                    initialVersion = 2,
                    finalVersion = 2,
                    appliedMigrations = 0
                )
                assertEquals(expected, report)
                assertEquals(emptyList(), executed)
                assertEquals(2, readStoredVersion(database))
            } finally {
                TransactionManager.closeAndUnregister(database)
            }
        }
    }

    @Test
    fun GIVEN_database_at_higher_version_WHEN_migrate_called_THEN_returns_version_downgrade(): TestResult {
        return runTest {
            val database = DatabaseConfiguration.H2(path = "mem:migrator-downgrade;DB_CLOSE_DELAY=-1").connect()

            try {
                transaction(db = database) {
                    SchemaUtils.create(VersionTable)
                    VersionTable.insert { row -> row[version] = 5 }
                }

                val migrator = DatabaseMigrator(
                    database = database,
                    migrations = emptyList(),
                    latestVersion = 3
                )

                val failure = migrator.migrate().exceptionOrNull()
                val downgrade = assertIs<DatabaseMigrationException.VersionDowngrade>(failure)
                assertEquals(5, downgrade.currentVersion)
                assertEquals(3, downgrade.targetVersion)
                assertEquals(5, readStoredVersion(database))
            } finally {
                TransactionManager.closeAndUnregister(database)
            }
        }
    }

    @Test
    fun GIVEN_missing_migration_step_WHEN_migrate_called_THEN_returns_missing_step_and_keeps_progress(): TestResult {
        return runTest {
            val database = DatabaseConfiguration.H2(path = "mem:migrator-missing;DB_CLOSE_DELAY=-1").connect()

            try {
                transaction(db = database) {
                    SchemaUtils.create(VersionTable)
                    VersionTable.insert { row -> row[version] = 0 }
                }

                val migrator = DatabaseMigrator(
                    database = database,
                    migrations = listOf(TestMigration(0, 1)),
                    latestVersion = 2
                )

                val failure = migrator.migrate().exceptionOrNull()
                val missing = assertIs<DatabaseMigrationException.MissingMigrationStep>(failure)
                assertEquals(1, missing.currentVersion)
                assertEquals(2, missing.targetVersion)
                assertEquals(1, readStoredVersion(database))
            } finally {
                TransactionManager.closeAndUnregister(database)
            }
        }
    }

    @Test
    fun GIVEN_invalid_migration_step_WHEN_migrate_called_THEN_returns_invalid_step_failure(): TestResult {
        return runTest {
            val database = DatabaseConfiguration.H2(path = "mem:migrator-invalid;DB_CLOSE_DELAY=-1").connect()

            try {
                val migrator = DatabaseMigrator(
                    database = database,
                    migrations = listOf(TestMigration(2, 2)),
                    latestVersion = 3
                )

                val failure = migrator.migrate().exceptionOrNull()
                val invalid = assertIs<DatabaseMigrationException.InvalidMigrationStep>(failure)
                assertEquals(2, invalid.fromVersion)
                assertEquals(2, invalid.toVersion)
            } finally {
                TransactionManager.closeAndUnregister(database)
            }
        }
    }

    @Test
    fun GIVEN_conflicting_migration_targets_WHEN_migrate_called_THEN_returns_invalid_step_failure(): TestResult {
        return runTest {
            val database = DatabaseConfiguration.H2(path = "mem:migrator-conflict;DB_CLOSE_DELAY=-1").connect()

            try {
                val migrator = DatabaseMigrator(
                    database = database,
                    migrations = listOf(
                        TestMigration(0, 1),
                        TestMigration(0, 2)
                    ),
                    latestVersion = 2
                )

                val failure = migrator.migrate().exceptionOrNull()
                val invalid = assertIs<DatabaseMigrationException.InvalidMigrationStep>(failure)
                assertEquals(0, invalid.fromVersion)
                assertEquals(2, invalid.toVersion)
            } finally {
                TransactionManager.closeAndUnregister(database)
            }
        }
    }

    @Test
    fun GIVEN_failing_migration_WHEN_migrate_called_THEN_returns_failure_without_advancing_version(): TestResult {
        return runTest {
            val database = DatabaseConfiguration.H2(path = "mem:migrator-failing;DB_CLOSE_DELAY=-1").connect()

            try {
                transaction(db = database) {
                    SchemaUtils.create(VersionTable)
                    VersionTable.insert { row -> row[version] = 0 }
                }

                val migrator = DatabaseMigrator(
                    database = database,
                    migrations = listOf(
                        TestMigration(0, 1),
                        TestMigration(1, 2) { _ -> error("migration exploded") }
                    ),
                    latestVersion = 2
                )

                val failure = migrator.migrate().exceptionOrNull()
                assertIs<IllegalStateException>(failure)
                assertEquals(1, readStoredVersion(database))
            } finally {
                TransactionManager.closeAndUnregister(database)
            }
        }
    }

    @Test
    fun GIVEN_cancelled_migration_WHEN_migrate_called_THEN_rethrows_cancellation(): TestResult {
        return runTest {
            val database = DatabaseConfiguration.H2(path = "mem:migrator-cancel;DB_CLOSE_DELAY=-1").connect()

            try {
                transaction(db = database) {
                    SchemaUtils.create(VersionTable)
                    VersionTable.insert { row -> row[version] = 0 }
                }

                val migrator = DatabaseMigrator(
                    database = database,
                    migrations = listOf(
                        TestMigration(0, 1) { _ -> throw CancellationException("cancelled migration") }
                    ),
                    latestVersion = 1
                )

                assertFailsWith<CancellationException> {
                    migrator.migrate()
                }
                assertEquals(0, readStoredVersion(database))
            } finally {
                TransactionManager.closeAndUnregister(database)
            }
        }
    }
}
