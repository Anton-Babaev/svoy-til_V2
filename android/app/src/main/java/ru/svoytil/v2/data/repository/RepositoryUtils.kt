package ru.svoytil.v2.data.repository

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import retrofit2.HttpException
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.model.KdfParams
import java.time.Instant
import java.util.UUID

internal fun nowIso(): String = Instant.now().toString()

internal fun newUuid(): String = UUID.randomUUID().toString()

/** Оборачивает сетевой вызов в DomainResult, не давая исключениям «протечь» в UI. */
internal suspend fun <T> apiCall(block: suspend () -> T): DomainResult<T> = try {
    DomainResult.Success(block())
} catch (e: HttpException) {
    DomainResult.Error("HTTP ${e.code()}: ${e.message()}", e)
} catch (e: Exception) {
    DomainResult.Error(e.message ?: "Ошибка сети", e)
}

/** DomainResult<T> → DomainResult<Unit> (для методов, возвращающих Unit). */
internal fun <T> DomainResult<T>.asUnit(): DomainResult<Unit> = when (this) {
    is DomainResult.Success -> DomainResult.Success(Unit)
    is DomainResult.Error -> this
}

/** Доменные KDF-параметры → непрозрачный JSON-объект `kdf_params`. */
internal fun KdfParams.toJsonObject(): JsonObject = buildJsonObject {
    put("algorithm", algorithm)
    put("iterations", iterations)
    put("memory_kib", memoryKib)
    put("parallelism", parallelism)
    salt?.let { put("salt", it) }
}

/** Непрозрачный JSON-объект `kdf_params` → доменные KDF-параметры. */
internal fun JsonObject?.toKdfParams(): KdfParams = this?.let { obj ->
    KdfParams(
        algorithm = obj["algorithm"]?.jsonPrimitive?.content ?: "Argon2id",
        iterations = obj["iterations"]?.jsonPrimitive?.intOrNull ?: 3,
        memoryKib = obj["memory_kib"]?.jsonPrimitive?.intOrNull ?: 65536,
        parallelism = obj["parallelism"]?.jsonPrimitive?.intOrNull ?: 4,
        salt = obj["salt"]?.jsonPrimitive?.content,
    )
} ?: KdfParams()
