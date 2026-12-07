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
import ru.svoytil.v2.domain.model.ContactPhone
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
        //    Формат слепка: id|имя|телефон;телефон — id нужен для стабильности при восстановлении.
        val plain = contacts.joinToString("\n") { c ->
            c.id + "|" + c.displayName + "|" + c.phones.joinToString(";") { it.number }
        }
        val encrypted = cryptoManager.encrypt(plain.toByteArray())
        // B-К1: tag — отдельное поле CryptoManager.EncryptedPayload (не хвост ciphertext);
        // base64url без padding — сервер принимает именно такой формат.
        val iv = Base64.getUrlEncoder().withoutPadding().encodeToString(encrypted.iv)
        val ciphertext = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(encrypted.ciphertext)
        val tag = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(encrypted.tag)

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
                    // B-К1: восстановление из бэкапа (было TODO): расшифровать → распарсить → в Room.
                    val backup = r.data
                    val restored = runCatching {
                        val plain = cryptoManager.decrypt(
                            CryptoManager.EncryptedPayload(
                                iv = Base64.getUrlDecoder().decode(backup.iv),
                                ciphertext = Base64.getUrlDecoder().decode(backup.ciphertext),
                                tag = Base64.getUrlDecoder().decode(backup.tag),
                            ),
                        ).toString(Charsets.UTF_8)
                        parseBackup(plain)
                    }.getOrNull()
                    if (restored == null) {
                        DomainResult.Error("Не удалось расшифровать бэкап контактов", null)
                    } else {
                        contactDao.upsertAll(restored.map { ContactEntity.fromDomain(it) })
                        contactDao.upsertPhones(
                            restored.flatMap { c -> c.phones.map { ContactPhoneEntity.fromDomain(c.id, it) } },
                        )
                        DomainResult.Success(Unit)
                    }
                }
                is DomainResult.Error -> {
                    // 404 = бэкапа ещё нет — это нормальное состояние, а не ошибка синка.
                    val cause = r.cause
                    if (cause is retrofit2.HttpException && cause.code() == 404) {
                        DomainResult.Success(Unit)
                    } else {
                        r
                    }
                }
            }
        }

    /** Разбор слепка «id|имя|тел;тел» (см. importContacts) обратно в контакты. */
    private fun parseBackup(plain: String): List<Contact> =
        plain.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val parts = line.split("|", limit = 3)
                if (parts.size < 3) return@mapNotNull null
                val (id, name, phonesRaw) = parts
                Contact(
                    id = id,
                    displayName = name,
                    phones = phonesRaw.split(";")
                        .filter { it.isNotBlank() }
                        .mapIndexed { index, number ->
                            ContactPhone(
                                number = number,
                                normalizedNumber = contactsImporter.normalizeNumber(number),
                                label = null,
                                isPrimary = index == 0,
                            )
                        },
                )
            }
            .toList()
}
