package ru.svoytil.v2.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import ru.svoytil.v2.data.local.db.dao.MiscDao
import ru.svoytil.v2.data.local.db.entity.SettingEntity
import ru.svoytil.v2.data.remote.api.ApiService
import ru.svoytil.v2.data.remote.dto.SettingValueDto
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.model.Setting
import ru.svoytil.v2.domain.repository.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton

/** Ключи настроек (00 §4.17). */
object SettingKeys {
    const val WAKE_WORD = "wake_word"
    const val VOICE = "voice"
    const val PAUSE = "pause"
    const val JOKES = "jokes"
    const val NOTIFICATIONS = "notifications"
    const val DARK_THEME = "dark_theme"
    const val THEME = "theme"
}

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val api: ApiService,
    private val miscDao: MiscDao,
) : SettingsRepository {

    override fun observeSettings(): Flow<Map<String, Setting>> =
        miscDao.observeSettings().map { list -> list.associate { it.key to it.toDomain() } }

    override suspend fun getSetting(key: String): String? =
        miscDao.getSetting(key)?.value

    override suspend fun setSetting(key: String, value: String): DomainResult<Unit> {
        miscDao.upsertSetting(SettingEntity(key = key, value = value, updatedAt = nowIso()))
        return apiCall { api.putSetting(key, SettingValueDto(value = value)) }
    }

    override suspend fun sync(): DomainResult<Unit> =
        apiCall {
            val settings = api.getSettings()
            settings.forEach { (key, value) ->
                miscDao.upsertSetting(SettingEntity(key = key, value = value, updatedAt = nowIso()))
            }
        }
}
