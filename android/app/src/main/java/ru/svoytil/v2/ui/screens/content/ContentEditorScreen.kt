package ru.svoytil.v2.ui.screens.content

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.svoytil.v2.R
import ru.svoytil.v2.data.datastore.PreferencesDataStore
import ru.svoytil.v2.domain.model.ContentMaterial
import ru.svoytil.v2.domain.model.ContentMaterialType
import ru.svoytil.v2.domain.model.ContentStatus
import ru.svoytil.v2.domain.repository.ContentRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.navigation.Route
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

data class ContentEditorUiState(
    val type: ContentMaterialType = ContentMaterialType.NEWS,
    val title: String = "",
    val preview: String = "",
    val body: String = "",
    // Тип-специфичные поля (контракт content_contract)
    val vkVideoUrl: String = "",
    val rutubeIframe: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val location: String = "",
    val address: String = "",
    val registrationDeadline: String = "",
    val maxParticipants: String = "",
    val isActive: Boolean = true,
    val saving: Boolean = false,
    val error: String? = null,
)

sealed interface ContentEditorIntent {
    data class TitleChanged(val value: String) : ContentEditorIntent
    data class PreviewChanged(val value: String) : ContentEditorIntent
    data class BodyChanged(val value: String) : ContentEditorIntent
    data class VkVideoUrlChanged(val value: String) : ContentEditorIntent
    data class RutubeIframeChanged(val value: String) : ContentEditorIntent
    data class StartDateChanged(val value: String) : ContentEditorIntent
    data class EndDateChanged(val value: String) : ContentEditorIntent
    data class LocationChanged(val value: String) : ContentEditorIntent
    data class AddressChanged(val value: String) : ContentEditorIntent
    data class RegistrationDeadlineChanged(val value: String) : ContentEditorIntent
    data class MaxParticipantsChanged(val value: String) : ContentEditorIntent
    data class IsActiveChanged(val value: Boolean) : ContentEditorIntent
}

@Serializable
private data class ContentDraft(
    val title: String = "",
    val preview: String = "",
    val body: String = "",
    val vkVideoUrl: String = "",
    val rutubeIframe: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val location: String = "",
    val address: String = "",
    val registrationDeadline: String = "",
    val maxParticipants: String = "",
    val isActive: Boolean = true,
)

@HiltViewModel
class ContentEditorViewModel @Inject constructor(
    private val contentRepository: ContentRepository,
    private val preferencesDataStore: PreferencesDataStore,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val editId: String = savedStateHandle[Route.ContentEdit.ARG_ID] ?: ""
    val isEdit: Boolean = editId.isNotBlank()

    // B-С2: тип нового материала приходит аргументом маршрута (не @Singleton-держателем).
    private val createType: ContentMaterialType =
        savedStateHandle.get<String>(Route.ContentCreate.ARG_TYPE)
            ?.let { runCatching { ContentMaterialType.valueOf(it) }.getOrNull() }
            ?: ContentMaterialType.NEWS

    private val _state = MutableStateFlow(ContentEditorUiState(type = createType))
    val state: StateFlow<ContentEditorUiState> = _state.asStateFlow()

    private val json = Json { ignoreUnknownKeys = true }

    init {
        viewModelScope.launch {
            if (isEdit) {
                // Редактирование существующего материала: грузим и подставляем поля.
                contentRepository.observeMaterial(editId).collect { m ->
                    if (m != null && !_state.value.saving) {
                        applyMaterial(m)
                    }
                }
            } else {
                // Автосохранённый черновик нового материала этого типа.
                val type = _state.value.type
                val draft = preferencesDataStore.getContentDraft(type.name)
                    ?.let { runCatching { json.decodeFromString<ContentDraft>(it) }.getOrNull() }
                if (draft != null) {
                    _state.update {
                        it.copy(
                            title = draft.title,
                            preview = draft.preview,
                            body = draft.body,
                            vkVideoUrl = draft.vkVideoUrl,
                            rutubeIframe = draft.rutubeIframe,
                            startDate = draft.startDate,
                            endDate = draft.endDate,
                            location = draft.location,
                            address = draft.address,
                            registrationDeadline = draft.registrationDeadline,
                            maxParticipants = draft.maxParticipants,
                            isActive = draft.isActive,
                        )
                    }
                }
            }
        }
    }

    private fun applyMaterial(m: ContentMaterial) {
        val fields = runCatching { json.parseToJsonElement(m.structuredDataJson) as? kotlinx.serialization.json.JsonObject }
            .getOrNull()
        _state.update {
            it.copy(
                type = m.type,
                title = m.title,
                preview = m.preview.orEmpty(),
                body = m.body.orEmpty(),
                vkVideoUrl = fields?.get("vk_video_url")?.let { v -> jsonPrimitiveOrNull(v) } ?: "",
                rutubeIframe = fields?.get("rutube_iframe")?.let { v -> jsonPrimitiveOrNull(v) } ?: "",
                startDate = fields?.get("start_date")?.let { v -> jsonPrimitiveOrNull(v) } ?: "",
                endDate = fields?.get("end_date")?.let { v -> jsonPrimitiveOrNull(v) } ?: "",
                location = fields?.get("location")?.let { v -> jsonPrimitiveOrNull(v) } ?: "",
                address = fields?.get("address")?.let { v -> jsonPrimitiveOrNull(v) } ?: "",
                registrationDeadline = fields?.get("registration_deadline")?.let { v -> jsonPrimitiveOrNull(v) } ?: "",
                maxParticipants = fields?.get("max_participants")?.let { v -> jsonPrimitiveOrNull(v) } ?: "",
                isActive = fields?.get("is_active")?.let { v -> v is kotlinx.serialization.json.JsonPrimitive && v.content == "true" } ?: true,
            )
        }
    }

    private fun jsonPrimitiveOrNull(e: kotlinx.serialization.json.JsonElement): String? =
        (e as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim('"')

    fun onIntent(intent: ContentEditorIntent) {
        when (intent) {
            is ContentEditorIntent.TitleChanged -> _state.update { it.copy(title = intent.value) }
            is ContentEditorIntent.PreviewChanged -> _state.update { it.copy(preview = intent.value) }
            is ContentEditorIntent.BodyChanged -> _state.update { it.copy(body = intent.value) }
            is ContentEditorIntent.VkVideoUrlChanged -> _state.update { it.copy(vkVideoUrl = intent.value) }
            is ContentEditorIntent.RutubeIframeChanged -> _state.update { it.copy(rutubeIframe = intent.value) }
            is ContentEditorIntent.StartDateChanged -> _state.update { it.copy(startDate = intent.value) }
            is ContentEditorIntent.EndDateChanged -> _state.update { it.copy(endDate = intent.value) }
            is ContentEditorIntent.LocationChanged -> _state.update { it.copy(location = intent.value) }
            is ContentEditorIntent.AddressChanged -> _state.update { it.copy(address = intent.value) }
            is ContentEditorIntent.RegistrationDeadlineChanged ->
                _state.update { it.copy(registrationDeadline = intent.value) }
            is ContentEditorIntent.MaxParticipantsChanged -> _state.update { it.copy(maxParticipants = intent.value) }
            is ContentEditorIntent.IsActiveChanged -> _state.update { it.copy(isActive = intent.value) }
        }
        persistDraft()
    }

    private fun persistDraft() {
        val s = _state.value
        val draft = ContentDraft(
            title = s.title,
            preview = s.preview,
            body = s.body,
            vkVideoUrl = s.vkVideoUrl,
            rutubeIframe = s.rutubeIframe,
            startDate = s.startDate,
            endDate = s.endDate,
            location = s.location,
            address = s.address,
            registrationDeadline = s.registrationDeadline,
            maxParticipants = s.maxParticipants,
            isActive = s.isActive,
        )
        viewModelScope.launch {
            preferencesDataStore.setContentDraft(s.type.name, json.encodeToString(ContentDraft.serializer(), draft))
        }
    }

    /** Отправляет на генерацию: создаёт черновик и сразу ставит «на согласование». */
    suspend fun submit(): Boolean {
        val s = _state.value
        if (s.title.isBlank()) return false
        val missing = s.missingRequiredFields()
        if (missing != null) {
            _state.update { it.copy(error = missing) }
            return false
        }
        val dateError = s.validateDateOrder()
        if (dateError != null) {
            _state.update { it.copy(error = dateError) }
            return false
        }
        _state.update { it.copy(saving = true, error = null) }
        return try {
            val material = ContentMaterial(
                id = if (isEdit) editId else UUID.randomUUID().toString(),
                type = s.type,
                status = ContentStatus.DRAFT,
                title = s.title,
                preview = s.preview.ifBlank { null },
                body = s.body.ifBlank { null },
                structuredDataJson = s.buildFieldsJson(),
            )
            val result = if (isEdit) {
                contentRepository.updateMaterial(material)
            } else {
                contentRepository.createAndSubmit(material)
            }
            if (result is ru.svoytil.v2.domain.model.DomainResult.Success) {
                // Черновик сбрасываем только после успешной отправки (новый материал).
                if (!isEdit) preferencesDataStore.clearContentDraft(s.type.name)
                true
            } else {
                val msg = (result as ru.svoytil.v2.domain.model.DomainResult.Error).message
                Log.e(TAG, "content submit failed: $msg", result.cause)
                _state.update { it.copy(error = "Что-то пошло не так") }
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "content submit exception", e)
            _state.update { it.copy(error = "Что-то пошло не так") }
            false
        } finally {
            _state.update { it.copy(saving = false) }
        }
    }

    private companion object {
        const val TAG = "ContentEditor"
    }
}

private fun ContentEditorUiState.buildFieldsJson(): String {
    val json = buildJsonObject {
        when (type) {
            ContentMaterialType.NEWS -> {
                if (vkVideoUrl.isNotBlank()) put("vk_video_url", vkVideoUrl)
                if (rutubeIframe.isNotBlank()) put("rutube_iframe", rutubeIframe)
            }
            ContentMaterialType.EVENT -> {
                // Сервер ждёт полный ISO datetime (с секундами).
                if (startDate.isNotBlank()) put("start_date", toIsoDateTime(startDate))
                if (endDate.isNotBlank()) put("end_date", toIsoDateTime(endDate))
                if (location.isNotBlank()) put("location", location)
                if (address.isNotBlank()) put("address", address)
                if (registrationDeadline.isNotBlank()) put("registration_deadline", toIsoDateTime(registrationDeadline))
                if (maxParticipants.isNotBlank()) put("max_participants", maxParticipants.toIntOrNull() ?: 0)
                if (rutubeIframe.isNotBlank()) put("rutube_iframe", rutubeIframe)
            }
            ContentMaterialType.PROJECT -> {
                // Сервер ждёт дату (date, без времени).
                if (startDate.isNotBlank()) put("start_date", toIsoDate(startDate))
                if (endDate.isNotBlank()) put("end_date", toIsoDate(endDate))
                put("is_active", isActive)
            }
            else -> Unit
        }
    }
    return json.toString()
}

/** Возвращает сообщение о незаполненных обязательных полях (или null, если всё ок). */
private fun ContentEditorUiState.missingRequiredFields(): String? {
    return when (type) {
        ContentMaterialType.EVENT -> {
            val missing = buildList {
                if (startDate.isBlank()) add("дата начала")
                if (endDate.isBlank()) add("дата окончания")
                if (location.isBlank()) add("место")
            }
            if (missing.isNotEmpty()) "Заполните обязательные поля: ${missing.joinToString(", ")}" else null
        }
        ContentMaterialType.PROJECT ->
            if (startDate.isBlank()) "Заполните обязательное поле: дата начала" else null
        else -> null
    }
}

/** Проверяет порядок дат (конец ≥ начало; крайний срок ≤ начало). Возвращает ошибку или null. */
private fun ContentEditorUiState.validateDateOrder(): String? {
    if (type != ContentMaterialType.EVENT) return null
    val start = startDate.take(16)
    val end = endDate.take(16)
    val deadline = registrationDeadline.take(16)
    if (start.isNotBlank() && end.isNotBlank() && end < start) {
        return "Время окончания не может быть раньше начала"
    }
    if (start.isNotBlank() && deadline.isNotBlank() && deadline > start) {
        return "Крайний срок регистрации не может быть позже начала мероприятия"
    }
    return null
}

@Composable
fun ContentEditorScreen(
    onBack: () -> Unit,
    onNavigate: (Route) -> Unit,
    viewModel: ContentEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.content_create_title), onNavigationClick = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Кнопка диалога с ИИ-помощником (заполнить контент по контексту)
            OutlinedButton(
                onClick = { onNavigate(Route.ContentAssistant(state.type.name)) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.content_ask_ai))
            }
            Text(
                stringResource(R.string.content_type) + ": " + stringResource(typeLabel(state.type)),
                style = MaterialTheme.typography.titleMedium,
            )
            OutlinedTextField(
                value = state.title,
                onValueChange = { viewModel.onIntent(ContentEditorIntent.TitleChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.content_field_title)) },
                singleLine = true,
            )
            OutlinedTextField(
                value = state.preview,
                onValueChange = { viewModel.onIntent(ContentEditorIntent.PreviewChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.content_field_preview)) },
            )
            OutlinedTextField(
                value = state.body,
                onValueChange = { viewModel.onIntent(ContentEditorIntent.BodyChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.content_field_body)) },
            )
            when (state.type) {
                ContentMaterialType.NEWS -> {
                    OutlinedTextField(state.vkVideoUrl, { viewModel.onIntent(ContentEditorIntent.VkVideoUrlChanged(it)) },
                        Modifier.fillMaxWidth(), label = { Text("Ссылка на видео ВК") }, singleLine = true)
                    OutlinedTextField(state.rutubeIframe, { viewModel.onIntent(ContentEditorIntent.RutubeIframeChanged(it)) },
                        Modifier.fillMaxWidth(), label = { Text("Iframe Rutube") }, singleLine = true)
                }
                ContentMaterialType.EVENT -> {
                    DateTimeField(
                        label = "Дата и время начала (обязательно)",
                        value = state.startDate,
                        context = context,
                        onChange = { viewModel.onIntent(ContentEditorIntent.StartDateChanged(it)) },
                    )
                    DateTimeField(
                        label = "Дата и время окончания (обязательно)",
                        value = state.endDate,
                        context = context,
                        onChange = { viewModel.onIntent(ContentEditorIntent.EndDateChanged(it)) },
                    )
                    OutlinedTextField(state.location, { viewModel.onIntent(ContentEditorIntent.LocationChanged(it)) },
                        Modifier.fillMaxWidth(), label = { Text("Место (обязательно)") }, singleLine = true)
                    OutlinedTextField(state.address, { viewModel.onIntent(ContentEditorIntent.AddressChanged(it)) },
                        Modifier.fillMaxWidth(), label = { Text("Адрес") }, singleLine = true)
                    DateTimeField(
                        label = "Крайний срок регистрации",
                        value = state.registrationDeadline,
                        context = context,
                        onChange = { viewModel.onIntent(ContentEditorIntent.RegistrationDeadlineChanged(it)) },
                    )
                    OutlinedTextField(state.maxParticipants, { viewModel.onIntent(ContentEditorIntent.MaxParticipantsChanged(it)) },
                        Modifier.fillMaxWidth(), label = { Text("Макс. участников (0 — без ограничений)") }, singleLine = true)
                    OutlinedTextField(state.rutubeIframe, { viewModel.onIntent(ContentEditorIntent.RutubeIframeChanged(it)) },
                        Modifier.fillMaxWidth(), label = { Text("Iframe Rutube") }, singleLine = true)
                }
                ContentMaterialType.PROJECT -> {
                    DateField(
                        label = "Дата начала (обязательно)",
                        value = state.startDate,
                        context = context,
                        onChange = { viewModel.onIntent(ContentEditorIntent.StartDateChanged(it)) },
                    )
                    DateField(
                        label = "Дата окончания",
                        value = state.endDate,
                        context = context,
                        onChange = { viewModel.onIntent(ContentEditorIntent.EndDateChanged(it)) },
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Активен", modifier = Modifier.weight(1f))
                        Switch(checked = state.isActive, onCheckedChange = { viewModel.onIntent(ContentEditorIntent.IsActiveChanged(it)) })
                    }
                }
                else -> Unit
            }
            if (state.error != null) {
                Text(
                    state.error!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Button(
                onClick = {
                    scope.launch {
                        if (viewModel.submit()) {
                            if (viewModel.isEdit) onBack() else onNavigate(Route.ContentApproval)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = state.title.isNotBlank() && state.missingRequiredFields() == null && !state.saving,
            ) {
                Text(
                    if (viewModel.isEdit) stringResource(R.string.action_save)
                    else stringResource(R.string.content_submit_generate),
                )
            }
        }
    }
}

private fun typeLabel(type: ContentMaterialType): Int = when (type) {
    ContentMaterialType.NEWS -> R.string.content_type_news
    ContentMaterialType.EVENT -> R.string.content_type_event
    ContentMaterialType.PROJECT -> R.string.content_type_project
    ContentMaterialType.SUPPORT_MEASURE -> R.string.content_type_support_measure
    ContentMaterialType.TEAM_MEMBER -> R.string.content_type_team_member
}

/** Кнопка выбора даты+времени (дата → время). Значение хранится как «ГГГГ-ММ-ДДTЧЧ:ММ». */
@Composable
private fun DateTimeField(
    label: String,
    value: String,
    context: Context,
    onChange: (String) -> Unit,
) {
    OutlinedButton(
        onClick = { showDateTimePicker(context, value, onChange) },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(if (value.isBlank()) label else "$label: ${formatDateTimeLabel(value)}")
    }
}

/** Кнопка выбора только даты. Значение хранится как «ГГГГ-ММ-ДД». */
@Composable
private fun DateField(
    label: String,
    value: String,
    context: Context,
    onChange: (String) -> Unit,
) {
    OutlinedButton(
        onClick = { showDateOnlyPicker(context, value, onChange) },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(if (value.isBlank()) label else "$label: ${formatDateLabel(value)}")
    }
}

private fun formatDateTimeLabel(value: String): String {
    // value = «ГГГГ-ММ-ДДTЧЧ:ММ» → «дд.мм.гггг ЧЧ:ММ»
    return runCatching {
        val parts = value.split("T")
        val date = parts[0].split("-")
        val time = parts.getOrNull(1)?.take(5) ?: "00:00"
        "${date[2]}.${date[1]}.${date[0]} $time"
    }.getOrDefault(value)
}

private fun formatDateLabel(value: String): String {
    // value = «ГГГГ-ММ-ДД» → «дд.мм.гггг»
    return runCatching {
        val date = value.split("-")
        "${date[2]}.${date[1]}.${date[0]}"
    }.getOrDefault(value)
}

/** Последовательный пикер: сначала дата, затем время. Возвращает «ГГГГ-ММ-ДДTЧЧ:ММ». */
private fun showDateTimePicker(context: Context, initial: String, onResult: (String) -> Unit) {
    val today = LocalDate.now()
    val parsed = runCatching {
        val parts = initial.split("T")
        val d = parts[0].split("-")
        Triple(d[0].toInt(), d[1].toInt(), d[2].toInt())
    }.getOrElse { Triple(today.year, today.monthValue, today.dayOfMonth) }

    DatePickerDialog(
        context,
        { _, y, m, day ->
            val datePart = "%04d-%02d-%02d".format(y, m + 1, day)
            val initialTime = runCatching { initial.split("T")[1] }.getOrDefault("")
            val hour = initialTime.take(2).toIntOrNull() ?: 9
            val minute = initialTime.drop(3).take(2).toIntOrNull() ?: 0
            TimePickerDialog(context, { _, h, mm ->
                onResult("%sT%02d:%02d".format(datePart, h, mm))
            }, hour, minute, true).show()
        },
        parsed.first,
        parsed.second - 1,
        parsed.third,
    ).show()
}

/** Пикер только даты. Возвращает «ГГГГ-ММ-ДД». */
private fun showDateOnlyPicker(context: Context, initial: String, onResult: (String) -> Unit) {
    val today = LocalDate.now()
    val d = runCatching { LocalDate.parse(initial.take(10)) }.getOrDefault(today)
    DatePickerDialog(
        context,
        { _, y, m, day -> onResult("%04d-%02d-%02d".format(y, m + 1, day)) },
        d.year,
        d.monthValue - 1,
        d.dayOfMonth,
    ).show()
}

/** «ГГГГ-ММ-ДДTЧЧ:ММ» → «ГГГГ-ММ-ДДTЧЧ:ММ:00» (полный ISO datetime для сервера). */
private fun toIsoDateTime(value: String): String =
    if (value.contains("T") && value.length == 16) "$value:00" else value

/** «ГГГГ-ММ-ДДT…» / «ГГГГ-ММ-ДД» → только дата «ГГГГ-ММ-ДД» (для PROJECT). */
private fun toIsoDate(value: String): String = value.take(10)
