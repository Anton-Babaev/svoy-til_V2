package ru.svoytil.v2.domain.repository

import kotlinx.coroutines.flow.Flow
import ru.svoytil.v2.domain.model.AppUpdate
import ru.svoytil.v2.domain.model.Approval
import ru.svoytil.v2.domain.model.CalendarEvent
import ru.svoytil.v2.domain.model.Contact
import ru.svoytil.v2.domain.model.ContentMaterial
import ru.svoytil.v2.domain.model.ContentMedia
import ru.svoytil.v2.domain.model.Conversation
import ru.svoytil.v2.domain.model.Device
import ru.svoytil.v2.domain.model.FeatureRequest
import ru.svoytil.v2.domain.model.FeatureRequestCategory
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.model.MemoryEntry
import ru.svoytil.v2.domain.model.Message
import ru.svoytil.v2.domain.model.Publication
import ru.svoytil.v2.domain.model.RegisterResult
import ru.svoytil.v2.domain.model.Secret
import ru.svoytil.v2.domain.model.Setting
import ru.svoytil.v2.domain.model.StoredFile

/**
 * Порты домена (инверсия зависимостей): data-слой реализует эти интерфейсы.
 * UI/ViewModel зависят только от интерфейсов, а не от Room/Retrofit.
 */

interface AuthRepository {
    suspend fun isRegistered(): Boolean
    suspend fun register(registrationCode: String, deviceName: String? = null): DomainResult<RegisterResult>
    suspend fun rotate(): DomainResult<RegisterResult>
    suspend fun me(): DomainResult<Device>
    fun observeDevice(): Flow<Device?>
}

interface ContactRepository {
    fun observeContacts(): Flow<List<Contact>>
    fun observeContact(id: String): Flow<Contact?>
    fun readPhoneBook(): List<Contact>
    suspend fun importFromPhoneBook(): DomainResult<Unit>
    suspend fun importContacts(contacts: List<Contact>): DomainResult<Unit>
    suspend fun deleteContact(id: String): DomainResult<Unit>
    suspend fun updateContactPhoto(id: String, photoPath: String?): DomainResult<Unit>
    suspend fun updateContactDetails(
        id: String,
        displayName: String,
        website: String?,
        birthday: String?,
        note: String?,
    ): DomainResult<Unit>
    suspend fun sync(): DomainResult<Unit>
}

interface CalendarRepository {
    fun observeEvents(from: String?, to: String?): Flow<List<CalendarEvent>>
    fun observeEvent(id: String): Flow<CalendarEvent?>
    suspend fun createEvent(event: CalendarEvent): DomainResult<Unit>
    suspend fun updateEvent(event: CalendarEvent): DomainResult<Unit>
    suspend fun deleteEvent(id: String): DomainResult<Unit>
    suspend fun sync(): DomainResult<Unit>
}

interface ContentRepository {
    fun observeMaterials(status: ru.svoytil.v2.domain.model.ContentStatus? = null): Flow<List<ContentMaterial>>
    fun observeMaterial(id: String): Flow<ContentMaterial?>
    fun observeOnApprovalCount(): Flow<Int>
    fun observeApprovals(): Flow<List<Approval>>
    fun observePublications(materialId: String): Flow<List<Publication>>
    suspend fun createMaterial(material: ContentMaterial): DomainResult<Unit>
    suspend fun createAndSubmit(material: ContentMaterial): DomainResult<Unit>
    suspend fun updateMaterial(material: ContentMaterial): DomainResult<Unit>
    suspend fun generateWithLlm(material: ContentMaterial): DomainResult<Unit>
    suspend fun decideApproval(materialId: String, decision: ru.svoytil.v2.domain.model.ApprovalDecision): DomainResult<Unit>
    suspend fun publish(materialId: String, platforms: List<ru.svoytil.v2.domain.model.PublicationPlatform>): DomainResult<Unit>
    suspend fun uploadContentMedia(materialId: String, field: String, fileName: String, bytes: ByteArray, mime: String): DomainResult<Unit>
    suspend fun listContentMedia(materialId: String): DomainResult<List<ContentMedia>>
    suspend fun downloadContentMedia(materialId: String, mediaId: String): DomainResult<ByteArray>
    suspend fun sync(): DomainResult<Unit>
}

interface SecretRepository {
    fun observeSecrets(): Flow<List<Secret>>
    fun observeSecret(id: String): Flow<Secret?>
    suspend fun saveSecret(secret: Secret): DomainResult<Unit>
    suspend fun deleteSecret(id: String): DomainResult<Unit>
    suspend fun sync(): DomainResult<Unit>
}

interface FileRepository {
    fun observeFiles(): Flow<List<StoredFile>>
    suspend fun uploadFile(file: StoredFile, bytes: ByteArray): DomainResult<Unit>
    suspend fun renameFile(id: String, newName: String): DomainResult<Unit>
    suspend fun downloadAndOpen(file: StoredFile): DomainResult<Unit>
    suspend fun deleteFile(id: String): DomainResult<Unit>
    suspend fun sync(): DomainResult<Unit>
}

interface ConversationRepository {
    fun observeConversations(): Flow<List<Conversation>>
    fun observeMessages(conversationId: String): Flow<List<Message>>
    suspend fun sendMessage(conversationId: String, content: String): DomainResult<Message>
    suspend fun sendAudio(conversationId: String, wavBytes: ByteArray): DomainResult<Message>
    /** Только распознавание (SpeechKit с пунктуацией) для диктовки в чате. */
    suspend fun transcribe(wavBytes: ByteArray): DomainResult<String>

    /** Извлечение текста из документа на сервере (docx/pdf/xlsx/…). */
    suspend fun readFile(fileName: String, bytes: ByteArray): DomainResult<String>
    /** Одноразовый сигнал: после «отправь на генерацию» — перейти на согласование. */
    fun observeApprovalTrigger(): Flow<Boolean>
    suspend fun clearConversation(conversationId: String)
    suspend fun sync(): DomainResult<Unit>
}

interface MemoryRepository {
    fun observeEntries(): Flow<List<MemoryEntry>>
    suspend fun sync(): DomainResult<Unit>
}

interface SettingsRepository {
    fun observeSettings(): Flow<Map<String, Setting>>
    suspend fun getSetting(key: String): String?
    suspend fun setSetting(key: String, value: String): DomainResult<Unit>
    suspend fun sync(): DomainResult<Unit>
}

interface UpdateRepository {
    suspend fun checkForUpdate(currentVersion: String): DomainResult<AppUpdate?>
    suspend fun downloadApk(update: AppUpdate, onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit): DomainResult<Unit>
    suspend fun verifySha256(update: AppUpdate): DomainResult<Boolean>
    fun getApkUri(): String
}

interface SyncRepository {
    suspend fun pullAll(): DomainResult<Unit>
    suspend fun pushPending(): DomainResult<Unit>
}

interface FeatureRepository {
    suspend fun list(): DomainResult<List<FeatureRequest>>
    suspend fun submit(category: FeatureRequestCategory, title: String, description: String?): DomainResult<Unit>
    suspend fun update(id: String, title: String, description: String?, status: String?): DomainResult<Unit>
    suspend fun delete(id: String): DomainResult<Unit>
}
