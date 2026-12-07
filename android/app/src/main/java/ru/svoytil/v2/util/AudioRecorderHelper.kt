package ru.svoytil.v2.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream

/**
 * Запись голоса (PCM 16-bit mono 16 кГц) для локального распознавания Vosk.
 * Поддержка «push-to-talk»: start() → пишем, stop() → отдаём PCM.
 */
class AudioRecorderSession {

    private var recorder: AudioRecord? = null
    private val pcm = ByteArrayOutputStream()
    @Volatile private var recording = false

    private val bufferSize: Int = AudioRecord.getMinBufferSize(
        SAMPLE_RATE,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
    )

    /** Начать запись. Возвращает false, если микрофон недоступен. */
    fun start(): Boolean {
        if (recording) return true
        if (bufferSize <= 0) return false
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize * 2,
        )
        return try {
            rec.startRecording()
            recorder = rec
            recording = true
            true
        } catch (e: Exception) {
            runCatching { rec.release() }
            false
        }
    }

    /** Читает один блок PCM (вызывать в цикле, пока recording). Возвращает <=0 на паузу/конец. */
    fun read(): Int {
        val rec = recorder ?: return -1
        val buf = ByteArray(bufferSize)
        return rec.read(buf, 0, buf.size).also { if (it > 0) pcm.write(buf, 0, it) }
    }

    val isRecording: Boolean get() = recording

    /** Остановить запись и вернуть накопленный PCM (16-бит mono). */
    fun stop(): ByteArray {
        recording = false
        val rec = recorder
        recorder = null
        runCatching {
            rec?.stop()
            rec?.release()
        }
        return pcm.toByteArray()
    }

    companion object {
        const val SAMPLE_RATE = 16000
    }
}

/**
 * Предоставляет статические помощники (однократная запись до таймаута + permission).
 */
object AudioRecorderHelper {

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    /** PCM 16-bit mono → WAV (44-байтовый RIFF-заголовок + данные). */
    fun pcmToWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val header = ByteArray(44)
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val dataSize = pcm.size
        val chunkSize = 36 + dataSize

        "RIFF".toByteArray(Charsets.US_ASCII).copyInto(header, 0)
        header[4] = (chunkSize and 0xFF).toByte()
        header[5] = ((chunkSize shr 8) and 0xFF).toByte()
        header[6] = ((chunkSize shr 16) and 0xFF).toByte()
        header[7] = ((chunkSize shr 24) and 0xFF).toByte()
        "WAVE".toByteArray(Charsets.US_ASCII).copyInto(header, 8)
        "fmt ".toByteArray(Charsets.US_ASCII).copyInto(header, 12)
        header[16] = 16; header[17] = 0; header[18] = 0; header[19] = 0
        header[20] = 1; header[21] = 0
        header[22] = channels.toByte(); header[23] = 0
        header[24] = (sampleRate and 0xFF).toByte()
        header[25] = ((sampleRate shr 8) and 0xFF).toByte()
        header[26] = ((sampleRate shr 16) and 0xFF).toByte()
        header[27] = ((sampleRate shr 24) and 0xFF).toByte()
        header[28] = (byteRate and 0xFF).toByte()
        header[29] = ((byteRate shr 8) and 0xFF).toByte()
        header[30] = ((byteRate shr 16) and 0xFF).toByte()
        header[31] = ((byteRate shr 24) and 0xFF).toByte()
        header[32] = blockAlign.toByte(); header[33] = 0
        header[34] = bitsPerSample.toByte(); header[35] = 0
        "data".toByteArray(Charsets.US_ASCII).copyInto(header, 36)
        header[40] = (dataSize and 0xFF).toByte()
        header[41] = ((dataSize shr 8) and 0xFF).toByte()
        header[42] = ((dataSize shr 16) and 0xFF).toByte()
        header[43] = ((dataSize shr 24) and 0xFF).toByte()

        return header + pcm
    }

    /** Однократная запись до [maxMs] мс → сырой PCM. */
    fun recordPcm(maxMs: Int = 45_000): Pcm {
        val bufferSize = AudioRecord.getMinBufferSize(
            16000,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (bufferSize <= 0) return Pcm(ByteArray(0), 16000)
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            16000,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize * 2,
        )
        val out = ByteArrayOutputStream()
        try {
            recorder.startRecording()
            val buffer = ByteArray(bufferSize)
            val maxBytes = 16000 * 2 * (maxMs / 1000)
            var total = 0
            while (total < maxBytes) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read <= 0) break
                out.write(buffer, 0, read)
                total += read
            }
        } catch (e: Exception) {
            return Pcm(ByteArray(0), 16000)
        } finally {
            runCatching { recorder.stop(); recorder.release() }
        }
        return Pcm(out.toByteArray(), 16000)
    }

    data class Pcm(val bytes: ByteArray, val sampleRate: Int)
}
