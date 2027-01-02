package ru.astrainteractive.klibs.mikro.exposed.column

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.TransactionManager
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import ru.astrainteractive.klibs.mikro.exposed.model.DatabaseConfiguration
import ru.astrainteractive.klibs.mikro.exposed.util.connect
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalTime::class, ExperimentalUuidApi::class)
class ColumnTypesTest {

    private object SampleTable : Table("COLUMN_TYPES_SAMPLE") {
        val label = varchar("label", 32)
        val createdAt = kInstant("created_at")
        val updatedAt = kInstant("updated_at").nullable()
        val kId = kUuid("k_id")
        val optionalKId = kUuid("optional_k_id").nullable()
        val jId = jUuid("j_id")
        val optionalJId = jUuid("optional_j_id").nullable()
    }

    @Test
    fun GIVEN_non_null_values_WHEN_inserted_and_selected_THEN_round_trips_accurately() {
        val database = DatabaseConfiguration.H2(path = "mem:column-types-non-null;DB_CLOSE_DELAY=-1").connect()
        val createdAt = Instant.fromEpochMilliseconds(1_700_000_123_456)
        val updatedAt = Instant.fromEpochMilliseconds(1_700_000_999_000)
        val kId = Uuid.parse("550e8400-e29b-41d4-a716-446655440000")
        val optionalKId = Uuid.parse("660e8400-e29b-41d4-a716-446655440001")
        val jId = UUID.fromString("770e8400-e29b-41d4-a716-446655440002")
        val optionalJId = UUID.fromString("880e8400-e29b-41d4-a716-446655440003")

        try {
            transaction(db = database) {
                SchemaUtils.create(SampleTable)
                SampleTable.insert { row ->
                    row[SampleTable.label] = "non-null"
                    row[SampleTable.createdAt] = createdAt
                    row[SampleTable.updatedAt] = updatedAt
                    row[SampleTable.kId] = kId
                    row[SampleTable.optionalKId] = optionalKId
                    row[SampleTable.jId] = jId
                    row[SampleTable.optionalJId] = optionalJId
                }

                val row = SampleTable.selectAll().single()
                assertEquals(createdAt, row[SampleTable.createdAt])
                assertEquals(updatedAt, row[SampleTable.updatedAt])
                assertEquals(kId, row[SampleTable.kId])
                assertEquals(optionalKId, row[SampleTable.optionalKId])
                assertEquals(jId, row[SampleTable.jId])
                assertEquals(optionalJId, row[SampleTable.optionalJId])
            }
        } finally {
            TransactionManager.closeAndUnregister(database)
        }
    }

    @Test
    fun GIVEN_null_optional_values_WHEN_inserted_and_selected_THEN_round_trips_as_null() {
        val database = DatabaseConfiguration.H2(path = "mem:column-types-nulls;DB_CLOSE_DELAY=-1").connect()
        val createdAt = Instant.fromEpochMilliseconds(0)
        val kId = Uuid.parse("550e8400-e29b-41d4-a716-446655440000")
        val jId = UUID.fromString("770e8400-e29b-41d4-a716-446655440002")

        try {
            transaction(db = database) {
                SchemaUtils.create(SampleTable)
                SampleTable.insert { row ->
                    row[SampleTable.label] = "nulls"
                    row[SampleTable.createdAt] = createdAt
                    row[SampleTable.updatedAt] = null
                    row[SampleTable.kId] = kId
                    row[SampleTable.optionalKId] = null
                    row[SampleTable.jId] = jId
                    row[SampleTable.optionalJId] = null
                }

                val row = SampleTable.selectAll().single()
                assertEquals(createdAt, row[SampleTable.createdAt])
                assertNull(row[SampleTable.updatedAt])
                assertEquals(kId, row[SampleTable.kId])
                assertNull(row[SampleTable.optionalKId])
                assertEquals(jId, row[SampleTable.jId])
                assertNull(row[SampleTable.optionalJId])
            }
        } finally {
            TransactionManager.closeAndUnregister(database)
        }
    }

    @Test
    fun GIVEN_column_types_WHEN_formatting_sql_literals_THEN_matches_expected_format() {
        val instantType = KInstantColumnType()
        val kUuidType = KUuidColumnType()
        val jUuidType = JUuidColumnType()
        val rawUuid = "550e8400-e29b-41d4-a716-446655440000"

        val instant = Instant.fromEpochMilliseconds(1_700_000_000_000)

        assertEquals("1700000000000", instantType.nonNullValueToString(instant))
        assertEquals("'$rawUuid'", kUuidType.nonNullValueToString(Uuid.parse(rawUuid)))
        assertEquals("'$rawUuid'", jUuidType.nonNullValueToString(UUID.fromString(rawUuid)))
    }
}
