package ru.svoytil.v2.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import ru.svoytil.v2.data.local.db.entity.ApprovalEntity
import ru.svoytil.v2.data.local.db.entity.ContentMaterialEntity
import ru.svoytil.v2.data.local.db.entity.PublicationEntity

@Dao
interface ContentDao {

    // ---- content materials ----
    @Query("SELECT * FROM content_materials WHERE deleted_at IS NULL ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<ContentMaterialEntity>>

    @Query(
        "SELECT * FROM content_materials WHERE deleted_at IS NULL AND status = :status " +
            "ORDER BY updated_at DESC",
    )
    fun observeByStatus(status: String): Flow<List<ContentMaterialEntity>>

    @Query(
        "SELECT COUNT(*) FROM content_materials " +
            "WHERE deleted_at IS NULL AND status = 'ON_APPROVAL'",
    )
    fun observeOnApprovalCount(): Flow<Int>

    @Query("SELECT * FROM content_materials WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<ContentMaterialEntity?>

    @Query("SELECT * FROM content_materials WHERE deleted_at IS NULL AND sync_state != :synced")
    suspend fun pending(synced: String): List<ContentMaterialEntity>

    @Upsert
    suspend fun upsert(material: ContentMaterialEntity)

    @Upsert
    suspend fun upsertAll(materials: List<ContentMaterialEntity>)

    @Query("UPDATE content_materials SET status = :status, sync_state = :syncState WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, syncState: String)

    @Query("UPDATE content_materials SET deleted_at = :ts, sync_state = :state WHERE id = :id")
    suspend fun softDelete(id: String, ts: String, state: String)

    /** Жёсткое удаление строки (после успешного push в sync). */
    @Query("DELETE FROM content_materials WHERE id = :id")
    suspend fun deleteHard(id: String)

    // ---- approvals ----
    @Query("SELECT * FROM approvals WHERE content_material_id = :materialId ORDER BY decided_at DESC")
    fun observeApprovalsFor(materialId: String): Flow<List<ApprovalEntity>>

    @Query("SELECT * FROM approvals ORDER BY decided_at DESC")
    fun observeAllApprovals(): Flow<List<ApprovalEntity>>

    @Upsert
    suspend fun upsertApproval(approval: ApprovalEntity)

    @Upsert
    suspend fun upsertApprovals(approvals: List<ApprovalEntity>)

    // ---- publications ----
    @Query("SELECT * FROM publications WHERE content_material_id = :materialId")
    fun observePublications(materialId: String): Flow<List<PublicationEntity>>

    @Upsert
    suspend fun upsertPublication(publication: PublicationEntity)

    @Upsert
    suspend fun upsertPublications(publications: List<PublicationEntity>)
}
