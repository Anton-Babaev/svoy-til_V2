package ru.svoytil.v2.data.repository

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import ru.svoytil.v2.data.local.SyncStates
import ru.svoytil.v2.data.local.db.dao.MiscDao
import ru.svoytil.v2.data.local.db.entity.StoredFileEntity
import ru.svoytil.v2.data.remote.api.ApiService
import ru.svoytil.v2.data.remote.dto.RenameFileRequestDto
import ru.svoytil.v2.data.security.CryptoManager
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.model.StoredFile
import ru.svoytil.v2.domain.repository.FileRepository
import java.io.File
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FileRepositoryImpl @Inject constructor(
    private val api: ApiService,
    private val miscDao: MiscDao,
    private val cryptoManager: CryptoManager,
    @ApplicationContext private val context: Context,
) : FileRepository {

    override fun observeFiles(): Flow<List<StoredFile>> =
        miscDao.observeFiles().map { list -> list.map { it.toDomain() } }

    override suspend fun uploadFile(storedFile: StoredFile, bytes: ByteArray): DomainResult<Unit> {
        // Личные (PERSONAL) — шифруем на устройстве (нулевое разглашение);
        // общие (SHARED) — отправляем как есть (сервер хранит открытый файл).
        // B-К2: блоб = iv(12) || ciphertext || tag(16) — самодостаточный контейнер,
        // чтобы файл можно было расшифровать и на новом устройстве (без Room).
        val fileBytes: ByteArray
        var iv: String? = null
        var tag: String? = null
        if (storedFile.scope == "SHARED") {
            fileBytes = bytes
        } else {
            val encrypted = cryptoManager.encrypt(bytes)
            fileBytes = encrypted.iv + encrypted.ciphertext + encrypted.tag
            iv = Base64.getUrlEncoder().withoutPadding().encodeToString(encrypted.iv)
            tag = Base64.getUrlEncoder().withoutPadding().encodeToString(encrypted.tag)
        }
        val part = MultipartBody.Part.createFormData(
            "file",
            storedFile.originalName,
            fileBytes.toRequestBody("application/octet-stream".toMediaType()),
        )
        return apiCall {
            api.uploadFile(
                name = storedFile.originalName,
                file = part,
                scope = storedFile.scope.toRequestBody("text/plain".toMediaType()),
            )
        }.let { result ->
            when (result) {
                is DomainResult.Success -> {
                    val meta = result.data
                    miscDao.upsertFile(
                        StoredFileEntity(
                            id = meta.id,
                            originalName = meta.name,
                            mimeType = meta.mimeType ?: "application/octet-stream",
                            sizeBytes = meta.size,
                            iv = iv,
                            tag = tag,
                            scope = meta.scope ?: storedFile.scope,
                            createdAt = meta.createdAt,
                            updatedAt = meta.updatedAt,
                        ),
                    )
                    DomainResult.Success(Unit)
                }
                is DomainResult.Error -> result
            }
        }
    }

    override suspend fun renameFile(id: String, newName: String): DomainResult<Unit> {
        return apiCall { api.renameFile(id, RenameFileRequestDto(name = newName)) }.let { result ->
            when (result) {
                is DomainResult.Success -> {
                    val meta = result.data
                    miscDao.updateFileName(id, meta.name)
                    DomainResult.Success(Unit)
                }
                is DomainResult.Error -> result
            }
        }
    }

    override suspend fun downloadAndOpen(file: StoredFile): DomainResult<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val body = api.downloadFile(file.id)
                val raw = body.bytes()
                body.close()
                // Личные (PERSONAL) — расшифровать; общие (SHARED) — как есть.
                val content = if (file.scope == "PERSONAL") {
                    decryptPersonalBlob(raw, file)
                } else {
                    raw
                }
                // Сохранить во временный файл и открыть системным просмотрщиком.
                val dir = File(context.cacheDir, "view").apply { mkdirs() }
                val ext = file.mimeType.toExtension() ?: ""
                val target = File(dir, "view_${file.id}${ext}")
                target.writeBytes(content)
                val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", target)
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, file.mimeType)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                DomainResult.Success(Unit)
            } catch (e: Exception) {
                DomainResult.Error(e.message ?: "Не удалось открыть файл", e)
            }
        }

    /**
     * Расшифровка личного файла (B-К2).
     * Новый формат: iv(12) || ciphertext || tag(16) — самодостаточный блоб.
     * Старый формат (до фикса, блоб = ciphertext без tag): iv/tag из Room — работает
     * только на том же устройстве, где файл загружен.
     */
    private fun decryptPersonalBlob(raw: ByteArray, file: StoredFile): ByteArray {
        if (raw.size >= IV_BYTES + TAG_BYTES) {
            runCatching {
                return cryptoManager.decrypt(
                    CryptoManager.EncryptedPayload(
                        iv = raw.copyOfRange(0, IV_BYTES),
                        ciphertext = raw.copyOfRange(IV_BYTES, raw.size - TAG_BYTES),
                        tag = raw.copyOfRange(raw.size - TAG_BYTES, raw.size),
                    ),
                )
            }
        }
        val iv = file.iv
        val tag = file.tag
        if (iv != null && tag != null) {
            return cryptoManager.decrypt(
                CryptoManager.EncryptedPayload(
                    iv = Base64.getUrlDecoder().decode(iv),
                    ciphertext = raw,
                    tag = Base64.getUrlDecoder().decode(tag),
                ),
            )
        }
        throw IllegalStateException("Файл нельзя расшифровать (нет ключевых данных) — загрузите его заново")
    }

    private fun String?.toExtension(): String? = when (this?.lowercase()) {
        "image/jpeg", "image/jpg" -> ".jpg"
        "image/png" -> ".png"
        "image/webp" -> ".webp"
        "application/pdf" -> ".pdf"
        "application/msword" -> ".doc"
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> ".docx"
        "text/plain" -> ".txt"
        else -> null
    }

    override suspend fun deleteFile(id: String): DomainResult<Unit> {
        miscDao.softDeleteFile(id, nowIso(), SyncStates.PENDING_DELETE)
        return apiCall { api.deleteFile(id) }
    }

    override suspend fun sync(): DomainResult<Unit> =
        apiCall {
            val page = api.listFiles(limit = 100)
            page.items.forEach { meta ->
                miscDao.upsertFile(
                    StoredFileEntity(
                        id = meta.id,
                        originalName = meta.name,
                        mimeType = meta.mimeType ?: "application/octet-stream",
                        sizeBytes = meta.size,
                        // B-К2: iv/tag на сервере не хранятся — они внутри контейнера блоба.
                        // В Room их не подменяем (раньше сюда писали SHA-256 файла — баг).
                        iv = null,
                        tag = null,
                        scope = meta.scope ?: "PERSONAL",
                        createdAt = meta.createdAt,
                        updatedAt = meta.updatedAt,
                    ),
                )
            }
        }

    private companion object {
        const val IV_BYTES = 12   // GCM nonce
        const val TAG_BYTES = 16  // GCM tag
    }
}
