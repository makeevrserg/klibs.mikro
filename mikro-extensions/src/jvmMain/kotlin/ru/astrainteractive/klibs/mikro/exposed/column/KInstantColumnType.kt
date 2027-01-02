package ru.astrainteractive.klibs.mikro.exposed.column

import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.ColumnType
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.vendors.currentDialect
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * Exposed column type persisting [Instant] values as epoch milliseconds in a `BIGINT` column.
 */
@OptIn(ExperimentalTime::class)
class KInstantColumnType : ColumnType<Instant>() {
    override fun sqlType(): String = currentDialect.dataTypeProvider.longType()

    override fun valueFromDB(value: Any): Instant = when (value) {
        is Instant -> value
        is Long -> Instant.fromEpochMilliseconds(value)
        is Number -> Instant.fromEpochMilliseconds(value.toLong())
        is String -> Instant.fromEpochMilliseconds(value.toLong())
        else -> error("Unexpected value of type Instant: $value of ${value::class.qualifiedName}")
    }

    override fun notNullValueToDB(value: Instant): Any = value.toEpochMilliseconds()

    override fun nonNullValueToString(value: Instant): String = value.toEpochMilliseconds().toString()
}

/**
 * Registers a `BIGINT` column storing [Instant] values as epoch milliseconds.
 */
@OptIn(ExperimentalTime::class)
fun Table.kInstant(name: String): Column<Instant> = registerColumn(name, KInstantColumnType())
