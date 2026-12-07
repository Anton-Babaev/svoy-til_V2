package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.domain.model.KdfParams
import ru.svoytil.v2.domain.model.StoredFile

/** Документ (метаданные + шифрблок; локальный путь для скачанного). */
@Entity(tableName = "stored_files")
data class StoredFileEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "original_name") val originalName: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "ciphertext_file_object_id") val ciphertextFileObjectId: String? = null,
    val iv: String? = null,
    val tag: String? = null,
    @ColumnInfo(name = "kdf_params") val kdfParamsJson: String? = null,
    val algorithm: String = "AES-256-GCM",
    val version: Int = 1,
    @ColumnInfo(name = "wrapped_key") val wrappedKey: String? = null,
    @ColumnInfo(name = "local_path") val localPath: String? = null,
    @ColumnInfo(name = "scope") val scope: String = "PERSONAL",
    @ColumnInfo(name = "created_at") val createdAt: String? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: String? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = SyncStates.SYNCED,
    @ColumnInfo(name = "deleted_at") val deletedAt: String? = null,
) {
    fun toDomain(kdf: KdfParams? = null) = StoredFile(
        id = id,
        originalName = originalName,
        mimeType = mimeType,
        sizeBytes = sizeBytes,
        ciphertextFileObjectId = ciphertextFileObjectId,
        iv = iv,
        tag = tag,
        kdfParams = kdf,
        algorithm = algorithm,
        version = version,
        wrappedKey = wrappedKey,
        localPath = localPath,
        scope = scope,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    companion object {
        fun fromDomain(f: StoredFile, kdfJson: String?) = StoredFileEntity(
            id = f.id,
            originalName = f.originalName,
            mimeType = f.mimeType,
            sizeBytes = f.sizeBytes,
            ciphertextFileObjectId = f.ciphertextFileObjectId,
            iv = f.iv,
            tag = f.tag,
            kdfParamsJson = kdfJson,
            algorithm = f.algorithm,
            version = f.version,
            wrappedKey = f.wrappedKey,
            localPath = f.localPath,
            scope = f.scope,
            createdAt = f.createdAt,
            updatedAt = f.updatedAt,
        )
    }
}
