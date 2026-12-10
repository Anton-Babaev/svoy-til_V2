package ru.svoytil.v2.data.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import ru.svoytil.v2.domain.model.ThemeMode
import javax.inject.Inject
import javax.inject.Singleton

/**
 * DataStore Preferences — быстрые локальные настройки (тема, ассистент).
 * Синхронизируемые настройки (wake_word/voice/pause/...) — в Room (SettingsRepository).
 * Экземпляр DataStore предоставляется DataStoreModule.
 */
@Singleton
class PreferencesDataStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private object Keys {
        val THEME = stringPreferencesKey("theme")
        val ASSISTANT_ENABLED = booleanPreferencesKey("assistant_enabled")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val WAKE_WORD = stringPreferencesKey("wake_word")
        val FEATURE_DRAFT_TITLE = stringPreferencesKey("feature_draft_title")
        val FEATURE_DRAFT_DESCRIPTION = stringPreferencesKey("feature_draft_description")
        val DIAG_AUDIO = booleanPreferencesKey("diag_audio")
    }

    /** Трёхпозиционная тема (00 §10, решение 7). */
    val themeMode: Flow<ThemeMode> = dataStore.data.map { prefs ->
        runCatching { ThemeMode.valueOf(prefs[Keys.THEME] ?: ThemeMode.SYSTEM.name) }
            .getOrDefault(ThemeMode.SYSTEM)
    }

    val assistantEnabled: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[Keys.ASSISTANT_ENABLED] ?: false
    }

    /** Настраиваемое кодовое слово (по умолчанию «вениамин евгеньевич»). */
    val wakeWord: Flow<String> = dataStore.data.map { prefs ->
        prefs[Keys.WAKE_WORD] ?: "вениамин евгеньевич"
    }

    /** Диагностика: сохранять последнюю голосовую команду (WAV) для отчёта разработчику. */
    val diagAudioEnabled: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[Keys.DIAG_AUDIO] ?: false
    }

    suspend fun setDiagAudioEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.DIAG_AUDIO] = enabled }
    }

    suspend fun setTheme(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME] = mode.name }
    }

    suspend fun setAssistantEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ASSISTANT_ENABLED] = enabled }
    }

    suspend fun setWakeWord(word: String) {
        dataStore.edit { it[Keys.WAKE_WORD] = word }
    }

    suspend fun setDeviceId(id: String) {
        dataStore.edit { it[Keys.DEVICE_ID] = id }
    }

    /** Автосохранённый черновик заявки «Фичи» (заголовок). */
    val featureDraftTitle: Flow<String> = dataStore.data.map { prefs ->
        prefs[Keys.FEATURE_DRAFT_TITLE].orEmpty()
    }

    /** Автосохранённый черновик заявки «Фичи» (описание). */
    val featureDraftDescription: Flow<String> = dataStore.data.map { prefs ->
        prefs[Keys.FEATURE_DRAFT_DESCRIPTION].orEmpty()
    }

    suspend fun setFeatureDraftTitle(title: String) {
        dataStore.edit { it[Keys.FEATURE_DRAFT_TITLE] = title }
    }

    suspend fun setFeatureDraftDescription(description: String) {
        dataStore.edit { it[Keys.FEATURE_DRAFT_DESCRIPTION] = description }
    }

    suspend fun clearFeatureDraft() {
        dataStore.edit {
            it.remove(Keys.FEATURE_DRAFT_TITLE)
            it.remove(Keys.FEATURE_DRAFT_DESCRIPTION)
        }
    }

    /**
     * Черновик формы контента, привязанный к типу (NEWS/EVENT/...).
     * JSON-строка полей редактора; восстанавливается при повторном открытии того же типа,
     * сбрасывается после отправки.
     */
    suspend fun setContentDraft(type: String, json: String) {
        dataStore.edit { it[stringPreferencesKey("content_draft_$type")] = json }
    }

    suspend fun getContentDraft(type: String): String? =
        dataStore.data.first()[stringPreferencesKey("content_draft_$type")]

    suspend fun clearContentDraft(type: String) {
        dataStore.edit { it.remove(stringPreferencesKey("content_draft_$type")) }
    }
}
