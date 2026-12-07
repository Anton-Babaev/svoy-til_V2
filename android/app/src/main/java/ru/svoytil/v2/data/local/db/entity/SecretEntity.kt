package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.domain.model.KdfParams
import ru.svoytil.v2.domain.model.Secret

/**
 * Секрет (нулевое разглашение): на сервере и в БД — только шифрблок.
 * local_label — локальное название, видно после расшифровки, серверу не передаётся.
 */
@Entity(tableName = "secrets")
data class SecretEntity(
    @PrimaryKey val id: String,
    val ciphertext: String,
    val iv: String,
    val tag: String,
    @ColumnInfo(name = "kdf_params") val kdfParamsJson: String,
    val algorithm: String = "AES-256-GCM",
    val version: Int = 1,
    @ColumnInfo(name = "wrapped_key") val wrappedKey: String? = null,
    @ColumnInfo(name = "local_label") val localLabel: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: String? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = SyncStates.SYNCED,
    @ColumnInfo(name = "deleted_at") val deletedAt: String? = null,
) {
    fun toDomain(kdf: KdfParams = KdfParams()) = Secret(
        id = id,
        ciphertext = ciphertext,
        iv = iv,
        tag = tag,
        kdfParams = kdf,
        algorithm = algorithm,
        version = version,
        wrappedKey = wrappedKey,
        localLabel = localLabel,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    companion object {
        fun fromDomain(s: Secret, kdfJson: String) = SecretEntity(
            id = s.id,
            ciphertext = s.ciphertext,
            iv = s.iv,
            tag = s.tag,
            kdfParamsJson = kdfJson,
            algorithm = s.algorithm,
            version = s.version,
            wrappedKey = s.wrappedKey,
            localLabel = s.localLabel,
            createdAt = s.createdAt,
            updatedAt = s.updatedAt,
        )
    }
}
