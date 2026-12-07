package ru.svoytil.v2.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.data.local.db.dao.ContactDao
import ru.svoytil.v2.data.local.db.entity.ContactEntity
import ru.svoytil.v2.data.local.db.entity.ContactPhoneEntity
import ru.svoytil.v2.data.remote.api.ApiService
import ru.svoytil.v2.data.remote.dto.ContactBackupUpsertDto
import ru.svoytil.v2.data.security.CryptoManager
import ru.svoytil.v2.domain.model.Contact
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.repository.ContactRepository
import ru.svoytil.v2.util.ContactsImporter
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Контакты в v2 — zero-knowledge: на сервере только шифрблок через POST/GET/DELETE contacts/backup.
 * Локально контакты хранятся в Room (расшифрованными) для отображения в UI.
 */
@Singleton
class ContactRepositoryImpl @Inject constructor(
    private val api: ApiService,
    private val contactDao: ContactDao,
    private val contactsImporter: ContactsImporter,
    private val cryptoManager: CryptoManager,
) : ContactRepository {

    override fun observeContacts(): Flow<List<Contact>> =
        contactDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeContact(id: String): Flow<Contact?> =
        contactDao.observeById(id).flatMapLatest { entity ->
            flow {
                emit(entity?.toDomain(contactDao.phonesFor(id).map { it.toDomain() }))
            }
        }

    override fun readPhoneBook(): List<Contact> = contactsImporter.readContacts()

    override suspend fun importFromPhoneBook(): DomainResult<Unit> =
        importContacts(contactsImporter.readContacts())

    override suspend fun importContacts(contacts: List<Contact>): DomainResult<Unit> {
        if (contacts.isEmpty()) return DomainResult.Success(Unit)

        // 1) Optimistic: сохраняем локально для немедленного отображения.
        contactDao.upsertAll(contacts.map { ContactEntity.fromDomain(it) })
        contactDao.upsertPhones(contacts.flatMap { c -> c.phones.map { ContactPhoneEntity.fromDomain(c.id, it) } })

        // 2) Zero-knowledge: шифруем слепок и отправляем только шифрблок на сервер.
        val plain = contacts.joinToString("\n") { c ->
            c.displayName + "|" + c.phones.joinToString(";") { it.number }
        }
        val encrypted = cryptoManager.encrypt(plain.toByteArray())
        val iv = Base64.getUrlEncoder().withoutPadding().encodeToString(encrypted.iv)
        val ciphertext = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(encrypted.ciphertext.dropLast(TAG_BYTES).toByteArray())
        val tag = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(encrypted.ciphertext.takeLast(TAG_BYTES).toByteArray())

        return apiCall {
            api.upsertContactsBackup(
                ContactBackupUpsertDto(ciphertext = ciphertext, iv = iv, tag = tag),
            )
        }.let { r -> if (r is DomainResult.Success) DomainResult.Success(Unit) else DomainResult.Error((r as DomainResult.Error).message) }
    }

    override suspend fun deleteContact(id: String): DomainResult<Unit> {
        // Удаление отдельного контакта — только локально (сервер хранит единый шифрблок).
        contactDao.softDelete(id, nowIso(), SyncStates.SYNCED)
        return DomainResult.Success(Unit)
    }

    override suspend fun updateContactPhoto(id: String, photoPath: String?): DomainResult<Unit> {
        contactDao.updatePhoto(id, photoPath)
        return DomainResult.Success(Unit)
    }

    override suspend fun updateContactDetails(
        id: String,
        displayName: String,
        website: String?,
        birthday: String?,
        note: String?,
    ): DomainResult<Unit> {
        contactDao.updateDetails(id, displayName, website, birthday, note)
        return DomainResult.Success(Unit)
    }

    override suspend fun sync(): DomainResult<Unit> =
        apiCall { api.getContactsBackup() }.let { r ->
            when (r) {
                is DomainResult.Success -> {
                    // TODO: расшифровать шифрблок (AES-256-GCM) и upsert-ить контакты в Room.
                    DomainResult.Success(Unit)
                }
                is DomainResult.Error -> r
            }
        }

    private companion object {
        const val TAG_BYTES = 16
    }
}
