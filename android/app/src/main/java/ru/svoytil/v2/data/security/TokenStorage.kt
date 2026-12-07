package ru.svoytil.v2.data.security

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Хранение секретов/токена через EncryptedSharedPreferences (06 §8).
 * device_token НЕ хранится в открытом виде.
 */
@Singleton
class TokenStorage @Inject constructor(
    @ApplicationContext context: Context,
) {
    @Suppress("DEPRECATION")
    private val prefs = run {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun saveDeviceToken(token: String) {
        prefs.edit().putString(KEY_TOKEN, token).apply()
    }

    fun deviceToken(): String? = prefs.getString(KEY_TOKEN, null)

    fun saveDeviceId(id: String) {
        prefs.edit().putString(KEY_DEVICE_ID, id).apply()
    }

    fun deviceId(): String? = prefs.getString(KEY_DEVICE_ID, null)

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val FILE_NAME = "secure_prefs"
        const val KEY_TOKEN = "device_token"
        const val KEY_DEVICE_ID = "device_id"
    }
}
