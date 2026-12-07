package ru.svoytil.v2.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import ru.svoytil.v2.data.local.db.entity.DeviceEntity
import ru.svoytil.v2.data.local.db.entity.MemoryEntryEntity
import ru.svoytil.v2.data.local.db.entity.SecretEntity
import ru.svoytil.v2.data.local.db.entity.SettingEntity
import ru.svoytil.v2.data.local.db.entity.StoredFileEntity

@Dao
interface MiscDao {

    // ---- secrets ----
    @Query("SELECT * FROM secrets WHERE deleted_at IS NULL ORDER BY created_at DESC")
    fun observeSecrets(): Flow<List<SecretEntity>>

    @Query("SELECT * FROM secrets WHERE id = :id LIMIT 1")
    fun observeSecret(id: String): Flow<SecretEntity?>

    /** sync_state живого секрета; null — секрет удалён или отсутствует. */
    @Query("SELECT sync_state FROM secrets WHERE id = :id AND deleted_at IS NULL LIMIT 1")
    suspend fun secretSyncState(id: String): String?

    @Upsert
    suspend fun upsertSecret(secret: SecretEntity)

    @Query("UPDATE secrets SET deleted_at = :ts, sync_state = :state WHERE id = :id")
    suspend fun softDeleteSecret(id: String, ts: String, state: String)

    // ---- files ----
    @Query("SELECT * FROM stored_files WHERE deleted_at IS NULL ORDER BY created_at DESC")
    fun observeFiles(): Flow<List<StoredFileEntity>>

    @Upsert
    suspend fun upsertFile(file: StoredFileEntity)

    @Query("UPDATE stored_files SET original_name = :name WHERE id = :id")
    suspend fun updateFileName(id: String, name: String)

    @Query("UPDATE stored_files SET deleted_at = :ts, sync_state = :state WHERE id = :id")
    suspend fun softDeleteFile(id: String, ts: String, state: String)

    // ---- memory ----
    @Query("SELECT * FROM memory_entries WHERE deleted_at IS NULL ORDER BY occurred_at DESC")
    fun observeMemory(): Flow<List<MemoryEntryEntity>>

    @Upsert
    suspend fun upsertMemory(entry: MemoryEntryEntity)

    @Upsert
    suspend fun upsertMemoryAll(entries: List<MemoryEntryEntity>)

    // ---- settings ----
    @Query("SELECT * FROM settings")
    fun observeSettings(): Flow<List<SettingEntity>>

    @Query("SELECT * FROM settings WHERE key = :key LIMIT 1")
    suspend fun getSetting(key: String): SettingEntity?

    @Upsert
    suspend fun upsertSetting(setting: SettingEntity)

    // ---- device ----
    @Query("SELECT * FROM devices LIMIT 1")
    fun observeDevice(): Flow<DeviceEntity?>

    @Query("SELECT * FROM devices LIMIT 1")
    suspend fun getDevice(): DeviceEntity?

    @Upsert
    suspend fun upsertDevice(device: DeviceEntity)
}
