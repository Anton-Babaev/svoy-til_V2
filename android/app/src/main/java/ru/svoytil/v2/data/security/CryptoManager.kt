package ru.svoytil.v2.data.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Криптопровайдер нулевого разглашения (06 §8, 05 §5).
 *
 * AES-256-GCM на неэкспортируемом ключе Android Keystore; сервер получает только
 * iv + ciphertext + tag (шифрблок), никогда — открытый текст.
 *
 * TODO (следующий инкремент): биометрический гейт через BiometricPrompt + CryptoObject
 * (setUserAuthenticationRequired) и Argon2id + wrappedKey для восстановления на новом устройстве.
 */
@Singleton
class CryptoManager @Inject constructor() {

    private val keyStore: KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun getOrCreateKey(): SecretKey {
        (keyStore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(spec)
        return generator.generateKey()
    }

    /** Шифрует байты; возвращает nonce(iv), ciphertext и GCM-tag по отдельности. */
    fun encrypt(plaintext: ByteArray): EncryptedPayload {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val full = cipher.doFinal(plaintext)
        val ciphertext = full.copyOfRange(0, full.size - TAG_SIZE_BYTES)
        val tag = full.copyOfRange(full.size - TAG_SIZE_BYTES, full.size)
        return EncryptedPayload(iv = cipher.iv, ciphertext = ciphertext, tag = tag)
    }

    /** Расшифровывает шифрблок (iv + ciphertext + tag). */
    fun decrypt(payload: EncryptedPayload): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, payload.iv))
        return cipher.doFinal(payload.ciphertext + payload.tag)
    }

    data class EncryptedPayload(val iv: ByteArray, val ciphertext: ByteArray, val tag: ByteArray)

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "svoy_til_kek"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_SIZE_BYTES = 16
    }
}
