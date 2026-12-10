package ru.svoytil.v2.ui.screens.calendar

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.svoytil.v2.R
import ru.svoytil.v2.domain.model.CalendarEvent
import ru.svoytil.v2.domain.model.CalendarEventType
import ru.svoytil.v2.domain.repository.CalendarRepository
import ru.svoytil.v2.ui.components.AppTopBar
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject

data class CalendarEventEditorUiState(
    val type: CalendarEventType = CalendarEventType.EVENT,
    val title: String = "",
    val date: String = "",
    val time: String = "",
    val endTime: String = "",
    val location: String = "",
    val reminderMinutes: Int? = null,
    val saving: Boolean = false,
    val error: String? = null,
)

sealed interface CalendarEventEditorIntent {
    data class TitleChanged(val value: String) : CalendarEventEditorIntent
    data class DateChanged(val value: String) : CalendarEventEditorIntent
    data class TimeChanged(val value: String) : CalendarEventEditorIntent
    data class EndTimeChanged(val value: String) : CalendarEventEditorIntent
    data class LocationChanged(val value: String) : CalendarEventEditorIntent
    data class ReminderChanged(val minutes: Int?) : CalendarEventEditorIntent
}

@HiltViewModel
class CalendarEventEditorViewModel @Inject constructor(
    private val calendarRepository: CalendarRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val editingId: String? = savedStateHandle.get<String>("id")
    val isEdit: Boolean get() = editingId != null
    private var original: CalendarEvent? = null

    // B-С2: тип и выбранный день — из аргументов маршрута, не @Singleton-держателя.
    private val createType: CalendarEventType =
        savedStateHandle.get<String>(ru.svoytil.v2.ui.navigation.Route.CalendarCreate.ARG_TYPE)
            ?.let { runCatching { CalendarEventType.valueOf(it) }.getOrNull() }
            ?: CalendarEventType.EVENT
    private val createDate: String =
        savedStateHandle.get<String>(ru.svoytil.v2.ui.navigation.Route.CalendarCreate.ARG_DATE).orEmpty()

    private val _state = MutableStateFlow(
        CalendarEventEditorUiState(
            type = createType,
            date = createDate,
        ),
    )
    val state: StateFlow<CalendarEventEditorUiState> = _state.asStateFlow()

    init {
        editingId?.let { id ->
            viewModelScope.launch {
                calendarRepository.observeEvent(id).first()?.let { event ->
                    original = event
                    prefill(event)
                }
            }
        }
    }

    fun onIntent(intent: CalendarEventEditorIntent) {
        when (intent) {
            is CalendarEventEditorIntent.TitleChanged -> _state.update { it.copy(title = intent.value) }
            is CalendarEventEditorIntent.DateChanged -> _state.update { it.copy(date = intent.value) }
            is CalendarEventEditorIntent.TimeChanged -> _state.update { it.copy(time = intent.value) }
            is CalendarEventEditorIntent.EndTimeChanged -> _state.update { it.copy(endTime = intent.value) }
            is CalendarEventEditorIntent.LocationChanged -> _state.update { it.copy(location = intent.value) }
            is CalendarEventEditorIntent.ReminderChanged -> _state.update { it.copy(reminderMinutes = intent.minutes) }
        }
    }

    private fun prefill(event: CalendarEvent) {
        val zone = ZoneId.systemDefault()
        val start = runCatching { Instant.parse(event.startAt.orEmpty()).atZone(zone) }.getOrNull()
        val end = runCatching { event.endAt?.let { Instant.parse(it).atZone(zone) } }.getOrNull()
        _state.update {
            it.copy(
                type = event.type,
                title = event.title,
                date = start?.toLocalDate()?.toString().orEmpty(),
                time = if (event.allDay) "" else start?.toLocalTime()?.toString()?.take(5).orEmpty(),
                endTime = if (event.allDay) "" else end?.toLocalTime()?.toString()?.take(5).orEmpty(),
                location = event.location.orEmpty(),
                reminderMinutes = event.reminderMinutes,
            )
        }
    }

    /** Сохраняет событие (создаёт или обновляет); возвращает true при успехе. */
    suspend fun save(): Boolean {
        val s = _state.value
        if (s.title.isBlank()) return false
        val allDay = s.type == CalendarEventType.BIRTHDAY || s.time.isBlank()
        val startAt = buildIso(s.date.trim(), s.time, allDay) ?: return false
        val endAt = if (s.type == CalendarEventType.EVENT && !allDay && s.endTime.isNotBlank()) {
            buildIso(s.date.trim(), s.endTime, false)
        } else {
            null
        }
        _state.update { it.copy(saving = true, error = null) }
        return try {
            val event = CalendarEvent(
                id = editingId ?: UUID.randomUUID().toString(),
                type = s.type,
                title = s.title,
                description = original?.description,
                location = s.location.ifBlank { null },
                allDay = allDay,
                startAt = startAt,
                endAt = endAt,
                recurrenceRule = original?.recurrenceRule,
                reminderMinutes = s.reminderMinutes,
            )
            if (editingId == null) calendarRepository.createEvent(event)
            else calendarRepository.updateEvent(event)
            true
        } catch (e: Exception) {
            _state.update { it.copy(error = e.message ?: "Ошибка сохранения") }
            false
        } finally {
            _state.update { it.copy(saving = false) }
        }
    }

    /** Удаляет редактируемое событие; возвращает true при успехе. */
    suspend fun delete(): Boolean {
        val id = editingId ?: return false
        _state.update { it.copy(saving = true, error = null) }
        return try {
            calendarRepository.deleteEvent(id)
            true
        } catch (e: Exception) {
            _state.update { it.copy(error = e.message ?: "Ошибка удаления") }
            false
        } finally {
            _state.update { it.copy(saving = false) }
        }
    }
}

/** Дата+время -> ISO 8601 UTC (как в CalendarRepository). null — если дата/время невалидны.
 *  Время трактуется в часовом поясе устройства, а не как UTC. */
private fun buildIso(date: String, time: String?, allDay: Boolean): String? {
    val d = runCatching { LocalDate.parse(date) }.getOrNull() ?: return null
    val zone = ZoneId.systemDefault()
    if (allDay || time.isNullOrBlank()) {
        return d.atStartOfDay(zone).toInstant().toString()
    }
    val t = runCatching { LocalTime.parse(time) }.getOrNull() ?: return null
    return d.atTime(t).atZone(zone).toInstant().toString()
}

private data class ReminderPreset(val minutes: Int?, val label: String)

private val reminderPresets = listOf(
    ReminderPreset(null, "Без напоминания"),
    ReminderPreset(10, "За 10 минут"),
    ReminderPreset(30, "За 30 минут"),
    ReminderPreset(60, "За 1 час"),
    ReminderPreset(1440, "За 1 день"),
)

@Composable
fun CalendarEventEditorScreen(
    onBack: () -> Unit,
    onNavigate: (ru.svoytil.v2.ui.navigation.Route) -> Unit,
    viewModel: CalendarEventEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showDeleteConfirm by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(
            title = stringResource(
                if (viewModel.isEdit) R.string.calendar_edit_title else R.string.calendar_create_title,
            ),
            onNavigationClick = onBack,
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                typeLabel(state.type),
                style = MaterialTheme.typography.titleMedium,
            )
            OutlinedTextField(
                value = state.title,
                onValueChange = { viewModel.onIntent(CalendarEventEditorIntent.TitleChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (state.type == CalendarEventType.BIRTHDAY) "Имя" else "Название") },
                singleLine = true,
            )
            OutlinedButton(
                onClick = { showDatePicker(context, state.date) { viewModel.onIntent(CalendarEventEditorIntent.DateChanged(it)) } },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (state.date.isBlank()) "Выбрать дату" else "Дата: ${state.date}")
            }
            if (state.type != CalendarEventType.BIRTHDAY) {
                OutlinedButton(
                    onClick = { showTimePicker(context, state.time) { viewModel.onIntent(CalendarEventEditorIntent.TimeChanged(it)) } },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.time.isBlank()) "Выбрать время" else "Время: ${state.time}")
                }
                Text(
                    "Если время не указано — бронируется весь день",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when (state.type) {
                CalendarEventType.EVENT -> {
                    OutlinedButton(
                        onClick = { showTimePicker(context, state.endTime) { viewModel.onIntent(CalendarEventEditorIntent.EndTimeChanged(it)) } },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (state.endTime.isBlank()) "Выбрать время окончания" else "Окончание: ${state.endTime}")
                    }
                    OutlinedTextField(
                        value = state.location,
                        onValueChange = { viewModel.onIntent(CalendarEventEditorIntent.LocationChanged(it)) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.content_field_location)) },
                        singleLine = true,
                    )
                    ReminderSelector(
                        selected = state.reminderMinutes,
                        onSelect = { viewModel.onIntent(CalendarEventEditorIntent.ReminderChanged(it)) },
                    )
                }
                CalendarEventType.REMINDER -> ReminderSelector(
                    selected = state.reminderMinutes,
                    onSelect = { viewModel.onIntent(CalendarEventEditorIntent.ReminderChanged(it)) },
                )
                CalendarEventType.BIRTHDAY -> Unit
                CalendarEventType.TASK -> Unit // в новой форме не используется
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
                    scope.launch { if (viewModel.save()) onBack() }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = state.title.isNotBlank() && state.date.isNotBlank() && !state.saving,
            ) {
                Text(stringResource(R.string.action_save))
            }
            if (viewModel.isEdit) {
                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.saving,
                ) {
                    Text(
                        stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.calendar_delete_confirm_title)) },
            text = { Text(stringResource(R.string.calendar_delete_confirm_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        scope.launch { if (viewModel.delete()) onBack() }
                    },
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun ReminderSelector(selected: Int?, onSelect: (Int?) -> Unit) {
    Text("Напоминание", style = MaterialTheme.typography.titleSmall)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        reminderPresets.forEach { preset ->
            FilterChip(
                selected = selected == preset.minutes,
                onClick = { onSelect(preset.minutes) },
                label = { Text(preset.label) },
            )
        }
    }
}

@Composable
private fun typeLabel(type: CalendarEventType): String = when (type) {
    CalendarEventType.EVENT -> stringResource(R.string.calendar_type_event)
    CalendarEventType.REMINDER -> stringResource(R.string.calendar_type_reminder)
    CalendarEventType.BIRTHDAY -> stringResource(R.string.calendar_type_birthday)
    CalendarEventType.TASK -> stringResource(R.string.calendar_type_task)
}

/** Диалог выбора времени (как в v1), возвращает «ЧЧ:ММ». */
private fun showTimePicker(context: Context, initial: String, onResult: (String) -> Unit) {
    val parts = initial.split(":")
    val hour = parts.getOrNull(0)?.toIntOrNull() ?: 9
    val minute = parts.getOrNull(1)?.toIntOrNull() ?: 0
    TimePickerDialog(context, { _, h, m -> onResult("%02d:%02d".format(h, m)) }, hour, minute, true).show()
}

/** Диалог выбора даты (как в v1), возвращает «ГГГГ-ММ-ДД». */
private fun showDatePicker(context: Context, initial: String, onResult: (String) -> Unit) {
    val today = LocalDate.now()
    val d = runCatching { LocalDate.parse(initial) }.getOrDefault(today)
    DatePickerDialog(
        context,
        { _, y, m, day -> onResult("%04d-%02d-%02d".format(y, m + 1, day)) },
        d.year,
        d.monthValue - 1,
        d.dayOfMonth,
    ).show()
}
