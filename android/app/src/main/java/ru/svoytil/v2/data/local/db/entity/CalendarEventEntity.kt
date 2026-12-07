package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.domain.model.CalendarEvent
import ru.svoytil.v2.domain.model.CalendarEventType

/** Событие календаря (типы EVENT/TASK/REMINDER/BIRTHDAY). */
@Entity(
    tableName = "calendar_events",
    indices = [Index("start_at"), Index("type")],
)
data class CalendarEventEntity(
    @PrimaryKey val id: String,
    val type: String,
    val title: String,
    val description: String? = null,
    @ColumnInfo(name = "all_day") val allDay: Boolean = false,
    @ColumnInfo(name = "start_at") val startAt: String? = null,
    @ColumnInfo(name = "end_at") val endAt: String? = null,
    val location: String? = null,
    @ColumnInfo(name = "recurrence_rule") val recurrenceRule: String? = null,
    @ColumnInfo(name = "reminder_minutes") val reminderMinutes: Int? = null,
    @ColumnInfo(name = "created_at") val createdAt: String? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: String? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = SyncStates.SYNCED,
    @ColumnInfo(name = "deleted_at") val deletedAt: String? = null,
) {
    fun toDomain() = CalendarEvent(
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

    companion object {
        fun fromDomain(e: CalendarEvent) = CalendarEventEntity(
            id = e.id,
            type = e.type.name,
            title = e.title,
            description = e.description,
            allDay = e.allDay,
            startAt = e.startAt,
            endAt = e.endAt,
            location = e.location,
            recurrenceRule = e.recurrenceRule,
            reminderMinutes = e.reminderMinutes,
            createdAt = e.createdAt,
            updatedAt = e.updatedAt,
        )
    }
}
