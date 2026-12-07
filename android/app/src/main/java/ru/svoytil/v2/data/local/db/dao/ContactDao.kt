package ru.svoytil.v2.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import ru.svoytil.v2.data.local.db.entity.ContactEntity
import ru.svoytil.v2.data.local.db.entity.ContactPhoneEntity

@Dao
interface ContactDao {

    @Query("SELECT * FROM contacts WHERE deleted_at IS NULL ORDER BY display_name ASC")
    fun observeAll(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<ContactEntity?>

    @Query("SELECT * FROM contact_phones WHERE contact_id = :contactId")
    fun observePhones(contactId: String): Flow<List<ContactPhoneEntity>>

    @Query("SELECT * FROM contact_phones WHERE contact_id = :contactId")
    suspend fun phonesFor(contactId: String): List<ContactPhoneEntity>

    @Query("SELECT * FROM contacts WHERE deleted_at IS NULL AND sync_state != :synced")
    suspend fun pending(synced: String): List<ContactEntity>

    @Upsert
    suspend fun upsert(contact: ContactEntity)

    @Upsert
    suspend fun upsertAll(contacts: List<ContactEntity>)

    @Upsert
    suspend fun upsertPhones(phones: List<ContactPhoneEntity>)

    @Query("DELETE FROM contact_phones WHERE contact_id = :contactId")
    suspend fun deletePhones(contactId: String)

    @Query("UPDATE contacts SET deleted_at = :ts, sync_state = :state WHERE id = :id")
    suspend fun softDelete(id: String, ts: String, state: String)

    @Query("UPDATE contacts SET photo_file_object_id = :photo WHERE id = :id")
    suspend fun updatePhoto(id: String, photo: String?)

    @Query(
        "UPDATE contacts SET display_name = :displayName, website = :website, " +
            "birthday = :birthday, note = :note WHERE id = :id",
    )
    suspend fun updateDetails(
        id: String,
        displayName: String,
        website: String?,
        birthday: String?,
        note: String?,
    )
}
