package ru.svoytil.v2.domain.model

/**
 * Доменные модели — чистый Kotlin (без Android/Room/Retrofit-зависимостей).
 * Поля соответствуют контракту 04-API (camelCase) и таблицам 05/06.
 * Дата/время — строки ISO 8601 UTC.
 */

sealed interface DomainResult<out T> {
    data class Success<T>(val data: T) : DomainResult<T>
    data class Error(val message: String, val cause: Throwable? = null) : DomainResult<Nothing>
}

// ---------- auth / device ----------
data class Device(
    val id: String,
    val name: String,
    val platform: String = "ANDROID",
    val pushToken: String? = null,
    val publicKey: String? = null,
    val lastSeenAt: String? = null,
    val createdAt: String? = null,
)

data class RegisterResult(
    val deviceId: String,
    val token: String,
)

// ---------- contacts ----------
data class Contact(
    val id: String,
    val displayName: String,
    val photoFileObjectId: String? = null,
    val birthday: String? = null,
    val email: String? = null,
    val website: String? = null,
    val organization: String? = null,
    val note: String? = null,
    val phones: List<ContactPhone> = emptyList(),
    val createdAt: String? = null,
    val updatedAt: String? = null,
)

data class ContactPhone(
    val id: String? = null,
    val number: String,
    val normalizedNumber: String,
    val label: String? = null,
    val isPrimary: Boolean = false,
)

// ---------- calendar ----------
data class CalendarEvent(
    val id: String,
    val type: CalendarEventType,
    val title: String,
    val description: String? = null,
    val allDay: Boolean = false,
    val startAt: String? = null,
    val endAt: String? = null,
    val location: String? = null,
    val recurrenceRule: String? = null,
    val reminderMinutes: Int? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
)

// ---------- content ----------
data class ContentMaterial(
    val id: String,
    val type: ContentMaterialType,
    val status: ContentStatus,
    val title: String,
    val preview: String? = null,
    val body: String? = null,
    val structuredDataJson: String = "{}",
    val platforms: List<String> = emptyList(),
    val sourcePrompt: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
)

data class Approval(
    val id: String,
    val contentMaterialId: String,
    val decision: ApprovalDecision,
    val comment: String? = null,
    val decidedAt: String? = null,
)

data class Publication(
    val id: String,
    val contentMaterialId: String,
    val platform: PublicationPlatform,
    val status: PublicationStatus,
    val adaptedText: String? = null,
    val externalPostId: String? = null,
    val publishedAt: String? = null,
    val attemptCount: Int = 0,
)

data class ContentMedia(
    val id: String,
    val field: String,
    val name: String,
    val mimeType: String,
    val size: Long,
)

// ---------- secrets (zero-knowledge) ----------
data class KdfParams(
    val algorithm: String = "Argon2id",
    val iterations: Int = 3,
    val memoryKib: Int = 65536,
    val parallelism: Int = 4,
    val salt: String? = null,
)

data class Secret(
    val id: String,
    val ciphertext: String,
    val iv: String,
    val tag: String,
    val kdfParams: KdfParams,
    val algorithm: String = "AES-256-GCM",
    val version: Int = 1,
    val wrappedKey: String? = null,
    /** Локальное название (виден после расшифровки); на сервер не уходит. */
    val localLabel: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
)

// ---------- files (zero-knowledge) ----------
data class StoredFile(
    val id: String,
    val originalName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val ciphertextFileObjectId: String? = null,
    val iv: String? = null,
    val tag: String? = null,
    val kdfParams: KdfParams? = null,
    val algorithm: String = "AES-256-GCM",
    val version: Int = 1,
    val wrappedKey: String? = null,
    val localPath: String? = null,
    val scope: String = "PERSONAL",
    val createdAt: String? = null,
    val updatedAt: String? = null,
)

// ---------- conversations ----------
data class Conversation(
    val id: String,
    val title: String? = null,
    val deviceId: String? = null,
    val startedAt: String? = null,
    val lastMessageAt: String? = null,
)

data class Message(
    val id: String,
    val conversationId: String,
    val role: MessageRole,
    val content: String? = null,
    val attachments: List<Attachment> = emptyList(),
    val createdAt: String? = null,
)

data class Attachment(
    val id: String,
    val kind: AttachmentKind,
    val url: String? = null,
    val fileObjectId: String? = null,
    val fileName: String? = null,
    val mimeType: String? = null,
    val sizeBytes: Long? = null,
)

// ---------- memory ----------
data class MemoryEntry(
    val id: String,
    val kind: MemoryEntryKind,
    val content: String,
    val sourceConversationId: String? = null,
    val occurredAt: String? = null,
    val createdAt: String? = null,
)

// ---------- settings / sync / updates ----------
data class Setting(
    val key: String,
    val value: String,
    val updatedAt: String? = null,
)

data class SyncState(
    val entity: String,
    val cursor: String? = null,
    val lastSyncAt: String? = null,
)

data class PendingChange(
    val id: Long = 0,
    val entityType: String,
    val entityId: String?,
    val operation: SyncOperation,
    val payloadJson: String,
    val createdAt: String,
    val attemptCount: Int = 0,
)

data class FeatureRequest(
    val id: String,
    val category: FeatureRequestCategory,
    val title: String,
    val description: String,
    val status: String = "NEW",
    val draft: Boolean = true,
    val createdAt: String,
)

data class AppUpdate(
    val version: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long? = null,
    val changelog: String? = null,
    val releasedAt: String? = null,
)
