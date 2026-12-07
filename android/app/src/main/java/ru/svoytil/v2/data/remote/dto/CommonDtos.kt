package ru.svoytil.v2.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Курсорная пагинация `{ items, next_cursor }` (openapi.json, Page). */
@Serializable
data class PageDto<T>(
    val items: List<T>,
    @SerialName("next_cursor") val nextCursor: String? = null,
)

/** Ошибка валидации FastAPI (HTTPValidationError / ValidationError). */
@Serializable
data class HTTPValidationErrorDto(
    val detail: List<ValidationErrorDto> = emptyList(),
)

@Serializable
data class ValidationErrorDto(
    val loc: List<kotlinx.serialization.json.JsonElement> = emptyList(),
    val msg: String = "",
    val type: String = "",
)
