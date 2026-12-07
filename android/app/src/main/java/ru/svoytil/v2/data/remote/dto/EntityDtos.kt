package ru.svoytil.v2.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// ===================== auth =====================

@Serializable
data class RegisterRequestDto(
    val name: String? = null,
    @SerialName("registration_code") val registrationCode: String,
)

@Serializable
data class RegisterResponseDto(
    @SerialName("device_id") val deviceId: String,
    val token: String,
)

@Serializable
data class DeviceOutDto(
    val id: String,
    val name: String? = null,
    @SerialName("push_token") val pushToken: String? = null,
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
    @SerialName("created_at") val createdAt: String,
)

// ===================== calendar-events =====================

@Serializable
data class CalendarEventCreateDto(
    val type: String,
    val title: String,
    val description: String? = null,
    @SerialName("start_at") val startAt: String,
    @SerialName("end_at") val endAt: String? = null,
    @SerialName("all_day") val allDay: Boolean = false,
    val location: String? = null,
    @SerialName("recurrence_rule") val recurrenceRule: String? = null,
    @SerialName("reminder_minutes") val reminderMinutes: Int? = null,
)

@Serializable
data class CalendarEventOutDto(
    val id: String,
    val type: String,
    val title: String,
    val description: String? = null,
    @SerialName("start_at") val startAt: String,
    @SerialName("end_at") val endAt: String? = null,
    @SerialName("all_day") val allDay: Boolean = false,
    val location: String? = null,
    @SerialName("recurrence_rule") val recurrenceRule: String? = null,
    @SerialName("reminder_minutes") val reminderMinutes: Int? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
)

@Serializable
data class CalendarEventUpdateDto(
    val type: String? = null,
    val title: String? = null,
    val description: String? = null,
    @SerialName("start_at") val startAt: String? = null,
    @SerialName("end_at") val endAt: String? = null,
    @SerialName("all_day") val allDay: Boolean? = null,
    val location: String? = null,
    @SerialName("recurrence_rule") val recurrenceRule: String? = null,
    @SerialName("reminder_minutes") val reminderMinutes: Int? = null,
)

@Serializable
data class DueAckRequestDto(val ids: List<String>)

@Serializable
data class DueAckOutDto(val updated: Int)

// ===================== content-materials =====================

@Serializable
data class ContentMaterialCreateDto(
    val type: String,
    val title: String,
    val preview: String? = null,
    val body: String? = null,
    val fields: JsonObject? = null,
    val platforms: List<String> = emptyList(),
)

@Serializable
data class ContentMaterialOutDto(
    val id: String,
    val type: String,
    val status: String,
    val title: String,
    val preview: String? = null,
    val body: String? = null,
    val fields: JsonObject? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
)

@Serializable
data class ContentMaterialUpdateDto(
    val type: String? = null,
    val title: String? = null,
    val preview: String? = null,
    val body: String? = null,
    val fields: JsonObject? = null,
    val submit: Boolean = false,
)

@Serializable
data class ApprovalRequestDto(
    val decision: String,
    val comment: String? = null,
)

@Serializable
data class ApproveResultDto(
    val material: ContentMaterialOutDto,
    val decision: String,
    val comment: String? = null,
)

@Serializable
data class PublishRequestDto(val platforms: List<String>)

@Serializable
data class PublicationOutDto(
    val id: String,
    val platform: String,
    val status: String,
    @SerialName("external_id") val externalId: String? = null,
    val error: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class PublishResultDto(
    val material: ContentMaterialOutDto,
    val publications: List<PublicationOutDto>,
)

// ===================== contacts (zero-knowledge backup) =====================

@Serializable
data class ContactBackupOutDto(
    val ciphertext: String,
    val iv: String,
    val tag: String,
    val checksum: String? = null,
    @SerialName("updated_at") val updatedAt: String,
)

@Serializable
data class ContactBackupUpsertDto(
    val ciphertext: String,
    val iv: String,
    val tag: String,
    val checksum: String? = null,
)
