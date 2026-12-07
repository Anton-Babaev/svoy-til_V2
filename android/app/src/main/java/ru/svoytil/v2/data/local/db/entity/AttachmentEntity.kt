package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import ru.svoytil.v2.domain.model.Attachment
import ru.svoytil.v2.domain.model.AttachmentKind

/** Вложение сообщения (LINK/FILE). */
@Entity(
    tableName = "attachments",
    foreignKeys = [
        ForeignKey(
            entity = MessageEntity::class,
            parentColumns = ["id"],
            childColumns = ["message_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("message_id")],
)
data class AttachmentEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "message_id") val messageId: String,
    val kind: String,
    val url: String? = null,
    @ColumnInfo(name = "file_object_id") val fileObjectId: String? = null,
    @ColumnInfo(name = "file_name") val fileName: String? = null,
    @ColumnInfo(name = "mime_type") val mimeType: String? = null,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long? = null,
) {
    fun toDomain() = Attachment(
        id = id,
        kind = runCatching { AttachmentKind.valueOf(kind) }.getOrDefault(AttachmentKind.LINK),
        url = url,
        fileObjectId = fileObjectId,
        fileName = fileName,
        mimeType = mimeType,
        sizeBytes = sizeBytes,
    )

    companion object {
        fun fromDomain(messageId: String, a: Attachment) = AttachmentEntity(
            id = a.id,
            messageId = messageId,
            kind = a.kind.name,
            url = a.url,
            fileObjectId = a.fileObjectId,
            fileName = a.fileName,
            mimeType = a.mimeType,
            sizeBytes = a.sizeBytes,
        )
    }
}
