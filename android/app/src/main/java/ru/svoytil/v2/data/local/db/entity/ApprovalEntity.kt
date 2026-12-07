package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import ru.svoytil.v2.domain.model.Approval
import ru.svoytil.v2.domain.model.ApprovalDecision

/** Решение по согласованию (APPROVE/REJECT). */
@Entity(
    tableName = "approvals",
    indices = [Index("content_material_id")],
)
data class ApprovalEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "content_material_id") val contentMaterialId: String,
    val decision: String,
    val comment: String? = null,
    @ColumnInfo(name = "device_id") val deviceId: String? = null,
    @ColumnInfo(name = "decided_at") val decidedAt: String? = null,
) {
    fun toDomain() = Approval(
        id = id,
        contentMaterialId = contentMaterialId,
        decision = runCatching { ApprovalDecision.valueOf(decision) }.getOrDefault(ApprovalDecision.APPROVE),
        comment = comment,
        decidedAt = decidedAt,
    )

    companion object {
        fun fromDomain(a: Approval) = ApprovalEntity(
            id = a.id,
            contentMaterialId = a.contentMaterialId,
            decision = a.decision.name,
            comment = a.comment,
            decidedAt = a.decidedAt,
        )
    }
}
