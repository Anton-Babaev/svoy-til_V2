package ru.svoytil.v2.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import ru.svoytil.v2.data.local.db.entity.CalendarEventEntity

@Dao
interface CalendarDao {

    @Query("SELECT * FROM calendar_events WHERE deleted_at IS NULL ORDER BY start_at ASC")
    fun observeAll(): Flow<List<CalendarEventEntity>>

    @Query("SELECT * FROM calendar_events WHERE deleted_at IS NULL ORDER BY start_at ASC")
    suspend fun getAll(): List<CalendarEventEntity>

    @Query("SELECT * FROM calendar_events WHERE deleted_at IS NULL AND start_at >= :from ORDER BY start_at ASC")
    suspend fun getUpcoming(from: String): List<CalendarEventEntity>

    @Query(
        "SELECT * FROM calendar_events WHERE deleted_at IS NULL " +
            "AND start_at BETWEEN :from AND :to ORDER BY start_at ASC",
    )
    fun observeBetween(from: String, to: String): Flow<List<CalendarEventEntity>>

    @Query("SELECT * FROM calendar_events WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<CalendarEventEntity?>

    @Query("SELECT * FROM calendar_events WHERE deleted_at IS NULL AND sync_state != :synced")
    suspend fun pending(synced: String): List<CalendarEventEntity>

    @Upsert
    suspend fun upsert(event: CalendarEventEntity)

    @Upsert
    suspend fun upsertAll(events: List<CalendarEventEntity>)

    @Query("UPDATE calendar_events SET sync_state = :state WHERE id = :id")
    suspend fun updateSyncState(id: String, state: String)

    @Query("UPDATE calendar_events SET deleted_at = :ts, sync_state = :state WHERE id = :id")
    suspend fun softDelete(id: String, ts: String, state: String)

    /** Жёсткое удаление строки (после успешного push в sync). */
    @Query("DELETE FROM calendar_events WHERE id = :id")
    suspend fun deleteHard(id: String)
}
