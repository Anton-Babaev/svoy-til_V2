package ru.svoytil.v2.ui.screens.chat

import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.svoytil.v2.R
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.model.Message
import ru.svoytil.v2.domain.model.MessageRole
import ru.svoytil.v2.domain.repository.ConversationRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.util.AudioRecorderHelper
import ru.svoytil.v2.util.DocumentTextExtractor
import ru.svoytil.v2.util.LocalSpeechRecognizer
import javax.inject.Inject

// TODO (US-17): создание/выбор активного диалога; здесь — скелет на фиксированном id.
private const val DEFAULT_CONVERSATION = "local-conversation"

data class ChatUiState(
    val messages: List<Message> = emptyList(),
    val input: String = "",
    val streaming: Boolean = false,
    val recording: Boolean = false,
    val approvalTriggered: Boolean = false,
)

sealed interface ChatIntent {
    data class InputChanged(val value: String) : ChatIntent
    data class AppendInput(val text: String) : ChatIntent
    data object Send : ChatIntent
    data class SendAudio(val wavBytes: ByteArray) : ChatIntent
    data object StartRecording : ChatIntent
    data object StopRecording : ChatIntent
    data object ClearContext : ChatIntent
}

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val conversationRepository: ConversationRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            conversationRepository.observeMessages(DEFAULT_CONVERSATION).collect { list ->
                _state.update { it.copy(messages = list) }
            }
        }
        viewModelScope.launch {
            conversationRepository.observeApprovalTrigger().collect {
                // После «отправь на генерацию» очищаем диалог и сигналим навигацию.
                conversationRepository.clearConversation(DEFAULT_CONVERSATION)
                _state.update { s -> s.copy(approvalTriggered = true, input = "") }
            }
        }
    }

    fun onIntent(intent: ChatIntent) {
        when (intent) {
            is ChatIntent.InputChanged -> _state.update { it.copy(input = intent.value) }
            is ChatIntent.AppendInput -> {
                val added = intent.text.trim()
                if (added.isBlank()) return
                _state.update { s ->
                    val merged = if (s.input.isBlank()) added else s.input.trimEnd() + "\n" + added
                    s.copy(input = merged)
                }
            }
            ChatIntent.Send -> {
                val text = _state.value.input.trim()
                if (text.isEmpty()) return
                _state.update { it.copy(input = "", streaming = true) }
                viewModelScope.launch {
                    conversationRepository.sendMessage(DEFAULT_CONVERSATION, text)
                    _state.update { it.copy(streaming = false) }
                }
            }
            is ChatIntent.SendAudio -> {
                if (intent.wavBytes.isEmpty()) return
                _state.update { it.copy(streaming = true) }
                viewModelScope.launch {
                    conversationRepository.sendAudio(DEFAULT_CONVERSATION, intent.wavBytes)
                    _state.update { it.copy(streaming = false) }
                }
            }
            ChatIntent.StartRecording -> _state.update { it.copy(recording = true) }
            ChatIntent.StopRecording -> _state.update { it.copy(recording = false) }
            ChatIntent.ClearContext -> {
                viewModelScope.launch {
                    conversationRepository.clearConversation(DEFAULT_CONVERSATION)
                    _state.update { it.copy(input = "", streaming = false) }
                }
            }
        }
    }

    /** Распознавание для диктовки (SpeechKit с пунктуацией; вызывается из stopMicRecording). */
    suspend fun transcribe(wavBytes: ByteArray): DomainResult<String> =
        conversationRepository.transcribe(wavBytes)

    /** Извлечение текста из документа на сервере (docx/pdf/xlsx/…). */
    suspend fun readFile(fileName: String, bytes: ByteArray): DomainResult<String> =
        conversationRepository.readFile(fileName, bytes)
}

@Composable
fun ChatScreen(
    onBack: () -> Unit,
    onNavigate: (ru.svoytil.v2.ui.navigation.Route) -> Unit,
    onNavigateToApproval: () -> Unit = { onNavigate(ru.svoytil.v2.ui.navigation.Route.ContentApproval) },
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()

    // После «отправь на генерацию» — автоматически перейти на согласование.
    androidx.compose.runtime.LaunchedEffect(state.approvalTriggered) {
        if (state.approvalTriggered) {
            onNavigateToApproval()
        }
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    // Автопрокрутка вниз только если пользователь уже у низа ленты —
    // иначе новые сообщения «сдёргивают» его вниз и мешают перечитывать историю.
    val atBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= info.totalItemsCount - 2
        }
    }
    androidx.compose.runtime.LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty() && atBottom) {
            listState.animateScrollToItem(state.messages.size - 1)
        }
    }
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startMicRecording(scope, viewModel, context)
        }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { u ->
            val mime = context.contentResolver.getType(u) ?: ""
            val isText = mime.startsWith("text/") ||
                mime in setOf("application/json", "application/xml", "application/markdown")
            if (isText) {
                val content = runCatching {
                    context.contentResolver.openInputStream(u)?.bufferedReader()?.use { it.readText() }.orEmpty()
                }.getOrDefault("")
                if (content.isNotBlank()) {
                    viewModel.onIntent(ChatIntent.AppendInput(content))
                }
            } else {
                // Документы (docx/pdf/xlsx/odt) — текст извлекает сервер.
                scope.launch {
                    val name = withContext(Dispatchers.IO) { DocumentTextExtractor.fileName(context, u) }
                    val bytes = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(u)?.use { it.readBytes() }
                    }
                    if (bytes != null && bytes.isNotEmpty()) {
                        val text = when (val r = withContext(Dispatchers.IO) {
                            viewModel.readFile(name, bytes)
                        }) {
                            is DomainResult.Success -> r.data
                            is DomainResult.Error -> null
                        }
                        if (!text.isNullOrBlank()) {
                            viewModel.onIntent(ChatIntent.AppendInput(text))
                        } else {
                            android.widget.Toast.makeText(
                                context,
                                "Не удалось прочитать файл",
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
            }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        AppTopBar(
            title = stringResource(R.string.chat_title),
            onNavigationClick = onBack,
            actions = {
                IconButton(onClick = { viewModel.onIntent(ChatIntent.ClearContext) }) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.chat_clear_context),
                    )
                }
            },
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            state = listState,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(state.messages, key = { it.id }) { message ->
                val isUser = message.role == MessageRole.USER
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                ) {
                    Surface(
                        color = if (isUser) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        // Выделяемый текст — можно выделить и скопировать ответ ИИ.
                        SelectionContainer {
                            Text(
                                message.content.orEmpty(),
                                modifier = Modifier.padding(12.dp),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.input,
                onValueChange = { viewModel.onIntent(ChatIntent.InputChanged(it)) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                placeholder = { Text(stringResource(R.string.chat_input_hint)) },
                maxLines = 8,
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Скрепка
                IconButton(onClick = { filePicker.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Filled.AttachFile, contentDescription = "Прикрепить файл")
                }
                // Микрофон (запись, пока удерживается кнопка — push-to-talk)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .pointerInput(context) {
                            detectTapGestures(
                                onPress = {
                                    if (AudioRecorderHelper.hasPermission(context)) {
                                        startMicRecording(scope, viewModel, context)
                                    } else {
                                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                    tryAwaitRelease()
                                    stopMicRecording(scope, viewModel, context)
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Mic, contentDescription = "Записать аудио")
                }
                // Отправить
                FilledIconButton(
                    onClick = { viewModel.onIntent(ChatIntent.Send) },
                    enabled = state.input.isNotBlank(),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = stringResource(R.string.action_send),
                    )
                }
            }
        }
        if (state.recording) {
            Text(
                "Идёт запись…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 16.dp),
            )
        }
    }
}

/** Активная сессия записи (одна на экран). Управляется нажатием/отпусканием кнопки. */
private var activeRecorder: ru.svoytil.v2.util.AudioRecorderSession? = null
private var activeRecordJob: kotlinx.coroutines.Job? = null

/** Начать запись (вызывается при нажатии и удержании кнопки микрофона). */
private fun startMicRecording(
    scope: kotlinx.coroutines.CoroutineScope,
    viewModel: ChatViewModel,
    context: android.content.Context,
) {
    if (activeRecorder != null) return  // уже пишем
    viewModel.onIntent(ChatIntent.StartRecording)
    val session = ru.svoytil.v2.util.AudioRecorderSession()
    if (!session.start()) {
        viewModel.onIntent(ChatIntent.StopRecording)
        return
    }
    activeRecorder = session
    activeRecordJob = scope.launch(Dispatchers.IO) {
        while (session.isRecording) {
            session.read()
        }
    }
}

/** Остановить запись и вставить распознанный текст в поле (облако → фолбэк локально). */
private fun stopMicRecording(
    scope: kotlinx.coroutines.CoroutineScope,
    viewModel: ChatViewModel,
    context: android.content.Context,
) {
    val session = activeRecorder ?: return
    activeRecorder = null
    viewModel.onIntent(ChatIntent.StopRecording)
    activeRecordJob?.cancel()
    scope.launch {
        val pcm = withContext(Dispatchers.IO) { session.stop() }
        if (pcm.isEmpty()) return@launch
        ru.svoytil.v2.util.AppLog.d("Chat", "dictation pcm=${pcm.size}B")
        val wav = ru.svoytil.v2.util.AudioRecorderHelper.pcmToWav(
            pcm, ru.svoytil.v2.util.AudioRecorderSession.SAMPLE_RATE,
        )
        // B-П1(5): сначала облачный SpeechKit (пунктуация, качество выше),
        // при сбое/пустом результате — локальный Vosk + нормализатор.
        val recognized = when (val r = viewModel.transcribe(wav)) {
            is ru.svoytil.v2.domain.model.DomainResult.Success -> {
                ru.svoytil.v2.util.AppLog.d("Chat", "cloud STT ok='${r.data}'")
                r.data.ifBlank { localTranscribeFallback(context, pcm) }
            }
            is ru.svoytil.v2.domain.model.DomainResult.Error -> {
                ru.svoytil.v2.util.AppLog.e("Chat", "cloud STT failed: ${r.message}")
                localTranscribeFallback(context, pcm)
            }
        }
        if (recognized.isNotBlank()) {
            val current = viewModel.state.value.input
            val merged = if (current.isBlank()) recognized else "$current $recognized"
            viewModel.onIntent(ChatIntent.InputChanged(merged.trim()))
        }
    }
}

/** Локальный Vosk (офлайн) + нормализация пунктуации/заглавных. */
private suspend fun localTranscribeFallback(context: android.content.Context, pcm: ByteArray): String {
    val raw = withContext(Dispatchers.IO) {
        if (pcm.isEmpty()) "" else LocalSpeechRecognizer.transcribe(context, pcm)
    }
    return ru.svoytil.v2.util.TextNormalizer.normalize(raw)
}
