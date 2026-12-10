package ru.svoytil.v2

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import ru.svoytil.v2.worker.SyncScheduler
import javax.inject.Inject

/**
 * Точка входа приложения: Hilt + кастомный WorkManager (HiltWorkerFactory).
 * Без дефолтного инициализатора WorkManager (см. AndroidManifest).
 */
@HiltAndroidApp
class SvoyTilApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        // Периодическая синхронизация (pull по курсорам) каждые 15 минут при сети.
        SyncScheduler.enqueuePeriodic(this)
        // «Чёрный ящик»: лог событий для экрана «Диагностика».
        ru.svoytil.v2.util.AppLog.init(this)
    }
}
