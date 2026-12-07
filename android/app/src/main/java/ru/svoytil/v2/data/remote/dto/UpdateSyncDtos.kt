package ru.svoytil.v2.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// ===================== sync =====================

@Serializable
data class SyncChangesOutDto(
    val items: List<JsonElement>,
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class SyncAckRequestDto(
    val entity: String,
    val cursor: String,
)

// ===================== settings =====================

@Serializable
data class SettingValueDto(val value: String)

@Serializable
data class SettingOutDto(
    val key: String,
    val value: String,
)

// ===================== updates =====================

@Serializable
data class UpdatesLatestOutDto(
    @SerialName("latest_app_version_code") val latestAppVersionCode: Int,
    @SerialName("latest_app_version_name") val latestAppVersionName: String,
    @SerialName("apk_sha256") val apkSha256: String,
    @SerialName("apk_url") val apkUrl: String,
    @SerialName("release_notes") val releaseNotes: String? = null,
)

// ===================== search =====================

@Serializable
data class SearchResponseDto(
    val calendar: List<CalendarEventOutDto> = emptyList(),
    val content: List<ContentMaterialOutDto> = emptyList(),
    val memory: List<MemoryEntryOutDto> = emptyList(),
)
