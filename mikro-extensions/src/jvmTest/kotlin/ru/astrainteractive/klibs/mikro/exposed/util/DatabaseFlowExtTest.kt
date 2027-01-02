package ru.astrainteractive.klibs.mikro.exposed.util

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.runTest
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.TransactionManager
import ru.astrainteractive.klibs.mikro.core.coroutines.BackOff
import ru.astrainteractive.klibs.mikro.core.coroutines.awaitForCompletion
import ru.astrainteractive.klibs.mikro.exposed.model.DatabaseConfiguration
import java.sql.Connection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class DatabaseFlowExtTest {

    private class RecordingBackOff(private val stepDelay: Duration) : BackOff {
        var nextDelayCalls: Int = 0
            private set
        var resetCalls: Int = 0
            private set

        override fun nextDelay(): Duration {
            nextDelayCalls += 1
            return stepDelay
        }

        override fun reset() {
            resetCalls += 1
        }
    }

    @Test
    fun GIVEN_valid_configuration_WHEN_openSharedDatabase_called_THEN_connects_and_resets_backoff(): TestResult {
        return runTest {
            val childScope = coroutineContext.job
                .let(::SupervisorJob)
                .let(coroutineContext::plus)
                .let(::CoroutineScope)
            val mutex = Mutex()
            val backOff = RecordingBackOff(stepDelay = 10.milliseconds)
            val connected = mutableListOf<Database>()
            val config = DatabaseConfiguration.H2(path = "mem:open-shared-basic;DB_CLOSE_DELAY=-1")

            try {
                val sharedFlow = MutableStateFlow<DatabaseConfiguration>(config).openSharedDatabase(
                    scope = childScope,
                    mutex = mutex,
                    backOff = backOff,
                    onConnected = { database -> connected += database }
                )

                val database = sharedFlow.first()

                assertEquals(listOf(database), connected)
                assertEquals(1, backOff.resetCalls)
                assertEquals(0, backOff.nextDelayCalls)
                assertEquals(Connection.TRANSACTION_SERIALIZABLE, database.config.defaultIsolationLevel)
                assertEquals(database, TransactionManager.managerFor(database).db)
            } finally {
                childScope.cancel()
                childScope.coroutineContext.job.join()
            }
        }
    }

    @Test
    fun GIVEN_transient_error_WHEN_openSharedDatabase_retries_THEN_recovers_and_resets_backoff(): TestResult {
        return runTest {
            val childScope = coroutineContext.job
                .let(::SupervisorJob)
                .let(coroutineContext::plus)
                .let(::CoroutineScope)
            val mutex = Mutex()
            val backOff = RecordingBackOff(stepDelay = 10.milliseconds)
            val recordedErrors = mutableListOf<Throwable>()
            val config = DatabaseConfiguration.H2(path = "mem:open-shared-retry;DB_CLOSE_DELAY=-1")
            var attempts = 0

            try {
                val sharedFlow = MutableStateFlow<DatabaseConfiguration>(config).openSharedDatabase(
                    scope = childScope,
                    mutex = mutex,
                    backOff = backOff,
                    onError = { t -> recordedErrors += t },
                    onConnected = { _ ->
                        attempts += 1
                        if (attempts < 3) throw IllegalStateException("Transient failure #$attempts")
                    }
                )

                val database = sharedFlow.first()

                assertEquals(3, attempts)
                assertEquals(2, recordedErrors.size)
                assertEquals(2, backOff.nextDelayCalls)
                assertEquals(1, backOff.resetCalls)
                assertEquals(database, TransactionManager.managerFor(database).db)
            } finally {
                childScope.cancel()
                childScope.coroutineContext.job.join()
            }
        }
    }

    @Test
    fun GIVEN_held_mutex_WHEN_config_reloads_THEN_previous_db_waits_for_mutex_before_unregister(): TestResult {
        return runTest {
            val childScope = coroutineContext.job
                .let(::SupervisorJob)
                .let(coroutineContext::plus)
                .let(::CoroutineScope)
            val mutex = Mutex()
            val config1 = DatabaseConfiguration.H2(path = "mem:open-shared-reload-1;DB_CLOSE_DELAY=-1")
            val config2 = DatabaseConfiguration.H2(path = "mem:open-shared-reload-2;DB_CLOSE_DELAY=-1")
            val configFlow = MutableStateFlow<DatabaseConfiguration>(config1)
            val secondConnected = CompletableDeferred<Database>()

            try {
                val sharedFlow = configFlow.openSharedDatabase(
                    scope = childScope,
                    mutex = mutex,
                    onConnected = { database ->
                        if (configFlow.value == config2 && !secondConnected.isCompleted) {
                            secondConnected.complete(database)
                        }
                    }
                )

                val firstDatabase = sharedFlow.first()
                var secondDatabase: Database? = null

                mutex.withLock {
                    configFlow.value = config2
                    secondDatabase = secondConnected.await()
                    assertEquals(firstDatabase, TransactionManager.managerFor(firstDatabase).db)
                }

                awaitForCompletion(delay = Duration.ZERO) {
                    runCatching { TransactionManager.managerFor(firstDatabase) }.isFailure
                }

                assertFailsWith<IllegalStateException> { TransactionManager.managerFor(firstDatabase) }
                val latest = requireNotNull(secondDatabase)
                assertEquals(latest, sharedFlow.first())
                assertEquals(latest, TransactionManager.managerFor(latest).db)
            } finally {
                childScope.cancel()
                childScope.coroutineContext.job.join()
            }
        }
    }

    @Test
    fun GIVEN_concurrent_transactions_WHEN_configuration_reloads_THEN_all_transactions_succeed(): TestResult {
        return runTest {
            val childScope = coroutineContext.job
                .let(::SupervisorJob)
                .let(coroutineContext::plus)
                .let(::CoroutineScope)
            val mutex = Mutex()
            val config1 = DatabaseConfiguration.H2(path = "mem:open-shared-concurrent-1;DB_CLOSE_DELAY=-1")
            val config2 = DatabaseConfiguration.H2(path = "mem:open-shared-concurrent-2;DB_CLOSE_DELAY=-1")
            val configFlow = MutableStateFlow<DatabaseConfiguration>(config1)

            try {
                val sharedFlow = configFlow.openSharedDatabase(
                    scope = childScope,
                    mutex = mutex
                )
                sharedFlow.first()

                val jobs = (1..20).map { index ->
                    async(Dispatchers.IO) {
                        if (index == 10) {
                            configFlow.value = config2
                        }
                        sharedFlow.transactionResult(mutex = mutex, dispatcher = Dispatchers.IO) {
                            exec("SELECT 1") { rs ->
                                rs.next()
                                rs.getInt(1)
                            }
                        }
                    }
                }

                val results = jobs.awaitAll()
                assertTrue(results.all { result -> result.getOrNull() == 1 })
            } finally {
                childScope.cancel()
                childScope.coroutineContext.job.join()
            }
        }
    }
}
