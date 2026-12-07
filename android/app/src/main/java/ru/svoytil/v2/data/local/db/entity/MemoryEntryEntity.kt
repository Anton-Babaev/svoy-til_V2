package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.domain.model.MemoryEntry
import ru.svoytil.v2.domain.model.MemoryEntryKind

/** Запись долговременной памяти (DAILY_SUMMARY/FACT/AGREEMENT). */
@Entity(
    tableName = "memory_entries",
    indices = [Index("kind"), Index("occurred_at")],
)
data class MemoryEntryEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val content: String,
    @ColumnInfo(name = "source_conversation_id") val sourceConversationId: String? = null,
    @ColumnInfo(name = "occurred_at") val occurredAt: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = SyncStates.SYNCED,
    @ColumnInfo(name = "deleted_at") val deletedAt: String? = null,
) {
    fun toDomain() = MemoryEntry(
        id = id,
        kind = runCatching { MemoryEntryKind.valueOf(kind) }.getOrDefault(MemoryEntryKind.FACT),
        content = content,
        sourceConversationId = sourceConversationId,
        occurredAt = occurredAt,
        createdAt = createdAt,
    )

    companion object {
        fun fromDomain(m: MemoryEntry) = MemoryEntryEntity(
            id = m.id,
            kind = m.kind.name,
            content = m.content,
            sourceConversationId = m.sourceConversationId,
            occurredAt = m.occurredAt,
            createdAt = m.createdAt,
        )
    }
}
