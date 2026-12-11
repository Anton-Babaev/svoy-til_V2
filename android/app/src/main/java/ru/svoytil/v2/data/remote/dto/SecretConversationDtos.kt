package ru.svoytil.v2.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// ===================== secrets =====================

@Serializable
data class SecretUpsertDto(
    val name: String,
    val ciphertext: String,
    val iv: String,
    val tag: String,
    @SerialName("kdf_params") val kdfParams: JsonObject? = null,
    val version: Int = 1,
)

@Serializable
data class SecretOutDto(
    val id: String,
    val name: String,
    @SerialName("updated_at") val updatedAt: String,
)

@Serializable
data class SecretListOutDto(
    val items: List<SecretOutDto>,
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class SecretDetailOutDto(
    val id: String,
    val name: String,
    val ciphertext: String,
    val iv: String,
    val tag: String,
    @SerialName("kdf_params") val kdfParams: JsonObject? = null,
    val version: Int,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
)

// ===================== files =====================

@Serializable
data class FileMetaOutDto(
    val id: String,
    val name: String,
    val size: Long,
    @SerialName("mime_type") val mimeType: String? = null,
    val checksum: String? = null,
    val scope: String? = "PERSONAL",
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
)

@Serializable
data class FileListOutDto(
    val items: List<FileMetaOutDto>,
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class RenameFileRequestDto(
    val name: String,
)

// ===================== content-materials media =====================

@Serializable
data class ContentMediaDto(
    val id: String,
    val field: String,
    val name: String,
    @SerialName("mime_type") val mimeType: String,
    val size: Long,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class ContentMediaListDto(
    val items: List<ContentMediaDto>,
)

// ===================== assistant =====================

@Serializable
data class CommandRequestDto(
    val text: String,
    @SerialName("conversation_id") val conversationId: String? = null,
)

@Serializable
data class CommandResponseDto(
    @SerialName("conversation_id") val conversationId: String,
    val reply: String,
    val actions: List<JsonObject> = emptyList(),
)

@Serializable
data class ConversationOutDto(
    val id: String,
    @SerialName("started_at") val startedAt: String,
    @SerialName("ended_at") val endedAt: String? = null,
    val summary: String? = null,
)

@Serializable
data class ConversationPageDto(
    val items: List<ConversationOutDto>,
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class MessageOutDto(
    val id: String,
    val role: String,
    val content: String,
    val attachments: List<JsonElement>? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class MessagePageDto(
    val items: List<MessageOutDto>,
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class AudioResponseDto(
    val text: String,
    @SerialName("conversation_id") val conversationId: String,
    val reply: String,
    val actions: List<JsonObject> = emptyList(),
)

@Serializable
data class TranscribeResponseDto(
    val text: String,
)

@Serializable
data class ReadFileResponseDto(
    val text: String,
)

@Serializable
data class TtsRequestDto(
    val text: String,
    val voice: String = "zahar",
)

// ===================== memory =====================

@Serializable
data class MemoryEntryCreateDto(
    val kind: String,
    val content: String,
    @SerialName("occurred_at") val occurredAt: String? = null,
)

@Serializable
data class MemoryEntryOutDto(
    val id: String,
    val kind: String,
    val content: String,
    @SerialName("occurred_at") val occurredAt: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class MemoryPageDto(
    val items: List<MemoryEntryOutDto>,
    @SerialName("next_cursor") val nextCursor: String? = null,
)
