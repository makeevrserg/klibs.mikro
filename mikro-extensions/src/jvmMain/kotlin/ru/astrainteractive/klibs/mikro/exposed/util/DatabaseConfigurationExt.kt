package ru.astrainteractive.klibs.mikro.exposed.util

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.exposed.v1.core.DatabaseConfig
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.TransactionManager
import ru.astrainteractive.klibs.mikro.exposed.model.DatabaseConfiguration
import kotlin.time.Duration.Companion.seconds

/**
 * Generates the JDBC URL for connecting to the database.
 *
 * @return The JDBC URL string for the database connection.
 */
fun DatabaseConfiguration.getUrl(): String {
    return when (this) {
        is DatabaseConfiguration.H2 -> "jdbc:h2:${path}$stringArgument"
        is DatabaseConfiguration.SQLite -> "jdbc:sqlite:${path}$stringArgument"
        is DatabaseConfiguration.MySql -> "jdbc:mysql://$host:$port/${name}$stringArgument"
        is DatabaseConfiguration.MariaDB -> "jdbc:mariadb://$host:$port/${name}$stringArgument"
        is DatabaseConfiguration.PostgreSQL -> "jdbc:postgresql://$host:$port/${name}$stringArgument"
    }
}

/**
 * Establishes a connection to the database using the provided configuration.
 *
 * @param databaseConfig Optional configuration for the database connection.
 * @return A [Database] object representing the established connection.
 */
fun DatabaseConfiguration.connect(
    databaseConfig: DatabaseConfig? = DatabaseConfig {
        defaultMinRetryDelay = 5.seconds.inWholeMilliseconds
        defaultMaxRetryDelay = 30.seconds.inWholeMilliseconds
    },
): Database {
    return when (this) {
        is DatabaseConfiguration.H2 -> Database.connect(
            url = getUrl(),
            driver = driver,
            databaseConfig = databaseConfig,
        )

        is DatabaseConfiguration.MySql -> Database.connect(
            url = getUrl(),
            driver = driver,
            user = user,
            password = password,
            databaseConfig = databaseConfig,
        )

        is DatabaseConfiguration.SQLite -> Database.connect(
            url = getUrl(),
            driver = driver,
            databaseConfig = databaseConfig,
        )

        is DatabaseConfiguration.MariaDB -> Database.connect(
            url = getUrl(),
            driver = driver,
            user = user,
            password = password,
            databaseConfig = databaseConfig,
        )

        is DatabaseConfiguration.PostgreSQL -> Database.connect(
            url = getUrl(),
            driver = driver,
            user = user,
            password = password,
            databaseConfig = databaseConfig,
        )
    }
}

/**
 * Establishes a connection to the database and exposes it as a [callbackFlow].
 *
 * The connection is created when the flow is collected and automatically closed
 * when the flow collection is canceled. When the collection ends, the database
 * is unregistered from the [TransactionManager].
 *
 * @param databaseConfig Optional configuration for the database connection.
 * @return A [callbackFlow] emitting the [Database] object representing the established connection.
 */
fun DatabaseConfiguration.connectAsFlow(
    databaseConfig: DatabaseConfig? = DatabaseConfig {
        defaultMinRetryDelay = 5.seconds.inWholeMilliseconds
        defaultMaxRetryDelay = 30.seconds.inWholeMilliseconds
    }
) = callbackFlow {
    val configuration = this@connectAsFlow
    val database = configuration.connect(databaseConfig)
    try {
        send(database)
        awaitClose()
    } finally {
        TransactionManager.closeAndUnregister(database)
    }
}

/**
 * Connects to a database for every new configuration, so the settings can change while queries are running.
 *
 * Equal configurations are skipped. The new [Database] is emitted first, and the previous one is unregistered
 * only after the downstream has taken the new one, so no buffering operator (`flowOn`, `buffer`) may stand
 * between this flow and `shareIn`. When the collection ends, every database is unregistered.
 *
 * @param mutex The lock the caller holds around each transaction. It is passed in so that the previous database
 * is unregistered under it, after a transaction that is already running has finished.
 * @param databaseConfig Optional configuration for the database connection.
 * @return A [Flow] emitting the [Database] of the latest configuration.
 */
fun Flow<DatabaseConfiguration>.connectAsFlow(
    mutex: Mutex,
    databaseConfig: DatabaseConfig? = DatabaseConfig {
        defaultMinRetryDelay = 5.seconds.inWholeMilliseconds
        defaultMaxRetryDelay = 30.seconds.inWholeMilliseconds
    }
): Flow<Database> = flow {
    val registered = ArrayDeque<Database>()
    try {
        distinctUntilChanged().collect { configuration ->
            val database = configuration.connect(databaseConfig)
            registered.add(database)
            emit(database)
            mutex.withLock {
                if (registered.size > 1) TransactionManager.closeAndUnregister(registered.removeFirst())
            }
        }
    } finally {
        registered.forEach(TransactionManager::closeAndUnregister)
    }
}
