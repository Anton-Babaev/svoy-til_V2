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
        val fileBytes: ByteArray
        var iv: String? = null
        var tag: String? = null
        if (storedFile.scope == "SHARED") {
            fileBytes = bytes
        } else {
            val encrypted = cryptoManager.encrypt(bytes)
            fileBytes = encrypted.ciphertext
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
                val content = if (file.scope == "PERSONAL" && file.iv != null && file.tag != null) {
                    cryptoManager.decrypt(
                        CryptoManager.EncryptedPayload(
                            iv = Base64.getUrlDecoder().decode(file.iv),
                            ciphertext = raw.dropLast(16).toByteArray(),
                            tag = Base64.getUrlDecoder().decode(file.tag),
                        ),
                    )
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
                        tag = meta.checksum,
                        createdAt = meta.createdAt,
                        updatedAt = meta.updatedAt,
                    ),
                )
            }
        }

    private companion object {
        const val TAG_BYTES = 16
    }
}
