package ru.svoytil.v2.data.repository

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ru.svoytil.v2.domain.model.AppUpdate
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.repository.UpdateRepository
import javax.inject.Inject
import javax.inject.Singleton

/** Состояние скачивания обновления (для UI). */
sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Downloading(
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateDownloadState

    data class Done(val apkPath: String) : UpdateDownloadState
    data class Error(val message: String) : UpdateDownloadState
}

/**
 * Скачивание APK в фоне, не привязанное к жизненному циклу экрана.
 *
 * Причина появления: раньше загрузка шла в `viewModelScope` (экран-scope) — уход со
 * страницы «Обновление» отменял её, а прогресса в байтах не было видно. Теперь
 * @Singleton-менеджер живёт всё время приложения, а экран лишь подписан на `state`.
 */
@Singleton
class UpdateDownloadManager @Inject constructor(
    private val updateRepository: UpdateRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val state: StateFlow<UpdateDownloadState> = _state.asStateFlow()

    /** Запустить скачивание (если уже идёт — игнорируем повторный вызов). */
    fun download(update: AppUpdate) {
        if (_state.value is UpdateDownloadState.Downloading) return
        scope.launch {
            // Сразу показываем начало (иначе пока идёт connect выглядит как «ничего не происходит»).
            _state.value = UpdateDownloadState.Downloading(0f, 0L, 0L)
            var lastEmitMs = 0L
            var lastLogPercent = -1
            when (val r = updateRepository.downloadApk(update) { downloaded, total ->
                val now = System.currentTimeMillis()
                // B-обновление: кадры не реже 50 мс (раньше 2%/100 мс — на быстром
                // соединении прогресс был невидим, сразу «Установить»).
                if (now - lastEmitMs < 50 && downloaded > 0 && (total <= 0 || downloaded < total)) {
                    return@downloadApk
                }
                lastEmitMs = now
                val frac = if (total > 0) downloaded.toFloat() / total else 0f
                _state.value = UpdateDownloadState.Downloading(frac, downloaded, total)
                if (total > 0) {
                    val p = (frac * 100).toInt().coerceIn(0, 100)
                    if (p / 20 != lastLogPercent / 20 || p >= 100) {
                        lastLogPercent = p
                        ru.svoytil.v2.util.AppLog.d("Update", "download $p% ($downloaded/$total)")
                    }
                }
            }) {
                is DomainResult.Success -> {
                    val verified = updateRepository.verifySha256(update)
                    val ok = (verified as? DomainResult.Success)?.data == true
                    ru.svoytil.v2.util.AppLog.d("Update", "download done, sha=$ok")
                    _state.value = if (ok) {
                        UpdateDownloadState.Done(updateRepository.getApkUri())
                    } else {
                        UpdateDownloadState.Error("Контрольная сумма SHA-256 не совпала")
                    }
                }
                is DomainResult.Error -> {
                    ru.svoytil.v2.util.AppLog.e("Update", "download failed: ${r.message}")
                    _state.value = UpdateDownloadState.Error(r.message ?: "Ошибка загрузки")
                }
            }
        }
    }

    /** Сбросить состояние (например, после установки). */
    fun reset() {
        _state.value = UpdateDownloadState.Idle
    }
}
