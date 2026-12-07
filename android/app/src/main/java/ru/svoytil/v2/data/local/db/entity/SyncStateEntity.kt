package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import ru.svoytil.v2.domain.model.SyncState

/** Состояние синхронизации: курсор и время последней синхронизации по сущности (06 §3.1). */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val entity: String,
    val cursor: String? = null,
    @ColumnInfo(name = "last_sync_at") val lastSyncAt: String? = null,
) {
    fun toDomain() = SyncState(entity = entity, cursor = cursor, lastSyncAt = lastSyncAt)

    companion object {
        fun fromDomain(s: SyncState) = SyncStateEntity(
            entity = s.entity,
            cursor = s.cursor,
            lastSyncAt = s.lastSyncAt,
        )
    }
}
