package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.domain.model.ContentMaterial
import ru.svoytil.v2.domain.model.ContentMaterialType
import ru.svoytil.v2.domain.model.ContentStatus

/** Материал контента (контент-конвейер). */
@Entity(
    tableName = "content_materials",
    indices = [Index("status"), Index("type")],
)
data class ContentMaterialEntity(
    @PrimaryKey val id: String,
    val type: String,
    val status: String,
    val title: String,
    val preview: String? = null,
    val body: String? = null,
    @ColumnInfo(name = "structured_data") val structuredDataJson: String = "{}",
    @ColumnInfo(name = "source_prompt") val sourcePrompt: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: String? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = SyncStates.SYNCED,
    @ColumnInfo(name = "deleted_at") val deletedAt: String? = null,
) {
    fun toDomain() = ContentMaterial(
        id = id,
        type = runCatching { ContentMaterialType.valueOf(type) }.getOrDefault(ContentMaterialType.NEWS),
        status = runCatching { ContentStatus.valueOf(status) }.getOrDefault(ContentStatus.DRAFT),
        title = title,
        preview = preview,
        body = body,
        structuredDataJson = structuredDataJson,
        sourcePrompt = sourcePrompt,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    companion object {
        fun fromDomain(m: ContentMaterial) = ContentMaterialEntity(
            id = m.id,
            type = m.type.name,
            status = m.status.name,
            title = m.title,
            preview = m.preview,
            body = m.body,
            structuredDataJson = m.structuredDataJson,
            sourcePrompt = m.sourcePrompt,
            createdAt = m.createdAt,
            updatedAt = m.updatedAt,
        )
    }
}
