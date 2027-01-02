package ru.astrainteractive.klibs.mikro.exposed.util

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import ru.astrainteractive.klibs.mikro.core.coroutines.propagateCancellationException

/**
 * Executes an Exposed transaction on this [Database] under [mutex] on [dispatcher], capturing
 * failures in [Result] while rethrowing coroutine cancellation.
 */
suspend fun <T> Database.transactionResult(
    mutex: Mutex,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    block: JdbcTransaction.() -> T
): Result<T> {
    return withContext(dispatcher) {
        mutex.withLock {
            runCatching { transaction(db = this@transactionResult, statement = block) }
                .propagateCancellationException()
        }
    }
}

/**
 * Awaits the active [Database] from this flow and executes an Exposed transaction on it under a
 * single [mutex] lock on [dispatcher], preventing hot-reload unregistration between reading the
 * database and completing [block].
 */
suspend fun <T> Flow<Database>.transactionResult(
    mutex: Mutex,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    block: JdbcTransaction.() -> T
): Result<T> {
    return withContext(dispatcher) {
        mutex.withLock {
            runCatching {
                val database = first()
                transaction(db = database, statement = block)
            }.propagateCancellationException()
        }
    }
}
