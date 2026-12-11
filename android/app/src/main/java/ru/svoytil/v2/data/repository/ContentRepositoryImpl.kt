package ru.svoytil.v2.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.data.local.db.dao.ContentDao
import ru.svoytil.v2.data.local.db.entity.ApprovalEntity
import ru.svoytil.v2.data.local.db.entity.ContentMaterialEntity
import ru.svoytil.v2.data.local.db.entity.PublicationEntity
import ru.svoytil.v2.data.remote.api.ApiService
import ru.svoytil.v2.data.remote.dto.ApprovalRequestDto
import ru.svoytil.v2.data.remote.dto.ContentMaterialCreateDto
import ru.svoytil.v2.data.remote.dto.ContentMaterialOutDto
import ru.svoytil.v2.data.remote.dto.ContentMaterialUpdateDto
import ru.svoytil.v2.data.remote.dto.ContentMediaDto
import ru.svoytil.v2.data.remote.dto.PublishRequestDto
import ru.svoytil.v2.domain.model.Approval
import ru.svoytil.v2.domain.model.ApprovalDecision
import ru.svoytil.v2.domain.model.ContentMaterial
import ru.svoytil.v2.domain.model.ContentMaterialType
import ru.svoytil.v2.domain.model.ContentMedia
import ru.svoytil.v2.domain.model.ContentStatus
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.model.Publication
import ru.svoytil.v2.domain.model.PublicationPlatform
import ru.svoytil.v2.domain.model.PublicationStatus
import ru.svoytil.v2.domain.repository.ContentRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ContentRepositoryImpl @Inject constructor(
    private val api: ApiService,
    private val contentDao: ContentDao,
    private val json: Json,
) : ContentRepository {

    override fun observeMaterials(status: ContentStatus?): Flow<List<ContentMaterial>> {
        val flow = if (status != null) {
            contentDao.observeByStatus(status.name)
        } else {
            contentDao.observeAll()
        }
        return flow.map { list -> list.map { it.toDomain() } }
    }

    override fun observeMaterial(id: String): Flow<ContentMaterial?> =
        contentDao.observeById(id).map { it?.toDomain() }

    override fun observeOnApprovalCount(): Flow<Int> = contentDao.observeOnApprovalCount()

    override fun observeApprovals(): Flow<List<Approval>> =
        contentDao.observeAllApprovals().map { list -> list.map { it.toDomain() } }

    override fun observePublications(materialId: String): Flow<List<Publication>> =
        contentDao.observePublications(materialId).map { list -> list.map { it.toDomain() } }

    override suspend fun createMaterial(material: ContentMaterial): DomainResult<Unit> {
        contentDao.upsert(ContentMaterialEntity.fromDomain(material).copy(syncState = SyncStates.PENDING_CREATE))
        val remote = apiCall {
            api.createMaterial(
                idempotencyKey = newUuid(),
                body = ContentMaterialCreateDto(
                    type = material.type.name,
                    title = material.title,
                    preview = material.preview,
                    body = material.body,
                    fields = material.structuredDataJson.toJsonObjectOrNull(),
                    platforms = material.platforms,
                ),
            )
        }
        if (remote is DomainResult.Success) {
            contentDao.upsert(ContentMaterialEntity.fromDomain(remote.data.toDomain()))
        }
        return remote.asUnit()
    }

    /** Создать черновик и сразу отправить на согласование (form → ON_APPROVAL). */
    override suspend fun createAndSubmit(material: ContentMaterial): DomainResult<Unit> {
        val create = apiCall {
            api.createMaterial(
                idempotencyKey = newUuid(),
                body = ContentMaterialCreateDto(
                    type = material.type.name,
                    title = material.title,
                    preview = material.preview,
                    body = material.body,
                    fields = material.structuredDataJson.toJsonObjectOrNull(),
                    platforms = material.platforms,
                ),
            )
        }
        if (create is DomainResult.Error) return create.asUnit()

        val created = (create as DomainResult.Success).data
        contentDao.upsert(ContentMaterialEntity.fromDomain(created.toDomain()).copy(syncState = SyncStates.SYNCED))

        val submit = apiCall {
            api.patchMaterial(
                created.id,
                ContentMaterialUpdateDto(submit = true),
            )
        }
        if (submit is DomainResult.Success) {
            contentDao.upsert(ContentMaterialEntity.fromDomain(submit.data.toDomain()))
        }
        return submit.asUnit()
    }

    override suspend fun updateMaterial(material: ContentMaterial): DomainResult<Unit> {
        contentDao.upsert(ContentMaterialEntity.fromDomain(material).copy(syncState = SyncStates.PENDING_UPDATE))
        val remote = apiCall {
            api.patchMaterial(
                material.id,
                ContentMaterialUpdateDto(
                    type = material.type.name,
                    title = material.title,
                    preview = material.preview,
                    body = material.body,
                    fields = material.structuredDataJson.toJsonObjectOrNull(),
                ),
            )
        }
        if (remote is DomainResult.Success) {
            contentDao.upsert(ContentMaterialEntity.fromDomain(remote.data.toDomain()).copy(syncState = SyncStates.SYNCED))
        }
        return remote.asUnit()
    }

    override suspend fun generateWithLlm(material: ContentMaterial): DomainResult<Unit> =
        // В контракте v2 нет отдельного LLM-эндпоинта: материал создаётся через POST content-materials.
        createMaterial(material)

    override suspend fun decideApproval(materialId: String, decision: ApprovalDecision): DomainResult<Unit> {
        val result = apiCall {
            api.approveMaterial(
                materialId = materialId,
                body = ApprovalRequestDto(decision = decision.name),
            )
        }
        if (result is DomainResult.Success) {
            val res = result.data
            contentDao.upsert(ContentMaterialEntity.fromDomain(res.material.toDomain()))
            contentDao.upsertApproval(
                ApprovalEntity(
                    id = newUuid(),
                    contentMaterialId = materialId,
                    decision = res.decision,
                    comment = res.comment,
                    decidedAt = nowIso(),
                ),
            )
        }
        return result.asUnit()
    }

    override suspend fun publish(materialId: String, platforms: List<PublicationPlatform>): DomainResult<Unit> {
        val result = apiCall {
            api.publishMaterial(
                materialId = materialId,
                body = PublishRequestDto(platforms = platforms.map { it.name }),
            )
        }
        if (result is DomainResult.Success) {
            val res = result.data
            contentDao.upsert(ContentMaterialEntity.fromDomain(res.material.toDomain()))
            contentDao.upsertPublications(res.publications.map { PublicationEntity.fromDomain(it.toDomain(materialId)) })
        }
        return result.asUnit()
    }

    override suspend fun uploadContentMedia(materialId: String, field: String, fileName: String, bytes: ByteArray, mime: String): DomainResult<Unit> {
        val part = MultipartBody.Part.createFormData(
            "file",
            fileName,
            bytes.toRequestBody(mime.toMediaType()),
        )
        val fieldBody = field.toRequestBody("text/plain".toMediaType())
        return apiCall {
            api.uploadContentMedia(
                materialId = materialId,
                field = fieldBody,
                file = part,
            )
        }.asUnit()
    }

    override suspend fun listContentMedia(materialId: String): DomainResult<List<ContentMedia>> =
        apiCall {
            api.listContentMedia(materialId).items.map { it.toDomain() }
        }

    override suspend fun downloadContentMedia(materialId: String, mediaId: String): DomainResult<ByteArray> =
        withContext(Dispatchers.IO) {
            apiCall {
                api.downloadContentMedia(materialId, mediaId).use { it.bytes() }
            }
        }

    override suspend fun sync(): DomainResult<Unit> =
        apiCall {
            val page = api.listMaterials(limit = 100)
            contentDao.upsertAll(page.items.map { ContentMaterialEntity.fromDomain(it.toDomain()) })
        }

    private fun String.toJsonObjectOrNull(): JsonObject? = runCatching {
        json.parseToJsonElement(this) as? JsonObject
    }.getOrNull()

    private fun ContentMaterialOutDto.toDomain() = ContentMaterial(
        id = id,
        type = runCatching { ContentMaterialType.valueOf(type) }.getOrDefault(ContentMaterialType.NEWS),
        status = runCatching { ContentStatus.valueOf(status) }.getOrDefault(ContentStatus.DRAFT),
        title = title,
        preview = preview,
        body = body,
        structuredDataJson = (fields ?: JsonObject(emptyMap())).toString(),
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun ru.svoytil.v2.data.remote.dto.PublicationOutDto.toDomain(materialId: String) = Publication(
        id = id,
        contentMaterialId = materialId,
        platform = runCatching { PublicationPlatform.valueOf(platform) }.getOrDefault(PublicationPlatform.SITE),
        status = runCatching { PublicationStatus.valueOf(status) }.getOrDefault(PublicationStatus.PENDING),
        externalPostId = externalId,
        publishedAt = publishedAt,
    )

    private fun ContentMediaDto.toDomain() = ContentMedia(
        id = id,
        field = field,
        name = name,
        mimeType = mimeType,
        size = size,
    )
}
