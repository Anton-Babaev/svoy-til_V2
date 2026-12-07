package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.domain.model.Setting

/**
 * Настройка key→value. Ключи из глоссария:
 * wake_word, voice, pause, jokes, notifications, dark_theme (+ theme).
 */
@Entity(tableName = "settings")
data class SettingEntity(
    @PrimaryKey val key: String,
    val value: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = SyncStates.SYNCED,
) {
    fun toDomain() = Setting(key = key, value = value, updatedAt = updatedAt)

    companion object {
        fun fromDomain(s: Setting) = SettingEntity(
            key = s.key,
            value = s.value,
            updatedAt = s.updatedAt,
        )
    }
}
