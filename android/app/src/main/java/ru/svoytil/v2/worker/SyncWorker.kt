package ru.svoytil.v2.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.repository.SyncRepository

/**
 * Периодическая/разовая синхронизация: pull по курсорам + push очереди pending_changes (06 §3.3).
 */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val syncRepository: SyncRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val pull = syncRepository.pullAll()
        val push = syncRepository.pushPending()
        return when {
            pull is DomainResult.Error || push is DomainResult.Error -> Result.retry()
            else -> Result.success()
        }
    }

    companion object {
        const val NAME_PERIODIC = "sync_periodic"
        const val NAME_ONE_TIME = "sync_one_time"
    }
}
