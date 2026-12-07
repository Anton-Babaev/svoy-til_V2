package ru.svoytil.v2.data.local.db

import androidx.room.TypeConverter
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * TypeConverters для полей-коллекций, сериализуемых в JSON.
 * Текущая схема хранит списки в отдельных таблицах, поэтому конвертеры зарезервированы
 * для будущих полей (например, выбранные площадки публикации).
 */
class Converters {

    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter
    fun fromStringList(value: String?): List<String>? =
        value?.let { json.decodeFromString(ListSerializer(String.serializer()), it) }

    @TypeConverter
    fun toStringList(value: List<String>?): String? =
        value?.let { json.encodeToString(ListSerializer(String.serializer()), it) }
}
