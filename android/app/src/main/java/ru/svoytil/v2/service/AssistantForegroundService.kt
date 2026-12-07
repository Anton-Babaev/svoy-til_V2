package ru.svoytil.v2.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.vosk.Model
import org.vosk.Recognizer
import ru.svoytil.v2.MainActivity
import ru.svoytil.v2.R
import ru.svoytil.v2.data.datastore.PreferencesDataStore
import ru.svoytil.v2.data.remote.api.ApiService
import ru.svoytil.v2.data.remote.dto.TtsRequestDto
import ru.svoytil.v2.domain.model.AssistantStatus
import ru.svoytil.v2.util.VoskModelProvider
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject

/**
 * Голосовой ассистент — foreground service (микрофон + dataSync).
 * Кодовое слово (Vosk, офлайн) → запись фразы → STT→агент (сервер) → TTS → воспроизведение.
 */
@AndroidEntryPoint
class AssistantForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Inject
    lateinit var api: ApiService

    @Inject
    lateinit var preferencesDataStore: PreferencesDataStore

    private var wakeWordJob: Job? = null
    private var recorder: AudioRecord? = null
    private var voskModel: Model? = null

    /** B-В1: id активного диалога — голосовой ассистент помнит контекст между фразами. */
    @Volatile
    private var conversationId: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            _status.value = AssistantStatus.OFF
            stopSelf()
            return START_NOT_STICKY
        }
        createNotificationChannel()
        startAsForeground()
        _status.value = AssistantStatus.LOADING
        scope.launch { initWakeWord() }
        return START_STICKY
    }

    /** Загрузка Vosk-модели (при первом запуске — скачивание) и запуск прослушивания. */
    private suspend fun initWakeWord() {
        _status.value = AssistantStatus.LOADING
        val model = VoskModelProvider.downloadAndUnpack(this) { downloaded, total ->
            _downloadProgress.value = if (total > 0) (downloaded * 100 / total).toInt() else 0
        }
        if (model == null) {
            _status.value = AssistantStatus.OFF
            stopSelf()
            return
        }
        voskModel = model
        val wakeWord = preferencesDataStore.wakeWord.first().trim().lowercase().ifBlank { DEFAULT_WAKE_WORD }
        startWakeWordLoop(model, wakeWord)
    }

    /**
     * Основной цикл: распознавание кодового слова (офлайн) + захват фразы после активации.
     * Один AudioRecord на весь цикл — без конфликта двух источников звука.
     */
    private fun startWakeWordLoop(model: Model, wakeWord: String) {
        wakeWordJob = scope.launch {
            val recognizer = Recognizer(model, SAMPLE_RATE.toFloat())
            try {
                val bufferSize = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
                val rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize * 2,
                )
                recorder = rec
                rec.startRecording()
                _status.value = AssistantStatus.LISTENING

                val buffer = ByteArray(bufferSize)
                var lastWakeAt = 0L
                var capturing = false
                var captureStart = 0L
                val captureStream = ByteArrayOutputStream()

                while (isActive) {
                    val read = rec.read(buffer, 0, buffer.size)
                    if (read <= 0) continue

                    recognizer.acceptWaveForm(buffer, read)

                    if (capturing) {
                        captureStream.write(buffer, 0, read)
                        if (System.currentTimeMillis() - captureStart >= CAPTURE_MS) {
                            capturing = false
                            val wav = pcmToWav(captureStream.toByteArray(), SAMPLE_RATE)
                            captureStream.reset()
                            processCaptured(wav)
                        }
                    } else {
                        val partial = recognizer.getPartialResult()
                        val now = System.currentTimeMillis()
                        if (partial != null &&
                            partial.lowercase().contains(wakeWord) &&
                            now - lastWakeAt > WAKE_COOLDOWN_MS
                        ) {
                            lastWakeAt = now
                            capturing = true
                            captureStart = now
                            _status.value = AssistantStatus.PROCESSING
                        }
                    }
                }
                rec.stop()
                rec.release()
            } finally {
                recognizer.close()
                recorder = null
            }
        }
    }

    /** Отправить записанную фразу на сервер (STT→агент) и озвучить ответ (TTS). */
    private suspend fun processCaptured(wav: ByteArray) {
        try {
            val part = MultipartBody.Part.createFormData(
                "file",
                "command.wav",
                wav.toRequestBody("audio/wav".toMediaType()),
            )
            // B-В1: продолжаем существующий диалог, чтобы ассистент помнил контекст.
            val conversationPart = conversationId?.toRequestBody("text/plain".toMediaType())
            val audioResp = api.audio(part, conversationPart)
            conversationId = audioResp.conversationId
            _status.value = AssistantStatus.SPEAKING
            val ttsResp = api.tts(TtsRequestDto(text = audioResp.reply))
            withContext(Dispatchers.IO) { playAudio(ttsResp.bytes()) }
        } catch (e: Exception) {
            // Сбой голосового цикла — возвращаемся к прослушиванию (в проде — логирование).
        } finally {
            _status.value = AssistantStatus.LISTENING
        }
    }

    private fun playAudio(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val file = File(cacheDir, "tts.mp3")
        file.writeBytes(bytes)
        val player = MediaPlayer()
        try {
            player.setDataSource(file.absolutePath)
            player.prepare()
            player.setOnCompletionListener { it.release() }
            player.start()
        } catch (e: Exception) {
            player.release()
        }
    }

    /** PCM 16-bit mono → WAV (44-байтовый заголовок + данные). */
    private fun pcmToWav(pcm: ByteArray, sampleRate: Int): ByteArray {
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

    override fun onDestroy() {
        _status.value = AssistantStatus.OFF
        recorder?.stop()
        wakeWordJob?.cancel()
        voskModel?.close()
        scope.cancel()
        super.onDestroy()
    }

    private fun startAsForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): android.app.Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.assistant_notification_title))
            .setContentText(getString(R.string.assistant_status_listening))
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.assistant_notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "assistant_status"
        private const val NOTIFICATION_ID = 1001
        private const val DEFAULT_WAKE_WORD = "вениамин евгеньевич"
        private const val SAMPLE_RATE = 16000
        private const val WAKE_COOLDOWN_MS = 5_000L
        // B-С3: 15 с — длинная фраза не обрезается (было 5 с); VAD-детектор тишины — в бэклоге.
        private const val CAPTURE_MS = 15_000L

        private val _status = MutableStateFlow(AssistantStatus.OFF)
        val status: StateFlow<AssistantStatus> = _status.asStateFlow()

        private val _downloadProgress = MutableStateFlow(0)
        val downloadProgress: StateFlow<Int> = _downloadProgress.asStateFlow()
    }
}
