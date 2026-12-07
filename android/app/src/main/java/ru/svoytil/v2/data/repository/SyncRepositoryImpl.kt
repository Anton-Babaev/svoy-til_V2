package ru.svoytil.v2.data.repository

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.data.local.db.dao.CalendarDao
import ru.svoytil.v2.data.local.db.dao.ContentDao
import ru.svoytil.v2.data.local.db.dao.MiscDao
import ru.svoytil.v2.data.local.db.dao.SyncDao
import ru.svoytil.v2.data.local.db.entity.CalendarEventEntity
import ru.svoytil.v2.data.local.db.entity.ContentMaterialEntity
import ru.svoytil.v2.data.local.db.entity.MemoryEntryEntity
import ru.svoytil.v2.data.local.db.entity.SyncStateEntity
import ru.svoytil.v2.data.remote.api.ApiService
import ru.svoytil.v2.data.remote.dto.CalendarEventCreateDto
import ru.svoytil.v2.data.remote.dto.CalendarEventOutDto
import ru.svoytil.v2.data.remote.dto.CalendarEventUpdateDto
import ru.svoytil.v2.data.remote.dto.ContentMaterialCreateDto
import ru.svoytil.v2.data.remote.dto.ContentMaterialOutDto
import ru.svoytil.v2.data.remote.dto.ContentMaterialUpdateDto
import ru.svoytil.v2.data.remote.dto.MemoryEntryOutDto
import ru.svoytil.v2.data.remote.dto.SyncAckRequestDto
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.repository.ContactRepository
import ru.svoytil.v2.domain.repository.FileRepository
import ru.svoytil.v2.domain.repository.SecretRepository
import ru.svoytil.v2.domain.repository.SyncRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Курсорная синхронизация v2: GET sync?entity=&cursor=&limit= → {items, next_cursor},
 * затем POST sync/ack для подтверждения курсора.
 *
 * Push (B-К4): PENDING_CREATE/UPDATE/DELETE из Room досылаются ресурсными эндпоинтами
 * (идемпотентно для контента: Idempotency-Key = "push-<localId>").
 */
@Singleton
class SyncRepositoryImpl @Inject constructor(
    private val api: ApiService,
    private val syncDao: SyncDao,
    private val calendarDao: CalendarDao,
    private val contentDao: ContentDao,
    private val miscDao: MiscDao,
    private val json: Json,
    private val secretRepository: SecretRepository,
    private val fileRepository: FileRepository,
    private val contactRepository: ContactRepository,
) : SyncRepository {

    private val pullableEntities = listOf("calendar", "content", "memory")

    override suspend fun pullAll(): DomainResult<Unit> {
        val cursorResult = apiCall {
            pullableEntities.forEach { entity ->
                val state = syncDao.getSyncState(entity)
                val resp = api.syncChanges(entity = entity, cursor = state?.cursor, limit = 100)
                applyPull(entity, resp.items)
                val nextCursor = resp.nextCursor
                if (nextCursor != null) {
                    syncDao.upsertSyncState(
                        SyncStateEntity(entity = entity, cursor = nextCursor, lastSyncAt = nowIso()),
                    )
                    api.syncAck(SyncAckRequestDto(entity = entity, cursor = nextCursor))
                }
            }
        }
        if (cursorResult is DomainResult.Error) return cursorResult

        // Полные pull'ы сущностей вне курсорного /sync (B-В2: секреты/документы/контакты).
        val secrets = secretRepository.sync()
        if (secrets is DomainResult.Error) return secrets
        val files = fileRepository.sync()
        if (files is DomainResult.Error) return files
        val contacts = contactRepository.sync()
        if (contacts is DomainResult.Error) return contacts
        return DomainResult.Success(Unit)
    }

    override suspend fun pushPending(): DomainResult<Unit> =
        runCatching {
            pushCalendarPending()
            pushContentPending()
        }.fold(
            onSuccess = { DomainResult.Success(Unit) },
            onFailure = { DomainResult.Error(it.message ?: "pushPending не удался", it) },
        )

    // ------------------------------------------------------------------ //
    // Pull: изменения + tombstones
    // ------------------------------------------------------------------ //

    private suspend fun applyPull(entity: String, items: List<JsonElement>) {
        for (item in items) {
            val obj = item as? JsonObject ?: continue
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: continue
            val deleted = obj["deleted"]?.jsonPrimitive?.booleanOrNull == true

            // B-К3/B-С1: tombstones удалений — удаляем локально, НЕ пытаясь декодировать
            // в DTO (раньше MissingFieldException ронял всю синхронизацию).
            if (deleted) {
                when (entity) {
                    "calendar" -> calendarDao.softDelete(id, nowIso(), SyncStates.SYNCED)
                    "content" -> contentDao.softDelete(id, nowIso(), SyncStates.SYNCED)
                    else -> Unit // у memory удалений не бывает
                }
                continue
            }

            when (entity) {
                "calendar" -> {
                    val dto = json.decodeFromJsonElement<CalendarEventOutDto>(obj)
                    calendarDao.upsert(CalendarEventEntity.fromDomain(dto.toDomain()).copy(syncState = SyncStates.SYNCED))
                }
                "content" -> {
                    val dto = json.decodeFromJsonElement<ContentMaterialOutDto>(obj)
                    contentDao.upsert(ContentMaterialEntity.fromDomain(dto.toDomain()).copy(syncState = SyncStates.SYNCED))
                }
                "memory" -> {
                    val dto = json.decodeFromJsonElement<MemoryEntryOutDto>(obj)
                    miscDao.upsertMemory(
                        MemoryEntryEntity(
                            id = dto.id,
                            kind = dto.kind,
                            content = dto.content,
                            occurredAt = dto.occurredAt,
                            createdAt = dto.createdAt,
                        ),
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------ //
    // Push: PENDING-очередь
    // ------------------------------------------------------------------ //

    private suspend fun pushCalendarPending() {
        for (e in calendarDao.pending(SyncStates.SYNCED)) {
            val isDelete = e.deletedAt != null || e.syncState == SyncStates.PENDING_DELETE
            if (isDelete) {
                pushCalendarDelete(e)
                continue
            }
            if (e.syncState == SyncStates.PENDING_CREATE) {
                pushCalendarCreate(e)
                continue
            }
            pushCalendarUpdate(e)
        }
    }

    private suspend fun pushCalendarDelete(e: CalendarEventEntity) {
        val resp = runCatching { api.deleteEvent(e.id) }.getOrNull()
        // 204 — удалён; 404 — на сервере уже нет (считаем успехом)
        if (resp == null || resp.isSuccessful || resp.code() == 404) {
            calendarDao.deleteHard(e.id)
        }
    }

    private suspend fun pushCalendarCreate(e: CalendarEventEntity) {
        val created = runCatching {
            api.createEvent(
                CalendarEventCreateDto(
                    type = e.type,
                    title = e.title,
                    description = e.description,
                    startAt = e.startAt ?: nowIso(),
                    endAt = e.endAt,
                    allDay = e.allDay,
                    location = e.location,
                    recurrenceRule = e.recurrenceRule,
                    reminderMinutes = e.reminderMinutes,
                ),
            )
        }.getOrNull() ?: return
        // Сервер генерирует свой id — заменяем локальную запись (стабильность синхронизации).
        calendarDao.deleteHard(e.id)
        calendarDao.upsert(
            CalendarEventEntity.fromDomain(created.toDomain()).copy(syncState = SyncStates.SYNCED),
        )
    }

    private suspend fun pushCalendarUpdate(e: CalendarEventEntity) {
        val updated = runCatching {
            api.patchEvent(
                e.id,
                CalendarEventUpdateDto(
                    type = e.type,
                    title = e.title,
                    description = e.description,
                    startAt = e.startAt,
                    endAt = e.endAt,
                    allDay = e.allDay,
                    location = e.location,
                    recurrenceRule = e.recurrenceRule,
                    reminderMinutes = e.reminderMinutes,
                ),
            )
        }.getOrNull()
        if (updated != null) {
            calendarDao.upsert(
                CalendarEventEntity.fromDomain(updated.toDomain()).copy(syncState = SyncStates.SYNCED),
            )
            return
        }
        // PATCH 404 — запись на сервере не существует (создание не доехало): создаём заново.
        pushCalendarCreate(e)
    }

    private suspend fun pushContentPending() {
        for (m in contentDao.pending(SyncStates.SYNCED)) {
            val isDelete = m.deletedAt != null || m.syncState == SyncStates.PENDING_DELETE
            if (isDelete) {
                pushContentDelete(m)
                continue
            }
            if (m.syncState == SyncStates.PENDING_CREATE) {
                pushContentCreate(m)
                continue
            }
            pushContentUpdate(m)
        }
    }

    private suspend fun pushContentDelete(m: ContentMaterialEntity) {
        val resp = runCatching { api.deleteMaterial(m.id) }.getOrNull()
        if (resp == null || resp.isSuccessful || resp.code() == 404) {
            contentDao.deleteHard(m.id)
        }
    }

    private suspend fun pushContentCreate(m: ContentMaterialEntity) {
        val created = runCatching {
            api.createMaterial(
                // Стабильный ключ идемпотентности: повторный push не создаст дубль.
                idempotencyKey = "push-${m.id}",
                body = m.toCreateDto(),
            )
        }.getOrNull() ?: return
        contentDao.deleteHard(m.id)
        contentDao.upsert(
            ContentMaterialEntity.fromDomain(created.toDomain()).copy(syncState = SyncStates.SYNCED),
        )
    }

    private suspend fun pushContentUpdate(m: ContentMaterialEntity) {
        val updated = runCatching {
            api.patchMaterial(
                m.id,
                ContentMaterialUpdateDto(
                    type = m.type,
                    title = m.title,
                    preview = m.preview,
                    body = m.body,
                    fields = m.structuredDataJson.toJsonObjectOrNull(),
                ),
            )
        }.getOrNull()
        if (updated != null) {
            contentDao.upsert(
                ContentMaterialEntity.fromDomain(updated.toDomain()).copy(syncState = SyncStates.SYNCED),
            )
            return
        }
        // PATCH 404 — запись на сервере не существует: создаём заново.
        pushContentCreate(m)
    }

    // ------------------------------------------------------------------ //
    // Маппинги
    // ------------------------------------------------------------------ //

    private fun ContentMaterialEntity.toCreateDto() = ContentMaterialCreateDto(
        type = type,
        title = title,
        preview = preview,
        body = body,
        fields = structuredDataJson.toJsonObjectOrNull(),
        platforms = emptyList(),
    )

    private fun String.toJsonObjectOrNull(): JsonObject? = runCatching {
        json.parseToJsonElement(this) as? JsonObject
    }.getOrNull()

    private fun CalendarEventOutDto.toDomain() = ru.svoytil.v2.domain.model.CalendarEvent(
        id = id,
        type = runCatching { ru.svoytil.v2.domain.model.CalendarEventType.valueOf(type) }
            .getOrDefault(ru.svoytil.v2.domain.model.CalendarEventType.EVENT),
        title = title,
        description = description,
        allDay = allDay,
        startAt = startAt,
        endAt = endAt,
        location = location,
        recurrenceRule = recurrenceRule,
        reminderMinutes = reminderMinutes,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun ContentMaterialOutDto.toDomain() = ru.svoytil.v2.domain.model.ContentMaterial(
        id = id,
        type = runCatching { ru.svoytil.v2.domain.model.ContentMaterialType.valueOf(type) }
            .getOrDefault(ru.svoytil.v2.domain.model.ContentMaterialType.NEWS),
        status = runCatching { ru.svoytil.v2.domain.model.ContentStatus.valueOf(status) }
            .getOrDefault(ru.svoytil.v2.domain.model.ContentStatus.DRAFT),
        title = title,
        preview = preview,
        body = body,
        structuredDataJson = (fields ?: JsonObject(emptyMap())).toString(),
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
