package ru.svoytil.v2.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import ru.svoytil.v2.data.local.db.dao.ConversationDao
import ru.svoytil.v2.data.local.db.entity.ConversationEntity
import ru.svoytil.v2.data.local.db.entity.MessageEntity
import ru.svoytil.v2.data.remote.api.ApiService
import ru.svoytil.v2.data.remote.dto.CommandRequestDto
import ru.svoytil.v2.domain.model.Conversation
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.model.Message
import ru.svoytil.v2.domain.model.MessageRole
import ru.svoytil.v2.domain.repository.ConversationRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ConversationRepositoryImpl @Inject constructor(
    private val api: ApiService,
    private val conversationDao: ConversationDao,
) : ConversationRepository {

    private val _approvalTrigger = MutableSharedFlow<Boolean>()
    override fun observeApprovalTrigger(): Flow<Boolean> = _approvalTrigger

    // Серверный id активного диалога (чтобы ИИ помнил историю между сообщениями).
    private var remoteConversationId: String? = null

    override suspend fun clearConversation(conversationId: String) {
        conversationDao.clearMessages(conversationId)
        remoteConversationId = null
    }

    override fun observeConversations(): Flow<List<Conversation>> =
        conversationDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeMessages(conversationId: String): Flow<List<Message>> =
        conversationDao.observeMessages(conversationId).flatMapLatest { messages ->
            flow {
                emit(
                    messages.map { m ->
                        m.toDomain(conversationDao.attachmentsFor(m.id).map { it.toDomain() })
                    },
                )
            }
        }

    override suspend fun sendMessage(conversationId: String, content: String): DomainResult<Message> {
        // Локальный диалог обязан существовать до вставки сообщения (MessageEntity → FK на conversations).
        conversationDao.upsertConversation(
            ConversationEntity(id = conversationId, startedAt = nowIso()),
        )
        // Optimistic: показываем сообщение пользователя сразу.
        conversationDao.upsertMessage(
            MessageEntity(
                id = newUuid(),
                conversationId = conversationId,
                role = MessageRole.USER.name,
                content = content,
                createdAt = nowIso(),
            ),
        )

        // Продолжаем активный серверный диалог (помним id), чтобы ИИ видел историю.
        val rid = remoteConversationId

        return apiCall {
            api.command(CommandRequestDto(text = content, conversationId = rid))
        }.let { result ->
            when (result) {
                is DomainResult.Success -> {
                    val resp = result.data
                    remoteConversationId = resp.conversationId  // запоминаем серверный id
                    // Кладём ответ в тот же диалог, который видит UI (иначе ответ «теряется»).
                    val storeId = conversationId
                    val assistant = MessageEntity(
                        id = newUuid(),
                        conversationId = storeId,
                        role = MessageRole.ASSISTANT.name,
                        content = resp.reply,
                        createdAt = nowIso(),
                    )
                    conversationDao.upsertMessage(assistant)
                    conversationDao.upsertConversation(
                        ConversationEntity(id = resp.conversationId, startedAt = nowIso()),
                    )
                    // «отправь на генерацию» → сообщаем UI перейти на согласование.
                    if (resp.actions.any { a -> a.toString().contains("navigate_to_approval") }) {
                        _approvalTrigger.emit(true)
                    }
                    DomainResult.Success(assistant.toDomain())
                }
                is DomainResult.Error -> result
            }
        }
    }

    /** Только распознавание (SpeechKit, с пунктуацией) — диктовка в чате. */
    override suspend fun transcribe(wavBytes: ByteArray): DomainResult<String> {
        val part = MultipartBody.Part.createFormData(
            "file",
            "voice.wav",
            wavBytes.toRequestBody("audio/wav".toMediaType()),
        )
        return apiCall {
            api.transcribe(part)
        }.let { result ->
            when (result) {
                is DomainResult.Success -> DomainResult.Success(result.data.text)
                is DomainResult.Error -> result
            }
        }
    }

    /** Извлечение текста из документа на сервере (docx/pdf/xlsx/pptx/odt/txt). */
    override suspend fun readFile(fileName: String, bytes: ByteArray): DomainResult<String> {
        val part = MultipartBody.Part.createFormData(
            "file",
            fileName.ifBlank { "document" },
            bytes.toRequestBody("application/octet-stream".toMediaType()),
        )
        return apiCall {
            api.readFile(part)
        }.let { result ->
            when (result) {
                is DomainResult.Success -> DomainResult.Success(result.data.text)
                is DomainResult.Error -> result
            }
        }
    }

    override suspend fun sendAudio(conversationId: String, wavBytes: ByteArray): DomainResult<Message> {
        conversationDao.upsertConversation(
            ConversationEntity(id = conversationId, startedAt = nowIso()),
        )
        val part = MultipartBody.Part.createFormData(
            "file",
            "voice.wav",
            wavBytes.toRequestBody("audio/wav".toMediaType()),
        )
        return apiCall {
            api.audio(part)
        }.let { result ->
            when (result) {
                is DomainResult.Success -> {
                    val resp = result.data
                    val storeId = conversationId
                    // Транскрибированный текст пользователя.
                    conversationDao.upsertMessage(
                        MessageEntity(
                            id = newUuid(),
                            conversationId = storeId,
                            role = MessageRole.USER.name,
                            content = resp.text,
                            createdAt = nowIso(),
                        ),
                    )
                    val assistant = MessageEntity(
                        id = newUuid(),
                        conversationId = storeId,
                        role = MessageRole.ASSISTANT.name,
                        content = resp.reply,
                        createdAt = nowIso(),
                    )
                    conversationDao.upsertMessage(assistant)
                    conversationDao.upsertConversation(
                        ConversationEntity(id = resp.conversationId, startedAt = nowIso()),
                    )
                    DomainResult.Success(assistant.toDomain())
                }
                is DomainResult.Error -> result
            }
        }
    }

    override suspend fun sync(): DomainResult<Unit> =
        apiCall {
            val conversations = api.listConversations(limit = 100)
            conversationDao.upsertConversations(
                conversations.items.map { c ->
                    ConversationEntity(
                        id = c.id,
                        title = c.summary,
                        startedAt = c.startedAt,
                        lastMessageAt = c.endedAt,
                    )
                },
            )
            conversations.items.forEach { c ->
                val messages = api.listMessages(c.id, limit = 200)
                conversationDao.upsertMessages(
                    messages.items.map { m ->
                        MessageEntity(
                            id = m.id,
                            conversationId = c.id,
                            role = m.role,
                            content = m.content,
                            createdAt = m.createdAt,
                        )
                    },
                )
            }
        }
}
