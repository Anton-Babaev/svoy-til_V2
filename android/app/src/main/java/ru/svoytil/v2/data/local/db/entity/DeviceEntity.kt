package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.domain.model.Device

/** Зарегистрированное устройство (00 §4.2). */
@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val platform: String = "ANDROID",
    @ColumnInfo(name = "push_token") val pushToken: String? = null,
    @ColumnInfo(name = "public_key") val publicKey: String? = null,
    @ColumnInfo(name = "last_seen_at") val lastSeenAt: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = SyncStates.SYNCED,
    @ColumnInfo(name = "deleted_at") val deletedAt: String? = null,
) {
    fun toDomain() = Device(
        id = id,
        name = name,
        platform = platform,
        pushToken = pushToken,
        publicKey = publicKey,
        lastSeenAt = lastSeenAt,
        createdAt = createdAt,
    )

    companion object {
        fun fromDomain(d: Device) = DeviceEntity(
            id = d.id,
            name = d.name,
            platform = d.platform,
            pushToken = d.pushToken,
            publicKey = d.publicKey,
            lastSeenAt = d.lastSeenAt,
            createdAt = d.createdAt,
        )
    }
}
