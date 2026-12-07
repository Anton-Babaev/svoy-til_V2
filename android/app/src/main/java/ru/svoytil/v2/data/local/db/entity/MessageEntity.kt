package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.domain.model.Message
import ru.svoytil.v2.domain.model.MessageRole

/** Сообщение диалога (role: USER/ASSISTANT/SYSTEM). */
@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversation_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("conversation_id")],
)
data class MessageEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "conversation_id") val conversationId: String,
    val role: String,
    val content: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = SyncStates.SYNCED,
) {
    fun toDomain(attachments: List<ru.svoytil.v2.domain.model.Attachment> = emptyList()) = Message(
        id = id,
        conversationId = conversationId,
        role = runCatching { MessageRole.valueOf(role) }.getOrDefault(MessageRole.USER),
        content = content,
        attachments = attachments,
        createdAt = createdAt,
    )

    companion object {
        fun fromDomain(m: Message) = MessageEntity(
            id = m.id,
            conversationId = m.conversationId,
            role = m.role.name,
            content = m.content,
            createdAt = m.createdAt,
        )
    }
}
