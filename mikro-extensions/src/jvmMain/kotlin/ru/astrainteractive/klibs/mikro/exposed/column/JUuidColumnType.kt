package ru.astrainteractive.klibs.mikro.exposed.column

import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.ColumnType
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.vendors.currentDialect
import java.util.UUID

/**
 * Exposed column type persisting [UUID] values as canonical 36-character strings in `VARCHAR(36)`.
 */
class JUuidColumnType : ColumnType<UUID>() {
    override fun sqlType(): String = currentDialect.dataTypeProvider.varcharType(UUID_STRING_LENGTH)

    override fun valueFromDB(value: Any): UUID = when (value) {
        is UUID -> value
        is String -> UUID.fromString(value)
        else -> error("Unexpected value of type UUID: $value of ${value::class.qualifiedName}")
    }

    override fun notNullValueToDB(value: UUID): Any = value.toString()

    override fun nonNullValueToString(value: UUID): String = "'$value'"

    companion object {
        private const val UUID_STRING_LENGTH = 36
    }
}

/**
 * Registers a `VARCHAR(36)` column storing [UUID] values as canonical strings.
 */
fun Table.jUuid(name: String): Column<UUID> = registerColumn(name, JUuidColumnType())
