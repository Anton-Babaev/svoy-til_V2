package ru.svoytil.v2.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import ru.svoytil.v2.data.local.db.entity.PendingChangeEntity
import ru.svoytil.v2.data.local.db.entity.SyncStateEntity

@Dao
interface SyncDao {

    @Query("SELECT * FROM sync_state WHERE entity = :entity LIMIT 1")
    suspend fun getSyncState(entity: String): SyncStateEntity?

    @Query("SELECT * FROM sync_state")
    suspend fun allSyncStates(): List<SyncStateEntity>

    @Upsert
    suspend fun upsertSyncState(state: SyncStateEntity)

    @Query("SELECT * FROM pending_changes ORDER BY created_at ASC")
    fun observePending(): Flow<List<PendingChangeEntity>>

    @Query("SELECT * FROM pending_changes ORDER BY created_at ASC")
    suspend fun getPending(): List<PendingChangeEntity>

    @Insert
    suspend fun insertPending(change: PendingChangeEntity): Long

    @Query("DELETE FROM pending_changes WHERE id = :id")
    suspend fun deletePending(id: Long)

    @Query("UPDATE pending_changes SET attempt_count = attempt_count + 1 WHERE id = :id")
    suspend fun incrementAttempt(id: Long)
}
