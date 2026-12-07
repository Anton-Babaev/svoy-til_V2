package ru.svoytil.v2.util

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.vosk.Recognizer

/**
 * Локальное (офлайн) распознавание речи через Vosk.
 * Модель грузится лениво через [VoskModelProvider] (уже скачана на устройство).
 */
object LocalSpeechRecognizer {

    private const val SAMPLE_RATE = 16000f

    /**
     * Распознаёт PCM 16-бит моно (16 кГц) в текст. Блокирующий — вызывать на IO-диспетчере.
     * Возвращает распознанный текст (пустую строку, если ничего не распознано/модель недоступна).
     */
    suspend fun transcribe(context: Context, pcm: ByteArray): String {
        if (pcm.isEmpty()) return ""
        val model = VoskModelProvider.downloadAndUnpack(context) ?: return ""
        return withContext(Dispatchers.IO) {
            val recognizer = Recognizer(model, SAMPLE_RATE)
            try {
                recognizer.acceptWaveForm(pcm, pcm.size)
                val final = recognizer.finalResult
                // finalResult = JSON вида {"text": "..."}
                parseText(final).ifBlank { parseText(recognizer.partialResult) }
            } catch (e: Exception) {
                ""
            } finally {
                runCatching { recognizer.close() }
                runCatching { model.close() }
            }
        }
    }

    private fun parseText(json: String): String {
        if (json.isBlank()) return ""
        return runCatching {
            val m = Regex("\"text\"\\s*:\\s*\"(.*?)(?<!\\\\)\"").find(json)
            m?.groupValues?.getOrNull(1)?.replace("\\\"", "\"").orEmpty()
        }.getOrDefault("")
    }
}
