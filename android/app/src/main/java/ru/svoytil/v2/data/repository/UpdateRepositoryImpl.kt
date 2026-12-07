package ru.svoytil.v2.data.repository

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import ru.svoytil.v2.BuildConfig
import ru.svoytil.v2.data.remote.api.ApiService
import ru.svoytil.v2.domain.model.AppUpdate
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.repository.UpdateRepository
import ru.svoytil.v2.util.Sha256
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * AppUpdater (06 §9). Контракт v2: только GET updates/latest (без отдельного эндпоинта скачивания),
 * поэтому APK скачивается напрямую по apk_url из ответа.
 */
@Singleton
class UpdateRepositoryImpl @Inject constructor(
    private val api: ApiService,
    private val client: OkHttpClient,
    @ApplicationContext private val context: Context,
) : UpdateRepository {

    private val apkDir: File by lazy {
        File(context.filesDir, "apk").apply { mkdirs() }
    }
    private val apkFile: File by lazy { File(apkDir, "update.apk") }

    override suspend fun checkForUpdate(currentVersion: String): DomainResult<AppUpdate?> =
        apiCall {
            val dto = api.latestUpdate()
            // Сравниваем versionCode (числа), а не строки версий — иначе debug-суффикс
            // («2.0.0-debug») никогда не совпадёт и обновление предлагается вечно.
            if (dto.latestAppVersionCode > BuildConfig.VERSION_CODE) dto.toDomain() else null
        }

    override suspend fun downloadApk(update: AppUpdate, onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit): DomainResult<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(update.apkUrl).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val body = response.body ?: throw IOException("Пустой ответ")
                    val total = body.contentLength()
                    var downloaded = 0L
                    body.byteStream().use { input ->
                        apkFile.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                onProgress(downloaded, total)
                            }
                        }
                    }
                }
                DomainResult.Success(Unit)
            } catch (e: Exception) {
                apkFile.delete()
                DomainResult.Error(e.message ?: "Ошибка загрузки APK", e)
            }
        }

    override suspend fun verifySha256(update: AppUpdate): DomainResult<Boolean> =
        withContext(Dispatchers.IO) {
            try {
                DomainResult.Success(Sha256.of(apkFile).equals(update.sha256, ignoreCase = true))
            } catch (e: Exception) {
                DomainResult.Error(e.message ?: "Ошибка проверки SHA-256", e)
            }
        }

    override fun getApkUri(): String = apkFile.absolutePath

    private fun ru.svoytil.v2.data.remote.dto.UpdatesLatestOutDto.toDomain() = AppUpdate(
        version = latestAppVersionName,
        apkUrl = apkUrl,
        sha256 = apkSha256,
        changelog = releaseNotes,
    )
}
