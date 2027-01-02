package ru.astrainteractive.klibs.mikro.exposed.util

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.runTest
import org.jetbrains.exposed.v1.jdbc.transactions.TransactionManager
import ru.astrainteractive.klibs.mikro.exposed.model.DatabaseConfiguration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TransactionExtTest {

    @Test
    fun GIVEN_valid_database_WHEN_transactionResult_succeeds_THEN_returns_success(): TestResult {
        return runTest {
            val database = DatabaseConfiguration.H2(path = "mem:tx-result-success;DB_CLOSE_DELAY=-1").connect()
            val mutex = Mutex()

            try {
                val result = database.transactionResult(mutex = mutex, dispatcher = Dispatchers.IO) {
                    exec("SELECT 42") { rs ->
                        rs.next()
                        rs.getInt(1)
                    }
                }

                assertEquals(Result.success(42), result)
            } finally {
                TransactionManager.closeAndUnregister(database)
            }
        }
    }

    @Test
    fun GIVEN_valid_database_WHEN_transaction_throws_THEN_returns_failure_result(): TestResult {
        return runTest {
            val database = DatabaseConfiguration.H2(path = "mem:tx-result-failure;DB_CLOSE_DELAY=-1").connect()
            val mutex = Mutex()

            try {
                val result = database.transactionResult(mutex = mutex, dispatcher = Dispatchers.IO) {
                    error("boom")
                }

                assertTrue(result.isFailure)
                assertIs<IllegalStateException>(result.exceptionOrNull())
            } finally {
                TransactionManager.closeAndUnregister(database)
            }
        }
    }

    @Test
    fun GIVEN_database_transaction_WHEN_block_throws_cancellation_THEN_rethrows_cancellation(): TestResult {
        return runTest {
            val database = DatabaseConfiguration.H2(path = "mem:tx-result-cancel;DB_CLOSE_DELAY=-1").connect()
            val mutex = Mutex()

            try {
                assertFailsWith<CancellationException> {
                    database.transactionResult(mutex = mutex, dispatcher = Dispatchers.IO) {
                        throw CancellationException("cancelled")
                    }
                }
            } finally {
                TransactionManager.closeAndUnregister(database)
            }
        }
    }

    @Test
    fun GIVEN_database_flow_WHEN_concurrent_transactions_run_THEN_serializes_under_mutex(): TestResult {
        return runTest {
            val database = DatabaseConfiguration.H2(path = "mem:tx-flow-mutex;DB_CLOSE_DELAY=-1").connect()
            val mutex = Mutex()
            val databaseFlow = flowOf(database)
            var activeCount = 0
            var maxConcurrent = 0

            try {
                val results = (1..16).map { index ->
                    async(Dispatchers.IO) {
                        databaseFlow.transactionResult(mutex = mutex, dispatcher = Dispatchers.IO) {
                            activeCount += 1
                            if (activeCount > maxConcurrent) maxConcurrent = activeCount
                            val value = exec("SELECT $index") { rs ->
                                rs.next()
                                rs.getInt(1)
                            }
                            activeCount -= 1
                            value
                        }
                    }
                }.awaitAll()

                assertEquals(1, maxConcurrent)
                assertEquals((1..16).toList(), results.map { result -> result.getOrThrow() })
            } finally {
                TransactionManager.closeAndUnregister(database)
            }
        }
    }

    @Test
    fun GIVEN_empty_database_flow_WHEN_transactionResult_called_THEN_returns_failure(): TestResult {
        return runTest {
            val mutex = Mutex()

            val result = emptyFlow<org.jetbrains.exposed.v1.jdbc.Database>()
                .transactionResult(mutex = mutex, dispatcher = Dispatchers.IO) { 1 }

            assertTrue(result.isFailure)
            assertIs<NoSuchElementException>(result.exceptionOrNull())
        }
    }

    @Test
    fun GIVEN_cancelling_database_flow_WHEN_transactionResult_called_THEN_rethrows_cancellation(): TestResult {
        return runTest {
            val mutex = Mutex()
            val cancellingFlow = flow<org.jetbrains.exposed.v1.jdbc.Database> {
                throw CancellationException("flow cancelled")
            }

            assertFailsWith<CancellationException> {
                cancellingFlow.transactionResult(mutex = mutex, dispatcher = Dispatchers.IO) { 1 }
            }
        }
    }
}
