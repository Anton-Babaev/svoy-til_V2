package ru.svoytil.v2.data.repository

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import ru.svoytil.v2.data.local.db.dao.CalendarDao
import ru.svoytil.v2.data.local.db.dao.ContentDao
import ru.svoytil.v2.data.local.db.dao.MiscDao
import ru.svoytil.v2.data.local.db.dao.SyncDao
import ru.svoytil.v2.data.local.db.entity.CalendarEventEntity
import ru.svoytil.v2.data.local.db.entity.ContentMaterialEntity
import ru.svoytil.v2.data.local.db.entity.MemoryEntryEntity
import ru.svoytil.v2.data.local.db.entity.SyncStateEntity
import ru.svoytil.v2.data.remote.api.ApiService
import ru.svoytil.v2.data.remote.dto.CalendarEventOutDto
import ru.svoytil.v2.data.remote.dto.ContentMaterialOutDto
import ru.svoytil.v2.data.remote.dto.MemoryEntryOutDto
import ru.svoytil.v2.data.remote.dto.SyncAckRequestDto
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.repository.SyncRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Курсорная синхронизация v2: GET sync?entity=&cursor=&limit= → {items, next_cursor},
 * затем POST sync/ack для подтверждения курсора. Push выполняется напрямую ресурсными
 * эндпоинтами (репозитории), отдельного sync/push нет.
 */
@Singleton
class SyncRepositoryImpl @Inject constructor(
    private val api: ApiService,
    private val syncDao: SyncDao,
    private val calendarDao: CalendarDao,
    private val contentDao: ContentDao,
    private val miscDao: MiscDao,
    private val json: Json,
) : SyncRepository {

    private val pullableEntities = listOf("calendar", "content", "memory")

    override suspend fun pullAll(): DomainResult<Unit> =
        apiCall {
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

    override suspend fun pushPending(): DomainResult<Unit> =
        // Push идёт напрямую через ресурсные эндпоинты (см. репозитории); отдельного batch-push нет.
        DomainResult.Success(Unit)

    private suspend fun applyPull(entity: String, items: List<JsonElement>) {
        when (entity) {
            "calendar" ->
                decodeList<CalendarEventOutDto>(items).forEach { dto ->
                    calendarDao.upsert(CalendarEventEntity.fromDomain(dto.toDomain()))
                }
            "content" ->
                decodeList<ContentMaterialOutDto>(items).forEach { dto ->
                    contentDao.upsert(ContentMaterialEntity.fromDomain(dto.toDomain()))
                }
            "memory" ->
                decodeList<MemoryEntryOutDto>(items).forEach { dto ->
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

    private inline fun <reified T> decodeList(items: List<JsonElement>): List<T> =
        json.decodeFromString(JsonArray(items).toString())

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
        structuredDataJson = (fields ?: kotlinx.serialization.json.JsonObject(emptyMap())).toString(),
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
