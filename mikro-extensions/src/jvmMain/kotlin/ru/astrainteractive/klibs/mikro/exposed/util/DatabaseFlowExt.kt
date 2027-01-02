package ru.astrainteractive.klibs.mikro.exposed.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retry
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.sync.Mutex
import org.jetbrains.exposed.v1.core.DatabaseConfig
import org.jetbrains.exposed.v1.jdbc.Database
import ru.astrainteractive.klibs.mikro.core.coroutines.BackOff
import ru.astrainteractive.klibs.mikro.core.coroutines.CappedBackOff
import ru.astrainteractive.klibs.mikro.exposed.model.DatabaseConfiguration
import java.sql.Connection
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Connects to each distinct [DatabaseConfiguration], retries failures with [backOff], and shares
 * the latest active [Database] with a replay of 1 inside [scope].
 *
 * Keep the upstream flow active (for example, a `StateFlow`) for the lifetime of the connection:
 * completing the upstream unregisters all databases opened by [connectAsFlow].
 * [onConnected] runs before the new [Database] is published to subscribers; run setup queries
 * directly against the passed [Database] without acquiring [mutex] to avoid deadlocking callers
 * awaiting the first emission.
 *
 * @param mutex lock held around caller transactions so superseded databases are unregistered only
 * after in-flight transactions finish
 * @param databaseConfig per-connection Exposed config; defaults to serializable isolation without
 * mutating global [org.jetbrains.exposed.v1.jdbc.transactions.TransactionManager] defaults
 */
fun Flow<DatabaseConfiguration>.openSharedDatabase(
    scope: CoroutineScope,
    mutex: Mutex,
    databaseConfig: DatabaseConfig = DatabaseConfig {
        defaultIsolationLevel = Connection.TRANSACTION_SERIALIZABLE
        defaultMinRetryDelay = 5.seconds.inWholeMilliseconds
        defaultMaxRetryDelay = 30.seconds.inWholeMilliseconds
    },
    backOff: BackOff = CappedBackOff(
        initialInterval = 5.seconds,
        maxInterval = 1.minutes
    ),
    onError: suspend (Throwable) -> Unit = {},
    onConnected: suspend (Database) -> Unit = {}
): SharedFlow<Database> {
    return connectAsFlow(mutex = mutex, databaseConfig = databaseConfig)
        .onEach { database ->
            onConnected(database)
            backOff.reset()
        }
        .retry { t ->
            onError(t)
            delay(backOff.nextDelay())
            true
        }
        .shareIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            replay = 1
        )
}
