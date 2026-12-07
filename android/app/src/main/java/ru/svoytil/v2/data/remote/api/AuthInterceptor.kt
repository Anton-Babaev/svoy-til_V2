package ru.svoytil.v2.data.remote.api

import okhttp3.Interceptor
import okhttp3.Response
import ru.svoytil.v2.data.security.TokenStorage
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Добавляет заголовок `Authorization: Bearer <device_token>` к каждому запросу.
 * Токен хранится в EncryptedSharedPreferences (TokenStorage), не в открытом виде.
 */
@Singleton
class AuthInterceptor @Inject constructor(
    private val tokenStorage: TokenStorage,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val token = tokenStorage.deviceToken()
        val request = if (token.isNullOrBlank()) {
            chain.request()
        } else {
            chain.request().newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        }
        return chain.proceed(request)
    }
}
