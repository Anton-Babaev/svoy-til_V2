package ru.svoytil.v2.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.repository.UpdateRepository

/**
 * Обновление APK (06 §9): скачивание + проверка SHA-256 в фоне.
 * Установку инициирует пользователь (REQUEST_INSTALL_PACKAGES).
 */
@HiltWorker
class AppUpdateWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val updateRepository: UpdateRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val version = inputData.getString(KEY_VERSION) ?: return Result.failure()
        val sha256 = inputData.getString(KEY_SHA256) ?: return Result.failure()
        val current = updateRepository.checkForUpdate(applicationContext.packageManager
            .getPackageInfo(applicationContext.packageName, 0).versionName ?: "0")
        val update = when (current) {
            is DomainResult.Success -> current.data ?: return Result.success()
            is DomainResult.Error -> return Result.retry()
        }
        if (update.version != version) return Result.success()

        val download = updateRepository.downloadApk(update) { _, _ -> }
        if (download is DomainResult.Error) return Result.retry()
        val verified = updateRepository.verifySha256(update)
        return when (verified) {
            is DomainResult.Success -> if (verified.data) Result.success() else Result.failure()
            is DomainResult.Error -> Result.failure()
        }
    }

    companion object {
        const val KEY_VERSION = "version"
        const val KEY_SHA256 = "sha256"
    }
}
