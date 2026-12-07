package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.domain.model.Contact

/** Контакт (импорт из телефонной книги). */
@Entity(tableName = "contacts", indices = [androidx.room.Index("display_name")])
data class ContactEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "photo_file_object_id") val photoFileObjectId: String? = null,
    val birthday: String? = null,
    val email: String? = null,
    val website: String? = null,
    val organization: String? = null,
    val note: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: String? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = SyncStates.SYNCED,
    @ColumnInfo(name = "deleted_at") val deletedAt: String? = null,
) {
    fun toDomain(phones: List<ru.svoytil.v2.domain.model.ContactPhone> = emptyList()) = Contact(
        id = id,
        displayName = displayName,
        photoFileObjectId = photoFileObjectId,
        birthday = birthday,
        email = email,
        website = website,
        organization = organization,
        note = note,
        phones = phones,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    companion object {
        fun fromDomain(c: Contact) = ContactEntity(
            id = c.id,
            displayName = c.displayName,
            photoFileObjectId = c.photoFileObjectId,
            birthday = c.birthday,
            email = c.email,
            website = c.website,
            organization = c.organization,
            note = c.note,
            createdAt = c.createdAt,
            updatedAt = c.updatedAt,
        )
    }
}
