package ru.svoytil.v2.service

import android.content.Context
import android.content.Intent
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import ru.svoytil.v2.domain.model.AssistantStatus
import javax.inject.Inject
import javax.inject.Singleton

/** Управление foreground service ассистента из ViewModel без прямого обращения к Context в UI. */
@Singleton
class AssistantController @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val status: StateFlow<AssistantStatus> = AssistantForegroundService.status
    val downloadProgress: StateFlow<Int> = AssistantForegroundService.downloadProgress

    /** Команды ассистента для UI (локальные кодовые фразы → навигация/звонок). */
    private val _actions = MutableSharedFlow<AssistantAction>(extraBufferCapacity = 16)
    val actions: SharedFlow<AssistantAction> = _actions

    fun start() {
        context.startForegroundService(Intent(context, AssistantForegroundService::class.java))
    }

    fun stop() {
        context.stopService(Intent(context, AssistantForegroundService::class.java))
    }

    internal fun emitAction(action: AssistantAction) {
        _actions.tryEmit(action)
    }
}
