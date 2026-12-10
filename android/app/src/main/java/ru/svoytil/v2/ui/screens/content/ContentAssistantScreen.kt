package ru.svoytil.v2.ui.screens.content

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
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
import ru.svoytil.v2.domain.model.ContentMaterial
import ru.svoytil.v2.domain.model.ContentMaterialType
import ru.svoytil.v2.domain.model.ContentStatus
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.repository.ContentRepository
import ru.svoytil.v2.domain.repository.ConversationRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.navigation.Route
import ru.svoytil.v2.util.AppLog
import ru.svoytil.v2.util.AudioRecorderHelper
import ru.svoytil.v2.util.AudioRecorderSession
import ru.svoytil.v2.util.DocumentTextExtractor
import ru.svoytil.v2.util.LocalSpeechRecognizer
import ru.svoytil.v2.util.TextNormalizer
import java.util.UUID
import javax.inject.Inject

private const val DEFAULT_CONVERSATION = "local-conversation"

/** Активная сессия диктовки (одна на экран), как в ChatScreen. */
private var dictationSession: AudioRecorderSession? = null

data class ContentAssistantUiState(
    val type: ContentMaterialType = ContentMaterialType.NEWS,
    val input: String = "",
    val vkSelected: Boolean = false,
    val okSelected: Boolean = false,
    val maxSelected: Boolean = false,
    val loading: Boolean = false,
    val created: Boolean = false,
)

sealed interface ContentAssistantIntent {
    data class InputChanged(val value: String) : ContentAssistantIntent
    data class AppendInput(val text: String) : ContentAssistantIntent
    data object ToggleVk : ContentAssistantIntent
    data object ToggleOk : ContentAssistantIntent
    data object ToggleMax : ContentAssistantIntent
    data object CreateContent : ContentAssistantIntent
}

@HiltViewModel
class ContentAssistantViewModel @Inject constructor(
    private val conversationRepository: ConversationRepository,
    private val contentRepository: ContentRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val type: ContentMaterialType = savedStateHandle.get<String>(Route.ContentAssistant.ARG_TYPE)
        ?.let { runCatching { ContentMaterialType.valueOf(it) }.getOrNull() }
        ?: ContentMaterialType.NEWS

    private val _state = MutableStateFlow(ContentAssistantUiState(type = type))
    val state: StateFlow<ContentAssistantUiState> = _state.asStateFlow()

    fun onIntent(intent: ContentAssistantIntent) {
        when (intent) {
            is ContentAssistantIntent.InputChanged -> _state.update { it.copy(input = intent.value) }
            is ContentAssistantIntent.AppendInput -> {
                val added = intent.text.trim()
                if (added.isBlank()) return
                _state.update { s ->
                    val merged = if (s.input.isBlank()) added else s.input.trimEnd() + "\n" + added
                    s.copy(input = merged)
                }
            }
            ContentAssistantIntent.ToggleVk -> _state.update { it.copy(vkSelected = !it.vkSelected) }
            ContentAssistantIntent.ToggleOk -> _state.update { it.copy(okSelected = !it.okSelected) }
            ContentAssistantIntent.ToggleMax -> _state.update { it.copy(maxSelected = !it.maxSelected) }
            ContentAssistantIntent.CreateContent -> {
                val s = _state.value
                val text = s.input.trim()
                if (text.isEmpty() || s.loading) return
                viewModelScope.launch {
                    _state.update { it.copy(loading = true) }
                    val reply = sendAndGetReply(text)
                    val platforms = buildList {
                        if (_state.value.vkSelected) add("VK")
                        if (_state.value.okSelected) add("OK")
                        if (_state.value.maxSelected) add("MAX")
                    }
                    contentRepository.createMaterial(
                        ContentMaterial(
                            id = UUID.randomUUID().toString(),
                            type = type,
                            status = ContentStatus.DRAFT,
                            title = firstNonEmptyLine(reply) ?: russianTypeName(type),
                            preview = null,
                            body = reply ?: text,
                            platforms = platforms,
                        ),
                    )
                    _state.update { it.copy(loading = false, created = true) }
                }
            }
        }
    }

    /** Точное распознавание диктовки (SpeechKit с пунктуацией). */
    suspend fun transcribe(wavBytes: ByteArray): DomainResult<String> =
        conversationRepository.transcribe(wavBytes)

    /** Извлечение текста из документа на сервере (docx/pdf/xlsx/…). */
    suspend fun readFile(fileName: String, bytes: ByteArray): DomainResult<String> =
        conversationRepository.readFile(fileName, bytes)

    private suspend fun sendAndGetReply(text: String): String? {
        val prompt = "Сгенерируй контент типа ${russianTypeName(type)} по контексту: $text"
        return when (val result = conversationRepository.sendMessage(DEFAULT_CONVERSATION, prompt)) {
            is DomainResult.Success -> result.data.content?.trim()?.takeIf { it.isNotEmpty() }
            is DomainResult.Error -> null
        }
    }
}

private fun firstNonEmptyLine(text: String?): String? =
    text?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }

private fun russianTypeName(type: ContentMaterialType): String = when (type) {
    ContentMaterialType.NEWS -> "Новость"
    ContentMaterialType.EVENT -> "Мероприятие"
    ContentMaterialType.PROJECT -> "Проект"
    ContentMaterialType.SUPPORT_MEASURE -> "Мера поддержки"
    ContentMaterialType.TEAM_MEMBER -> "Сотрудник"
}

@Composable
fun ContentAssistantScreen(
    onBack: () -> Unit,
    onNavigate: (Route) -> Unit,
    viewModel: ContentAssistantViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var recording by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val name = withContext(Dispatchers.IO) { DocumentTextExtractor.fileName(context, uri) }
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }
                if (bytes != null && bytes.isNotEmpty()) {
                    val text = when (val r = withContext(Dispatchers.IO) {
                        viewModel.readFile(name, bytes)
                    }) {
                        is DomainResult.Success -> r.data
                        // Сервер не смог — локальный фолбэк (docx/odt/txt).
                        is DomainResult.Error -> withContext(Dispatchers.IO) {
                            DocumentTextExtractor.extract(context, uri)
                        }
                    }
                    if (!text.isNullOrBlank()) {
                        viewModel.onIntent(ContentAssistantIntent.AppendInput(text))
                    }
                }
            }
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* после выдачи разрешения — просто повторно нажмите «Голос» */ }

    LaunchedEffect(state.created) {
        if (state.created) onNavigate(Route.ContentApproval)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.content_assistant_title), onNavigationClick = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.content_type) + ": " + stringResource(typeLabel(state.type)),
                style = MaterialTheme.typography.titleMedium,
            )
            OutlinedTextField(
                value = state.input,
                onValueChange = { viewModel.onIntent(ContentAssistantIntent.InputChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.content_assistant_input_label)) },
                placeholder = { Text(stringResource(R.string.content_assistant_input_hint)) },
                minLines = 4,
            )

            // Голос: зажать — диктовка (SpeechKit, точная + пунктуация).
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectTapGestures(onPress = {
                            if (AudioRecorderHelper.hasPermission(context)) {
                                val session = AudioRecorderSession()
                                if (session.start()) {
                                    dictationSession = session
                                    recording = true
                                }
                            } else {
                                audioPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                            }
                            tryAwaitRelease()
                            val session = dictationSession
                            dictationSession = null
                            recording = false
                            if (session != null) {
                                val pcm = withContext(Dispatchers.IO) { session.stop() }
                                if (pcm.isNotEmpty()) {
                                    val wav = AudioRecorderHelper.pcmToWav(pcm, AudioRecorderSession.SAMPLE_RATE)
                                    AppLog.d("ContentAssistant", "dictation pcm=${pcm.size}B")
                                    val text = withContext(Dispatchers.IO) {
                                        when (val r = viewModel.transcribe(wav)) {
                                            is DomainResult.Success ->
                                                r.data.ifBlank { localFallback(context, pcm) }
                                            is DomainResult.Error -> localFallback(context, pcm)
                                        }
                                    }
                                    if (text.isNotBlank()) {
                                        viewModel.onIntent(ContentAssistantIntent.AppendInput(text))
                                    }
                                }
                            }
                        })
                    },
                contentAlignment = Alignment.Center,
            ) {
                OutlinedButton(
                    onClick = {},
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !recording,
                ) {
                    Text(
                        if (recording) stringResource(R.string.content_assistant_recording)
                        else stringResource(R.string.content_assistant_voice),
                    )
                }
            }

            // Файл: добавляет содержимое текстового файла в контекст.
            OutlinedButton(
                onClick = { filePicker.launch(arrayOf("*/*")) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.content_assistant_upload))
            }

            Text(
                stringResource(R.string.content_platforms),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.onIntent(ContentAssistantIntent.ToggleVk) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = state.vkSelected, onCheckedChange = null)
                Text(stringResource(R.string.publication_platform_vk))
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.onIntent(ContentAssistantIntent.ToggleOk) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = state.okSelected, onCheckedChange = null)
                Text(stringResource(R.string.publication_platform_ok))
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.onIntent(ContentAssistantIntent.ToggleMax) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = state.maxSelected, onCheckedChange = null)
                Text(stringResource(R.string.content_assistant_max))
            }
            Text(
                stringResource(R.string.content_assistant_platforms_hint),
                style = MaterialTheme.typography.bodySmall,
            )

            Button(
                onClick = { viewModel.onIntent(ContentAssistantIntent.CreateContent) },
                modifier = Modifier.fillMaxWidth(),
                enabled = state.input.isNotBlank() && !state.loading,
            ) {
                Text(stringResource(R.string.content_assistant_create))
            }
            if (state.loading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

/** Локальный фолбэк диктовки (Vosk + нормализация) при сбое облака. */
private suspend fun localFallback(context: android.content.Context, pcm: ByteArray): String {
    val raw = withContext(Dispatchers.IO) { LocalSpeechRecognizer.transcribe(context, pcm) }
    return TextNormalizer.normalize(raw)
}

private fun typeLabel(type: ContentMaterialType): Int = when (type) {
    ContentMaterialType.NEWS -> R.string.content_type_news
    ContentMaterialType.EVENT -> R.string.content_type_event
    ContentMaterialType.PROJECT -> R.string.content_type_project
    ContentMaterialType.SUPPORT_MEASURE -> R.string.content_type_support_measure
    ContentMaterialType.TEAM_MEMBER -> R.string.content_type_team_member
}
