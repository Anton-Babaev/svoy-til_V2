package ru.svoytil.v2.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.repository.SyncRepository

/** Отложенный push (реплей pending_changes) с экспоненциальным бэкоффом (06 §3.3). */
@HiltWorker
class PendingPushWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val syncRepository: SyncRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result =
        when (syncRepository.pushPending()) {
            is DomainResult.Error -> Result.retry()
            else -> Result.success()
        }
}
