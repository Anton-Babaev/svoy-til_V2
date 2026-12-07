package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.domain.model.Conversation

/** Диалог с ассистентом. */
@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String? = null,
    @ColumnInfo(name = "device_id") val deviceId: String? = null,
    @ColumnInfo(name = "started_at") val startedAt: String? = null,
    @ColumnInfo(name = "last_message_at") val lastMessageAt: String? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = SyncStates.SYNCED,
    @ColumnInfo(name = "deleted_at") val deletedAt: String? = null,
) {
    fun toDomain() = Conversation(
        id = id,
        title = title,
        deviceId = deviceId,
        startedAt = startedAt,
        lastMessageAt = lastMessageAt,
    )

    companion object {
        fun fromDomain(c: Conversation) = ConversationEntity(
            id = c.id,
            title = c.title,
            deviceId = c.deviceId,
            startedAt = c.startedAt,
            lastMessageAt = c.lastMessageAt,
        )
    }
}
