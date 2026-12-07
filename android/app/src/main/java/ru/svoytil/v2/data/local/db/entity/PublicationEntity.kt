package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import ru.svoytil.v2.domain.model.Publication
import ru.svoytil.v2.domain.model.PublicationPlatform
import ru.svoytil.v2.domain.model.PublicationStatus

/** Публикация материала на площадке. */
@Entity(
    tableName = "publications",
    indices = [Index("content_material_id"), Index("platform")],
)
data class PublicationEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "content_material_id") val contentMaterialId: String,
    val platform: String,
    val status: String,
    @ColumnInfo(name = "adapted_text") val adaptedText: String? = null,
    @ColumnInfo(name = "external_post_id") val externalPostId: String? = null,
    @ColumnInfo(name = "published_at") val publishedAt: String? = null,
    @ColumnInfo(name = "attempt_count") val attemptCount: Int = 0,
) {
    fun toDomain() = Publication(
        id = id,
        contentMaterialId = contentMaterialId,
        platform = runCatching { PublicationPlatform.valueOf(platform) }.getOrDefault(PublicationPlatform.SITE),
        status = runCatching { PublicationStatus.valueOf(status) }.getOrDefault(PublicationStatus.PENDING),
        adaptedText = adaptedText,
        externalPostId = externalPostId,
        publishedAt = publishedAt,
        attemptCount = attemptCount,
    )

    companion object {
        fun fromDomain(p: Publication) = PublicationEntity(
            id = p.id,
            contentMaterialId = p.contentMaterialId,
            platform = p.platform.name,
            status = p.status.name,
            adaptedText = p.adaptedText,
            externalPostId = p.externalPostId,
            publishedAt = p.publishedAt,
            attemptCount = p.attemptCount,
        )
    }
}
