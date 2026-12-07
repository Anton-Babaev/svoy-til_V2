package ru.svoytil.v2.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.data.local.db.dao.MiscDao
import ru.svoytil.v2.data.local.db.entity.SecretEntity
import ru.svoytil.v2.data.remote.api.ApiService
import ru.svoytil.v2.data.remote.dto.SecretUpsertDto
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.model.KdfParams
import ru.svoytil.v2.domain.model.Secret
import ru.svoytil.v2.domain.repository.SecretRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SecretRepositoryImpl @Inject constructor(
    private val api: ApiService,
    private val miscDao: MiscDao,
    private val json: Json,
) : SecretRepository {

    override fun observeSecrets(): Flow<List<Secret>> =
        miscDao.observeSecrets().map { list -> list.map { it.toDomain(it.kdfParamsJson.toKdfObject()) } }

    override fun observeSecret(id: String): Flow<Secret?> =
        miscDao.observeSecret(id).map { it?.toDomain(it.kdfParamsJson.toKdfObject()) }

    override suspend fun saveSecret(secret: Secret): DomainResult<Unit> {
        val kdfJson = json.encodeToString(JsonObject.serializer(), secret.kdfParams.toJsonObject())
        miscDao.upsertSecret(
            SecretEntity.fromDomain(secret, kdfJson).copy(syncState = SyncStates.PENDING_CREATE),
        )
        return apiCall {
            api.createSecret(
                SecretUpsertDto(
                    name = secret.localLabel.orEmpty(),
                    ciphertext = secret.ciphertext,
                    iv = secret.iv,
                    tag = secret.tag,
                    kdfParams = secret.kdfParams.toJsonObject(),
                    version = secret.version,
                ),
            )
        }.let { r -> if (r is DomainResult.Success) DomainResult.Success(Unit) else DomainResult.Error((r as DomainResult.Error).message) }
    }

    override suspend fun deleteSecret(id: String): DomainResult<Unit> {
        miscDao.softDeleteSecret(id, nowIso(), SyncStates.PENDING_DELETE)
        return apiCall { api.deleteSecret(id) }
    }

    override suspend fun sync(): DomainResult<Unit> =
        apiCall {
            val page = api.listSecrets(limit = 100)
            for (dto in page.items) {
                // B-В2: не затираем локальные неотправленные правки.
                val localState = miscDao.secretSyncState(dto.id)
                if (localState == SyncStates.PENDING_CREATE ||
                    localState == SyncStates.PENDING_UPDATE ||
                    localState == SyncStates.PENDING_DELETE
                ) {
                    continue
                }
                // Тянем полный шифрблок (GET /secrets/{id}) — иначе после
                // переустановки секреты были бы пустышками с одним именем.
                val detail = api.getSecret(dto.id)
                miscDao.upsertSecret(
                    SecretEntity(
                        id = dto.id,
                        ciphertext = detail.ciphertext,
                        iv = detail.iv,
                        tag = detail.tag,
                        kdfParamsJson = (detail.kdfParams as? JsonObject)
                            .let { json.encodeToString(JsonObject.serializer(), it ?: JsonObject(emptyMap())) },
                        algorithm = "AES-256-GCM",
                        version = detail.version,
                        localLabel = dto.name,
                        createdAt = detail.createdAt,
                        updatedAt = detail.updatedAt,
                    ),
                )
            }
        }

    private fun String?.toKdfObject(): KdfParams = runCatching {
        (json.parseToJsonElement(this ?: "{}") as? JsonObject).toKdfParams()
    }.getOrDefault(KdfParams())
}
