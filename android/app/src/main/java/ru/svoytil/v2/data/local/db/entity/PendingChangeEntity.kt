package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import ru.svoytil.v2.domain.model.PendingChange
import ru.svoytil.v2.domain.model.SyncOperation

/** Локальная очередь отложенных изменений (outbox на устройстве, 06 §3.1). */
@Entity(
    tableName = "pending_changes",
    indices = [Index("entity_type"), Index("entity_id")],
)
data class PendingChangeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "entity_type") val entityType: String,
    @ColumnInfo(name = "entity_id") val entityId: String?,
    val operation: String,
    @ColumnInfo(name = "payload") val payloadJson: String,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "attempt_count") val attemptCount: Int = 0,
) {
    fun toDomain() = PendingChange(
        id = id,
        entityType = entityType,
        entityId = entityId,
        operation = runCatching { SyncOperation.valueOf(operation) }.getOrDefault(SyncOperation.CREATE),
        payloadJson = payloadJson,
        createdAt = createdAt,
        attemptCount = attemptCount,
    )

    companion object {
        fun fromDomain(p: PendingChange) = PendingChangeEntity(
            id = p.id,
            entityType = p.entityType,
            entityId = p.entityId,
            operation = p.operation.name,
            payloadJson = p.payloadJson,
            createdAt = p.createdAt,
            attemptCount = p.attemptCount,
        )
    }
}
