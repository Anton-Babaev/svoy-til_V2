package ru.svoytil.v2.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class FeatureRequestDto(
    @SerialName("id") val id: String,
    @SerialName("category") val category: String,
    @SerialName("title") val title: String,
    @SerialName("description") val description: String? = null,
    @SerialName("status") val status: String = "NEW",
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class CreateFeatureRequestDto(
    @SerialName("category") val category: String,
    @SerialName("title") val title: String,
    @SerialName("description") val description: String? = null,
)

@Serializable
data class FeatureRequestListOutDto(
    @SerialName("items") val items: List<FeatureRequestDto> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class UpdateFeatureRequestDto(
    @SerialName("title") val title: String? = null,
    @SerialName("description") val description: String? = null,
    @SerialName("status") val status: String? = null,
)
