package ru.svoytil.v2.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import ru.svoytil.v2.data.local.db.entity.AttachmentEntity
import ru.svoytil.v2.data.local.db.entity.ConversationEntity
import ru.svoytil.v2.data.local.db.entity.MessageEntity

@Dao
interface ConversationDao {

    @Query("SELECT * FROM conversations WHERE deleted_at IS NULL ORDER BY last_message_at DESC")
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<ConversationEntity?>

    @Query("SELECT * FROM messages WHERE conversation_id = :conversationId ORDER BY created_at ASC")
    fun observeMessages(conversationId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM attachments WHERE message_id = :messageId")
    suspend fun attachmentsFor(messageId: String): List<AttachmentEntity>

    @Upsert
    suspend fun upsertConversation(conversation: ConversationEntity)

    @Upsert
    suspend fun upsertConversations(conversations: List<ConversationEntity>)

    @Upsert
    suspend fun upsertMessage(message: MessageEntity)

    @Upsert
    suspend fun upsertMessages(messages: List<MessageEntity>)

    @Query("DELETE FROM messages WHERE conversation_id = :conversationId")
    suspend fun clearMessages(conversationId: String)

    @Upsert
    suspend fun upsertAttachment(attachment: AttachmentEntity)

    @Upsert
    suspend fun upsertAttachments(attachments: List<AttachmentEntity>)
}
