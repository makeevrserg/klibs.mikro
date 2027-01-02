package ru.astrainteractive.klibs.mikro.exposed.migration

import org.jetbrains.exposed.v1.jdbc.Database

/**
 * Single schema or data migration step advancing a database from [fromVersion] to [toVersion].
 */
interface DatabaseMigration {
    val fromVersion: Int
    val toVersion: Int

    /**
     * Applies this migration step to [database].
     */
    suspend fun migrate(database: Database)
}
