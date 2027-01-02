package ru.astrainteractive.klibs.mikro.exposed.column

import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.ColumnType
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.vendors.currentDialect
import java.util.UUID
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlin.uuid.toKotlinUuid

/**
 * Exposed column type persisting [Uuid] values as canonical 36-character strings in `VARCHAR(36)`.
 */
@OptIn(ExperimentalUuidApi::class)
class KUuidColumnType : ColumnType<Uuid>() {
    override fun sqlType(): String = currentDialect.dataTypeProvider.varcharType(UUID_STRING_LENGTH)

    override fun valueFromDB(value: Any): Uuid = when (value) {
        is Uuid -> value
        is String -> Uuid.parse(value)
        is UUID -> value.toKotlinUuid()
        else -> error("Unexpected value of type Uuid: $value of ${value::class.qualifiedName}")
    }

    override fun notNullValueToDB(value: Uuid): Any = value.toString()

    override fun nonNullValueToString(value: Uuid): String = "'$value'"

    companion object {
        private const val UUID_STRING_LENGTH = 36
    }
}

/**
 * Registers a `VARCHAR(36)` column storing [Uuid] values as canonical strings.
 */
@OptIn(ExperimentalUuidApi::class)
fun Table.kUuid(name: String): Column<Uuid> = registerColumn(name, KUuidColumnType())
