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
import ru.svoytil.v2.domain.model.CalendarEvent
import ru.svoytil.v2.domain.model.CalendarEventType
import ru.svoytil.v2.domain.repository.CalendarRepository
import ru.svoytil.v2.domain.repository.ContactRepository
import ru.svoytil.v2.domain.repository.SettingsRepository
import ru.svoytil.v2.ui.navigation.Route
import ru.svoytil.v2.util.AppLog
import ru.svoytil.v2.util.AudioRecorderHelper
import ru.svoytil.v2.util.VoskModelProvider
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject

/**
 * Голосовой ассистент — foreground service (микрофон + dataSync).
 * Кодовое слово (Vosk, офлайн) → запись фразы → сначала ЛОКАЛЬНЫЕ кодовые команды
 * (навигация/звонок/поиск, мгновенно), иначе STT→агент (сервер) → TTS → воспроизведение.
 */
@AndroidEntryPoint
class AssistantForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Inject
    lateinit var api: ApiService

    @Inject
    lateinit var preferencesDataStore: PreferencesDataStore

    @Inject
    lateinit var assistantController: AssistantController

    @Inject
    lateinit var contactRepository: ContactRepository

    @Inject
    lateinit var calendarRepository: CalendarRepository

    @Inject
    lateinit var settingsRepository: SettingsRepository

    private var wakeWordJob: Job? = null
    private var recorder: AudioRecord? = null
    private var voskModel: Model? = null

    /** B-В1: id активного диалога — голосовой ассистент помнит контекст между фразами. */
    @Volatile
    private var conversationId: String? = null

    /** Пока ассистент говорит — не слушаем wake-word (иначе слышит сам себя → «два голоса»). */
    @Volatile
    private var isSpeaking = false

    private val TAG = "Voice"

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
     * Основной цикл: распознавание кодового слова (офлайн) + захват фразы.
     * Один AudioRecord на весь цикл — без конфликта двух источников звука.
     *
     * B-П1(2): Vosk сообщает о кодовом слове с задержкой ~1 с, поэтому к записи
     * добавляется кольцевой буфер последних PRE_CAPTURE_MS аудио — иначе фраза,
     * сказанная сразу после кодового слова, не попадала в захват (STT получал тишину).
     */
    private fun startWakeWordLoop(model: Model, wakeWord: String) {
        wakeWordJob = scope.launch {
            var recognizer = Recognizer(model, SAMPLE_RATE.toFloat())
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
                // Кольцевой буфер «до кодового слова» (PRE_CAPTURE_MS аудио).
                val preBuffer = ArrayDeque<ByteArray>()
                var preBufferBytes = 0
                // VAD: адаптивный порог по шумовому полу — окончание речи заканчивает запись.
                var noiseRms = 1000.0
                var voiceThreshold = 1000.0
                var speechDetected = false
                var lastVoiceAt = 0L

                while (isActive) {
                    val read = rec.read(buffer, 0, buffer.size)
                    if (read <= 0) continue

                    // Пока говорим — не подаём аудио в распознаватель и не копим pre-buffer,
                    // иначе ассистент слышит сам себя и отвечает «вторым голосом».
                    if (isSpeaking) {
                        continue
                    }

                    recognizer.acceptWaveForm(buffer, read)

                    if (capturing) {
                        captureStream.write(buffer, 0, read)
                        val now = System.currentTimeMillis()
                        val rms = rmsOf(buffer, read)
                        if (rms > voiceThreshold) lastVoiceAt = now
                        // B-П1(3): заканчиваем запись после паузы (VAD), а не ждём полные 15 с —
                        // иначе ответ приходил с задержкой в десятки секунд.
                        // Минимум MIN_CAPTURE_MS записи — защита от мгновенного обрыва.
                        val elapsed = now - captureStart
                        if (elapsed >= CAPTURE_MS ||
                            (elapsed >= MIN_CAPTURE_MS && (now - lastVoiceAt) >= END_SILENCE_MS)
                        ) {
                            capturing = false
                            val pcm = captureStream.toByteArray()
                            captureStream.reset()
                            preBuffer.clear()
                            preBufferBytes = 0
                            speechDetected = false
                            processCaptured(pcm)
                            // Сбрасываем контекст распознавателя: иначе старый partial
                            // с кодовым словом вызывает ложное срабатывание.
                            runCatching { recognizer.close() }
                            recognizer = Recognizer(model, SAMPLE_RATE.toFloat())
                        }
                    } else {
                        // Оценка шумового пола: только на ТИХИХ кадрах. Раньше кодовое слово
                        // (громкая речь) завышало порог → обычную речь VAD считал тишиной
                        // и обрывал запись, пока пользователь ещё говорил.
                        val rms = rmsOf(buffer, read)
                        if (rms < noiseRms * 2.0 || rms < 800.0) {
                            noiseRms = noiseRms * 0.95 + rms * 0.05
                        }
                        voiceThreshold = maxOf(noiseRms * 2.5, 250.0)

                        // Пополняем pre-buffer и обрезаем до PRE_CAPTURE_MS.
                        preBuffer.addLast(buffer.copyOf(read))
                        preBufferBytes += read
                        while (preBufferBytes > PRE_CAPTURE_BYTES && preBuffer.isNotEmpty()) {
                            preBufferBytes -= preBuffer.removeFirst().size
                        }

                        val partial = recognizer.getPartialResult()
                        val now = System.currentTimeMillis()
                        if (!isSpeaking &&
                            partial != null &&
                            partial.lowercase().contains(wakeWord) &&
                            now - lastWakeAt > WAKE_COOLDOWN_MS
                        ) {
                            lastWakeAt = now
                            capturing = true
                            captureStart = now
                            speechDetected = true
                            lastVoiceAt = now  // кодовое слово только что звучало
                            _status.value = AssistantStatus.PROCESSING
                            AppLog.d(TAG, "wake detected, partial=$partial")
                            // Сначала пишем аудио ДО кодового слова, затем живой поток.
                            preBuffer.forEach { captureStream.write(it, 0, it.size) }
                            preBuffer.clear()
                            preBufferBytes = 0
                        }
                    }
                }
                rec.stop()
                rec.release()
            } finally {
                runCatching { recognizer.close() }
                recorder = null
            }
        }
    }

    /**
     * Обработка захваченной фразы (PCM):
     * 1) локальные кодовые команды (офлайн, мгновенно): навигация/звонок/поиск;
     * 2) иначе облачный путь: STT → агент → TTS.
     */
    private suspend fun processCaptured(pcm: ByteArray) {
        AppLog.d(TAG, "captured pcm=${pcm.size}B")

        // Диагностика: сохраняем последнюю команду для отчёта (только если включено).
        if (preferencesDataStore.diagAudioEnabled.first()) {
            runCatching {
                val dir = File(filesDir, "logs").apply { mkdirs() }
                File(dir, "last_command.wav")
                    .writeBytes(AudioRecorderHelper.pcmToWav(pcm, SAMPLE_RATE))
            }
        }

        // B-П1(4): локальные кодовые фразы — мгновенный отклик без облака.
        val localText = withContext(Dispatchers.IO) { transcribeLocally(pcm) }
        AppLog.d(TAG, "local text='$localText'")
        val command = matchLocalTrigger(localText)
        if (command != null) {
            AppLog.d(TAG, "local command -> ${command.asset} create=${command.create != null}")
            command.create?.let { spec -> createCalendarEvent(spec) }
            _status.value = AssistantStatus.SPEAKING
            playCanned(command.asset)
            assistantController.emitAction(command.action)
            _status.value = AssistantStatus.LISTENING
            return
        }

        // Только кодовое слово без доп. команды (пустая/короткая фраза) — короткое приветствие,
        // без облака: сразу «Да, слушаю» / «На связи».
        if (isBareWake(localText)) {
            AppLog.d(TAG, "bare wake -> greeting")
            _status.value = AssistantStatus.SPEAKING
            playCanned(greetingAsset())
            _status.value = AssistantStatus.LISTENING
            return
        }

        try {
            AppLog.d(TAG, "cloud path: STT->agent")
            val wav = AudioRecorderHelper.pcmToWav(pcm, SAMPLE_RATE)
            val part = MultipartBody.Part.createFormData(
                "file",
                "command.wav",
                wav.toRequestBody("audio/wav".toMediaType()),
            )
            // B-В1: продолжаем существующий диалог, чтобы ассистент помнил контекст.
            val conversationPart = conversationId?.toRequestBody("text/plain".toMediaType())
            val audioResp = api.audio(part, conversationPart)
            conversationId = audioResp.conversationId
            AppLog.d(TAG, "STT text='${audioResp.text}' reply=${audioResp.reply.length}ch")
            _status.value = AssistantStatus.SPEAKING
            val ttsResp = api.tts(TtsRequestDto(text = audioResp.reply))
            withContext(Dispatchers.IO) { playAudio(ttsResp.bytes()) }
        } catch (e: retrofit2.HttpException) {
            // B-П1(2): речь не распозналась (422) — вместо тишины подсказываем голосом.
            AppLog.e(TAG, "cloud HTTP ${e.code()}: ${e.message()}")
            if (e.code() == 422) {
                _status.value = AssistantStatus.SPEAKING
                playCanned("didnt_hear")
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "cloud failed", e)
            // Сбой голосового цикла — возвращаемся к прослушиванию (в проде — логирование).
        } finally {
            _status.value = AssistantStatus.LISTENING
        }
    }

    /** Локальная транскрипция тем же Vosk-моделью, что и wake word (офлайн). */
    private fun transcribeLocally(pcm: ByteArray): String {
        val model = voskModel ?: return ""
        return runCatching {
            val r = Recognizer(model, SAMPLE_RATE.toFloat())
            try {
                r.acceptWaveForm(pcm, pcm.size)
                val final = parseVoskText(r.finalResult)
                final.ifBlank { parseVoskText(r.partialResult) }
            } finally {
                runCatching { r.close() }
            }
        }.getOrDefault("")
    }

    private fun parseVoskText(json: String): String =
        Regex("\"text\"\\s*:\\s*\"(.*?)(?<!\\\\)\"").find(json)
            ?.groupValues?.getOrNull(1)
            ?.replace("\\\"", "\"")
            ?.replace("\\n", " ")
            .orEmpty()

    /** Локальная команда: имя mp3-заготовки + действие для UI (+ опционально создать событие). */
    private data class LocalCommand(
        val asset: String,
        val action: AssistantAction,
        val create: CreateSpec? = null,
    ) {
        data class CreateSpec(val type: CalendarEventType, val startAt: String)
    }

    /** Заголовки событий по умолчанию, когда пользователь назвал только тип и дату. */
    private fun defaultTitle(type: CalendarEventType): String = when (type) {
        CalendarEventType.REMINDER -> "Напоминание"
        CalendarEventType.TASK -> "Задача"
        else -> "Событие"
    }

    /** Создать событие в календаре локально + на сервер (офлайн-первым делом). */
    private suspend fun createCalendarEvent(spec: LocalCommand.CreateSpec) {
        val event = CalendarEvent(
            id = java.util.UUID.randomUUID().toString(),
            type = spec.type,
            title = defaultTitle(spec.type),
            startAt = spec.startAt,
        )
        runCatching { calendarRepository.createEvent(event) }
            .onSuccess { AppLog.d(TAG, "event created: ${spec.type} at ${spec.startAt}") }
            .onFailure { AppLog.e(TAG, "event create failed", it) }
    }

    /**
     * Только кодовое слово (без доп. команды): транскрипт пустой, либо это само
     * кодовое слово / короткое приветствие — облако не дёргаем.
     * ВАЖНО: НЕ считаем «пустым» произвольные короткие фразы (иначе вопросы
     * «какая погода?» уходили бы в приветствие вместо облака).
     */
    private fun isBareWake(rawText: String): Boolean {
        val text = rawText.lowercase().trim()
            .replace(Regex("[.,!?]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (text.isBlank()) return true
        val words = text.split(" ").filter { it.isNotBlank() }
        return words.size <= 4 && words.all { it in GREETING_WORDS }
    }

    /** Чередование приветствий, чтобы ответ не звучал механически. */
    private fun greetingAsset(): String {
        val now = System.currentTimeMillis()
        return if ((now / 1000) % 2 == 0L) "slushayu" else "na_svyazi"
    }

    /** Слова, из которых может состоять «просто кодовое слово/приветствие» (без команды). */
    private val GREETING_WORDS = setOf(
        "привет", "здравствуй", "здравствуйте", "добрый", "день", "утро", "вечер",
        "слушай", "ассистент", "помощник", "вениамин", "евгеньевич", "тыл",
    )

    /** Сопоставление фразы локальной команде (нормализованный текст). */
    private suspend fun matchLocalTrigger(rawText: String): LocalCommand? {
        val text = rawText.lowercase().trim()
            .replace(Regex("[.,!?]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (text.isBlank()) return null

        // Словарь пользователя («Мои фразы») — приоритетнее встроенных правил.
        runCatching { settingsRepository.observeSettings().first() }.getOrDefault(emptyMap())
            .forEach { (key, setting) ->
                if (!key.startsWith("alias_")) return@forEach
                val alias = key.removePrefix("alias_")
                if (alias.isBlank() || setting.value.isBlank()) return@forEach
                if (text.contains(alias)) {
                    commandForAlias(setting.value, text, alias)?.let { return it }
                }
            }

        // «позвони(ть) имя» — пользователи говорят в обеих формах.
        if ((text.startsWith("позвони") || text.startsWith("позвонить")) && text.length > "позвонить".length) {
            val name = text.removePrefix("позвонить").removePrefix("позвони").trim()
            val phone = findContactPhone(name)
            if (phone != null) return LocalCommand("calling", AssistantAction.Dial(phone))
            return null // контакт не найден — пусть ответит облачный агент
        }

        // «найди/найти/поиск/поищи …» → экран поиска с запросом
        if (text.startsWith("найди") || text.startsWith("найти") ||
            text.startsWith("поиск") || text.startsWith("поищи")
        ) {
            val q = text.removePrefix("поищи").removePrefix("поиск")
                .removePrefix("найти").removePrefix("найди").trim()
            return LocalCommand("searching", AssistantAction.Navigate(Route.Search(q)))
        }

        // Создание — покрываем инфинитив и повелительное наклонение («создать/создай»).
        // Если во фразе есть дата/время («на завтра в 12») — создаём событие сами (мгновенно),
        // иначе открываем форму редактора.
        fun createCommand(type: CalendarEventType, asset: String): LocalCommand {
            val startAt = parseDateIntent(text)
            return if (startAt != null) {
                LocalCommand(asset, AssistantAction.Navigate(Route.Calendar), LocalCommand.CreateSpec(type, startAt))
            } else {
                LocalCommand(asset, AssistantAction.Navigate(Route.CalendarCreate(type.name)))
            }
        }

        return when {
            text.contains("напоминани") || text.contains("напомни") ->
                createCommand(CalendarEventType.REMINDER, "creating_reminder")
            text.contains("задач") ->
                createCommand(CalendarEventType.TASK, "creating_task")
            text.contains("событи") || text.contains("встреч") ->
                createCommand(CalendarEventType.EVENT, "creating_event")
            text.contains("мероприяти") ->
                LocalCommand("creating_meeting", AssistantAction.Navigate(Route.ContentCreate("EVENT")))
            text.contains("новост") ->
                LocalCommand("creating_news", AssistantAction.Navigate(Route.ContentCreate("NEWS")))
            text.contains("проект") ->
                LocalCommand("creating_project", AssistantAction.Navigate(Route.ContentCreate("PROJECT")))
            text.contains("меру поддержки") || text.contains("мера поддержки") || text.contains("мер поддержки") ->
                LocalCommand("creating_measure", AssistantAction.Navigate(Route.ContentCreate("SUPPORT_MEASURE")))
            text.contains("открой календарь") || text == "календарь" ->
                LocalCommand("opened_calendar", AssistantAction.Navigate(Route.Calendar))
            text.contains("открой контакты") || text == "контакты" ->
                LocalCommand("opened_contacts", AssistantAction.Navigate(Route.Contacts))
            text.contains("открой секреты") || text == "секреты" ->
                LocalCommand("opened_secrets", AssistantAction.Navigate(Route.Secrets))
            text.contains("открой документы") || text == "документы" ->
                LocalCommand("opened_documents", AssistantAction.Navigate(Route.Documents))
            else -> null
        }
    }

    /** Команда из словаря пользователя (действие-строка → LocalCommand). */
    private fun commandForAlias(action: String, text: String, alias: String): LocalCommand? {
        fun createCmd(type: CalendarEventType, asset: String): LocalCommand {
            val startAt = parseDateIntent(text)
            return if (startAt != null) {
                LocalCommand(asset, AssistantAction.Navigate(Route.Calendar), LocalCommand.CreateSpec(type, startAt))
            } else {
                LocalCommand(asset, AssistantAction.Navigate(Route.CalendarCreate(type.name)))
            }
        }
        return when (action) {
            "create:TASK" -> createCmd(CalendarEventType.TASK, "creating_task")
            "create:REMINDER" -> createCmd(CalendarEventType.REMINDER, "creating_reminder")
            "create:EVENT" -> createCmd(CalendarEventType.EVENT, "creating_event")
            "open:calendar" -> LocalCommand("opened_calendar", AssistantAction.Navigate(Route.Calendar))
            "open:contacts" -> LocalCommand("opened_contacts", AssistantAction.Navigate(Route.Contacts))
            "open:secrets" -> LocalCommand("opened_secrets", AssistantAction.Navigate(Route.Secrets))
            "open:documents" -> LocalCommand("opened_documents", AssistantAction.Navigate(Route.Documents))
            "search" -> {
                val q = text.replace(alias, " ").replace(Regex("\\s+"), " ").trim()
                LocalCommand("searching", AssistantAction.Navigate(Route.Search(q)))
            }
            else -> null
        }
    }

    /** Русские числительные 0–20 для «в двенадцать (часов)». */
    private val RUS_NUMBERS = mapOf(
        "ноль" to 0, "час" to 1, "один" to 1, "два" to 2, "три" to 3, "четыре" to 4,
        "пять" to 5, "шесть" to 6, "семь" to 7, "восемь" to 8, "девять" to 9,
        "десять" to 10, "одиннадцать" to 11, "двенадцать" to 12, "тринадцать" to 13,
        "четырнадцать" to 14, "пятнадцать" to 15, "шестнадцать" to 16, "семнадцать" to 17,
        "восемнадцать" to 18, "девятнадцать" to 19, "двадцать" to 20,
    )

    /**
     * Разбор даты/времени из фразы: «завтра в 12:00», «послезавтра в полдень»,
     * «через 2 дня в 18», «в пятницу в десять часов», «сегодня вечером»…
     * Возвращает ISO-момент или null, если дата/время не распознаны.
     */
    private fun parseDateIntent(text: String): String? {
        val today = java.time.LocalDate.now()
        var date: java.time.LocalDate? = null

        when {
            text.contains("послезавтра") -> date = today.plusDays(2)
            text.contains("завтра") -> date = today.plusDays(1)
            text.contains("сегодня") -> date = today
            else -> {
                val m = Regex("через (\\d{1,2}) (день|дня|дней)").find(text)
                if (m != null) {
                    val days = m.groupValues[1].toLongOrNull() ?: 0
                    date = today.plusDays(days)
                }
            }
        }
        if (date == null) {
            val weekdays = listOf(
                "понедельник", "вторник", "среду", "четверг", "пятницу", "субботу", "воскресенье",
            )
            weekdays.forEachIndexed { i, name ->
                if (text.contains(name)) {
                    val target = java.time.DayOfWeek.of(i + 1)
                    var delta = (target.value - today.dayOfWeek.value + 7) % 7
                    if (delta == 0) delta = 7  // «в пятницу» в пятницу → следующая неделя
                    date = today.plusDays(delta.toLong())
                }
            }
        }

        var time: java.time.LocalTime? = null
        when {
            text.contains("полдень") -> time = java.time.LocalTime.of(12, 0)
            text.contains("полночь") -> time = java.time.LocalTime.of(0, 0)
            text.contains("утром") -> time = java.time.LocalTime.of(9, 0)
            text.contains("вечером") -> time = java.time.LocalTime.of(18, 0)
            else -> {
                val m = Regex("в (\\d{1,2})(?:[.:](\\d{2}))?").find(text)
                if (m != null) {
                    val h = m.groupValues[1].toIntOrNull()
                    val min = m.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
                    if (h != null && h in 0..23 && min in 0..59) {
                        time = java.time.LocalTime.of(h, min)
                    }
                } else {
                    val w = Regex("в ([а-яё]+)(?: (?:час|часа|часов))?").find(text)
                    val word = w?.groupValues?.getOrNull(1)?.lowercase()
                    val hour = word?.let { RUS_NUMBERS[it] }
                    if (hour != null && hour in 0..23) time = java.time.LocalTime.of(hour, 0)
                }
            }
        }

        if (date == null && time == null) return null
        val d = date ?: today
        val t = time ?: java.time.LocalTime.of(9, 0)  // только дата → дефолт 9:00
        return d.atTime(t).atZone(java.time.ZoneId.systemDefault()).toInstant().toString()
    }

    /** Поиск номера телефона контакта по имени (локально, без облака). */
    private suspend fun findContactPhone(name: String): String? {
        val contacts = contactRepository.observeContacts().first()
        val contact = contacts.firstOrNull { it.displayName.contains(name, ignoreCase = true) }
            ?: contacts.firstOrNull { it.phones.any { p -> p.number.contains(name) } }
        return contact?.phones?.firstOrNull()?.number
    }

    /** Мгновенное воспроизведение заготовки из assets (без сети и синтеза). */
    private suspend fun playCanned(assetName: String) {
        isSpeaking = true
        withContext(Dispatchers.IO) {
            runCatching {
                val afd = assets.openFd("voice/$assetName.mp3")
                val player = MediaPlayer()
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                player.prepare()
                player.setOnCompletionListener { it.release(); isSpeaking = false }
                player.start()
            }.onFailure {
                isSpeaking = false
            }
        }
    }

    private fun playAudio(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        isSpeaking = true
        val file = File(cacheDir, "tts.mp3")
        file.writeBytes(bytes)
        val player = MediaPlayer()
        try {
            player.setDataSource(file.absolutePath)
            player.prepare()
            player.setOnCompletionListener { it.release(); isSpeaking = false }
            player.start()
        } catch (e: Exception) {
            player.release()
            isSpeaking = false
        }
    }

    /** RMS 16-бит little-endian PCM (для VAD-детектора тишины, B-П1(3)). */
    private fun rmsOf(buffer: ByteArray, len: Int): Double {
        var sum = 0.0
        var i = 0
        while (i + 1 < len) {
            val sample = (buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)
            sum += sample.toDouble() * sample
            i += 2
        }
        val count = len / 2
        return if (count == 0) 0.0 else Math.sqrt(sum / count)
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
        // B-П1(2): аудио ДО кодового слова. Vosk сообщает о нём с задержкой ~1 с,
        // на слабых устройствах до нескольких секунд — держим 10 с запаса.
        private const val PRE_CAPTURE_MS = 10_000
        private const val PRE_CAPTURE_BYTES = SAMPLE_RATE * 2 * PRE_CAPTURE_MS / 1000
        // B-П1(3): пауза после речи, по которой запись завершается (VAD) — вместо полных 15 с.
        // 2,2 с — чтобы не обрезать фразу при короткой паузе-раздумье.
        private const val END_SILENCE_MS = 2_200L
        // Минимальная длительность захвата: раньше 2,5 с запись не завершаем даже по «тишине».
        private const val MIN_CAPTURE_MS = 2_500L

        private val _status = MutableStateFlow(AssistantStatus.OFF)
        val status: StateFlow<AssistantStatus> = _status.asStateFlow()

        private val _downloadProgress = MutableStateFlow(0)
        val downloadProgress: StateFlow<Int> = _downloadProgress.asStateFlow()
    }
}
