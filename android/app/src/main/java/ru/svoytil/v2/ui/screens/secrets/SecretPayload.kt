package ru.svoytil.v2.ui.screens.secrets

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Полезная нагрузка секрета, которая целиком шифруется в `ciphertext`.
 *
 * Формат JSON после расшифровки:
 * ```json
 * {"note":"…","fields":[{"key":"…","value":"…"}]}
 * ```
 * `localLabel` (название) в шифртекст НЕ входит — это метаданные.
 */
@Serializable
data class SecretField(
    val key: String = "",
    val value: String = "",
)

@Serializable
data class SecretPayload(
    val value: String = "",
    val note: String = "",
    val fields: List<SecretField> = emptyList(),
)

object SecretPayloadCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(value: String, note: String, fields: List<SecretField>): String =
        json.encodeToString(SecretPayload.serializer(), SecretPayload(value = value, note = note, fields = fields))

    fun decode(raw: String): SecretPayload = runCatching {
        json.decodeFromString(SecretPayload.serializer(), raw)
    }.getOrElse {
        // Обратная совместимость: старые секреты шифровали заметку «как есть», без JSON.
        SecretPayload(note = raw)
    }
}
