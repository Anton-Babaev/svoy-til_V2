package ru.svoytil.v2.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import ru.svoytil.v2.data.datastore.PreferencesDataStore
import ru.svoytil.v2.data.local.db.dao.MiscDao
import ru.svoytil.v2.data.local.db.entity.DeviceEntity
import ru.svoytil.v2.data.remote.api.ApiService
import ru.svoytil.v2.data.remote.dto.DeviceOutDto
import ru.svoytil.v2.data.remote.dto.RegisterRequestDto
import ru.svoytil.v2.data.security.TokenStorage
import ru.svoytil.v2.domain.model.Device
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.model.RegisterResult
import ru.svoytil.v2.domain.repository.AuthRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val api: ApiService,
    private val tokenStorage: TokenStorage,
    private val preferencesDataStore: PreferencesDataStore,
    private val miscDao: MiscDao,
) : AuthRepository {

    override suspend fun isRegistered(): Boolean = tokenStorage.deviceToken() != null

    override suspend fun register(
        registrationCode: String,
        deviceName: String?,
    ): DomainResult<RegisterResult> =
        apiCall {
            api.register(RegisterRequestDto(name = deviceName, registrationCode = registrationCode))
        }.let { result ->
            when (result) {
                is DomainResult.Success -> {
                    saveToken(result.data.deviceId, result.data.token)
                    // Детали устройства получаем отдельно через /auth/me.
                    me()
                    DomainResult.Success(RegisterResult(result.data.deviceId, result.data.token))
                }
                is DomainResult.Error -> result
            }
        }

    override suspend fun rotate(): DomainResult<RegisterResult> =
        apiCall { api.rotate() }.let { result ->
            when (result) {
                is DomainResult.Success -> {
                    saveToken(result.data.deviceId, result.data.token)
                    DomainResult.Success(RegisterResult(result.data.deviceId, result.data.token))
                }
                is DomainResult.Error -> result
            }
        }

    override suspend fun me(): DomainResult<Device> =
        apiCall { api.me() }.let { result ->
            when (result) {
                is DomainResult.Success -> {
                    val device = result.data.toDomain()
                    miscDao.upsertDevice(DeviceEntity.fromDomain(device))
                    DomainResult.Success(device)
                }
                is DomainResult.Error -> result
            }
        }

    override fun observeDevice(): Flow<Device?> =
        miscDao.observeDevice().map { it?.toDomain() }

    private suspend fun saveToken(deviceId: String, token: String) {
        tokenStorage.saveDeviceToken(token)
        tokenStorage.saveDeviceId(deviceId)
        preferencesDataStore.setDeviceId(deviceId)
    }

    private fun DeviceOutDto.toDomain() = Device(
        id = id,
        name = name ?: "Android",
        platform = "ANDROID",
        pushToken = pushToken,
        lastSeenAt = lastSeenAt,
        createdAt = createdAt,
    )
}
