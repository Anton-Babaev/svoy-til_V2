package ru.svoytil.v2.service

import ru.svoytil.v2.ui.navigation.Route

/**
 * Команды ассистента для UI (B-П1: локальные кодовые фразы).
 * FGS распознал фразу офлайн → эмитит действие → MainActivity выполняет навигацию/звонок.
 */
sealed interface AssistantAction {
    /** Открыть экран приложения. */
    data class Navigate(val route: Route) : AssistantAction

    /** Позвонить контакту (ACTION_DIAL — без разрешения CALL_PHONE). */
    data class Dial(val phoneNumber: String) : AssistantAction
}
