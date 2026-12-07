package ru.svoytil.v2.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.data.local.db.dao.CalendarDao
import ru.svoytil.v2.data.local.db.entity.CalendarEventEntity
import ru.svoytil.v2.data.remote.api.ApiService
import ru.svoytil.v2.data.remote.dto.CalendarEventCreateDto
import ru.svoytil.v2.data.remote.dto.CalendarEventOutDto
import ru.svoytil.v2.data.remote.dto.CalendarEventUpdateDto
import ru.svoytil.v2.domain.model.CalendarEvent
import ru.svoytil.v2.domain.model.CalendarEventType
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.repository.CalendarRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CalendarRepositoryImpl @Inject constructor(
    private val api: ApiService,
    private val calendarDao: CalendarDao,
) : CalendarRepository {

    override fun observeEvents(from: String?, to: String?): Flow<List<CalendarEvent>> {
        val flow = if (from != null && to != null) {
            calendarDao.observeBetween(from, to)
        } else {
            calendarDao.observeAll()
        }
        return flow.map { list -> list.map { it.toDomain() } }
    }

    override fun observeEvent(id: String): Flow<CalendarEvent?> =
        calendarDao.observeById(id).map { it?.toDomain() }

    override suspend fun createEvent(event: CalendarEvent): DomainResult<Unit> {
        calendarDao.upsert(CalendarEventEntity.fromDomain(event).copy(syncState = SyncStates.PENDING_CREATE))
        val remote = apiCall {
            api.createEvent(
                CalendarEventCreateDto(
                    type = event.type.name,
                    title = event.title,
                    description = event.description,
                    startAt = event.startAt ?: nowIso(),
                    endAt = event.endAt,
                    allDay = event.allDay,
                    location = event.location,
                    recurrenceRule = event.recurrenceRule,
                    reminderMinutes = event.reminderMinutes,
                ),
            )
        }
        if (remote is DomainResult.Success) {
            calendarDao.updateSyncState(event.id, SyncStates.SYNCED)
        }
        return remote.asUnit()
    }

    override suspend fun updateEvent(event: CalendarEvent): DomainResult<Unit> {
        calendarDao.upsert(CalendarEventEntity.fromDomain(event).copy(syncState = SyncStates.PENDING_UPDATE))
        val remote = apiCall {
            api.patchEvent(
                event.id,
                CalendarEventUpdateDto(
                    type = event.type.name,
                    title = event.title,
                    description = event.description,
                    startAt = event.startAt,
                    endAt = event.endAt,
                    allDay = event.allDay,
                    location = event.location,
                    recurrenceRule = event.recurrenceRule,
                    reminderMinutes = event.reminderMinutes,
                ),
            )
        }
        if (remote is DomainResult.Success) {
            calendarDao.updateSyncState(event.id, SyncStates.SYNCED)
        }
        return remote.asUnit()
    }

    override suspend fun deleteEvent(id: String): DomainResult<Unit> {
        calendarDao.softDelete(id, nowIso(), SyncStates.PENDING_DELETE)
        return apiCall { api.deleteEvent(id) }
    }

    override suspend fun sync(): DomainResult<Unit> =
        apiCall {
            val page = api.listEvents(limit = 100)
            calendarDao.upsertAll(page.items.map { CalendarEventEntity.fromDomain(it.toDomain()) })
        }

    private fun CalendarEventOutDto.toDomain() = CalendarEvent(
        id = id,
        type = runCatching { CalendarEventType.valueOf(type) }.getOrDefault(CalendarEventType.EVENT),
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
}
