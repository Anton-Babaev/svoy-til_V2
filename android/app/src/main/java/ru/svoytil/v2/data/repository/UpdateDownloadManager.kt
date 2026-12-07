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
            var lastEmitPercent = -1
            var lastEmitMs = 0L
            when (val r = updateRepository.downloadApk(update) { downloaded, total ->
                val now = System.currentTimeMillis()
                if (total > 0) {
                    val frac = downloaded.toFloat() / total
                    val percent = (frac * 100).toInt().coerceIn(0, 100)
                    val isFinal = downloaded >= total
                    // Эмитим кадр каждые 2% прогресса, но не чаще 100 мс + обязательный первый/финальный.
                    val step2 = percent / 2 != lastEmitPercent / 2
                    if (isFinal || lastEmitPercent == -1 || (step2 && now - lastEmitMs >= 100)) {
                        lastEmitPercent = percent
                        lastEmitMs = now
                        _state.value = UpdateDownloadState.Downloading(frac, downloaded, total)
                    }
                } else {
                    // Размер неизвестен (частая причина «прогресса нет») — показываем байты, ~10/сек.
                    if (lastEmitPercent == -1 || now - lastEmitMs >= 100) {
                        lastEmitPercent = 0
                        lastEmitMs = now
                        _state.value = UpdateDownloadState.Downloading(0f, downloaded, 0L)
                    }
                }
            }) {
                is DomainResult.Success -> {
                    val verified = updateRepository.verifySha256(update)
                    val ok = (verified as? DomainResult.Success)?.data == true
                    _state.value = if (ok) {
                        UpdateDownloadState.Done(updateRepository.getApkUri())
                    } else {
                        UpdateDownloadState.Error("Контрольная сумма SHA-256 не совпала")
                    }
                }
                is DomainResult.Error ->
                    _state.value = UpdateDownloadState.Error(r.message ?: "Ошибка загрузки")
            }
        }
    }

    /** Сбросить состояние (например, после установки). */
    fun reset() {
        _state.value = UpdateDownloadState.Idle
    }
}
