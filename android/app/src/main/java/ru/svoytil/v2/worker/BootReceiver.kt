package ru.svoytil.v2.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager

/**
 * Автостарт после перезагрузки / обновления APK (06 §4.3).
 * На Android 12+ прямой запуск FGS из BOOT_COMPLETED ограничен — планируем WorkManager.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            -> {
                SyncScheduler.enqueueOneTime(context)
                // TODO: проверка настройки ассистента и запуск FGS через воркер
                // (см. 06 §4.3 — зависит от OEM/исключения батареи).
            }
        }
    }
}
