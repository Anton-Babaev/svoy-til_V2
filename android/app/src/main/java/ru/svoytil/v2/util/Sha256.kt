package ru.svoytil.v2.util

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Вычисление SHA-256 (проверка целостности APK, 06 §9). */
object Sha256 {

    fun of(file: File): String =
        file.inputStream().use { of(it) }

    fun of(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
