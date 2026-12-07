package ru.svoytil.v2.ui.screens.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import ru.svoytil.v2.R
import ru.svoytil.v2.domain.model.CalendarEvent
import ru.svoytil.v2.domain.model.CalendarEventType
import ru.svoytil.v2.domain.repository.CalendarRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.navigation.Route
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

data class CalendarUiState(
    val yearMonth: YearMonth = YearMonth.now(),
    val events: List<CalendarEvent> = emptyList(),
    val isLoading: Boolean = true,
) {
    val title: String
        get() = yearMonth.format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.forLanguageTag("ru")))
}

sealed interface CalendarIntent {
    data object PrevMonth : CalendarIntent
    data object NextMonth : CalendarIntent
    data class StartCreate(val type: CalendarEventType, val date: String?) : CalendarIntent
}

@HiltViewModel
class CalendarViewModel @Inject constructor(
    private val calendarRepository: CalendarRepository,
    private val creationSelection: CalendarCreationSelection,
) : ViewModel() {

    private val month = MutableStateFlow(YearMonth.now())

    val state = month.flatMapLatest { ym ->
        val from = ym.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC).toString()
        val to = ym.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC).toString()
        calendarRepository.observeEvents(from, to).map { list ->
            CalendarUiState(yearMonth = ym, events = list, isLoading = false)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CalendarUiState(),
    )

    fun onIntent(intent: CalendarIntent) {
        when (intent) {
            CalendarIntent.PrevMonth -> month.value = month.value.minusMonths(1)
            CalendarIntent.NextMonth -> month.value = month.value.plusMonths(1)
            is CalendarIntent.StartCreate -> {
                creationSelection.type = intent.type
                creationSelection.date = intent.date
            }
        }
    }
}

private val WEEK_DAYS = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")

@Composable
fun CalendarScreen(
    onBack: () -> Unit,
    onNavigate: (Route) -> Unit,
    viewModel: CalendarViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    var showCreateDialog by remember { mutableStateOf(false) }
    var selectedDate by remember { mutableStateOf<String?>(null) }

    val startCreate: (CalendarEventType) -> Unit = { type ->
        showCreateDialog = false
        viewModel.onIntent(CalendarIntent.StartCreate(type, selectedDate))
        onNavigate(Route.CalendarCreate)
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.calendar_title),
                onNavigationClick = onBack,
                navigationIcon = Icons.AutoMirrored.Filled.ArrowBack,
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreateDialog = true }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.action_create))
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Шапка месяца: ‹ название ›
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = { viewModel.onIntent(CalendarIntent.PrevMonth) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.calendar_prev_month))
                }
                Text(state.title, style = MaterialTheme.typography.headlineSmall)
                IconButton(onClick = { viewModel.onIntent(CalendarIntent.NextMonth) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = stringResource(R.string.calendar_next_month))
                }
            }

            MonthGrid(
                yearMonth = state.yearMonth,
                events = state.events,
                selectedDate = selectedDate,
                onDayClick = { date ->
                    // Тап по дню выделяет его (список дел дня снизу); повторный тап снимает выделение.
                    selectedDate = if (selectedDate == date) null else date
                },
            )

            val bottomEvents = selectedDate?.let { d ->
                state.events.filter { it.startAt?.startsWith(d) == true }
            } ?: state.events
            Text(
                if (selectedDate != null) stringResource(R.string.calendar_day_title) else stringResource(R.string.calendar_upcoming),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(16.dp),
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(bottomEvents, key = { it.id }) { event ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onNavigate(Route.CalendarDay(event.startAt?.substringBefore('T').orEmpty())) },
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(event.title, style = MaterialTheme.typography.titleMedium)
                            event.location?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                            formatEventTime(event.startAt).takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            confirmButton = {},
            title = { Text(stringResource(R.string.calendar_create_title)) },
            text = {
                Column {
                    TextButton(
                        onClick = { startCreate(CalendarEventType.EVENT) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.calendar_type_event))
                    }
                    TextButton(
                        onClick = { startCreate(CalendarEventType.REMINDER) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.calendar_type_reminder))
                    }
                    TextButton(
                        onClick = { startCreate(CalendarEventType.BIRTHDAY) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.calendar_type_birthday))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun MonthGrid(
    yearMonth: YearMonth,
    events: List<CalendarEvent>,
    selectedDate: String?,
    onDayClick: (String) -> Unit,
) {
    val daysInMonth = yearMonth.lengthOfMonth()
    // Пн=0..Вс=6 (java.time: Monday=1..Sunday=7)
    val leadingBlanks = (yearMonth.atDay(1).dayOfWeek.value + 6) % 7
    val weeks = (leadingBlanks + daysInMonth + 6) / 7

    val eventsByDay: Map<Int, Int> = remember(yearMonth, events) {
        events.groupingBy { event ->
            runCatching {
                LocalDate.parse(event.startAt?.substringBefore('T').orEmpty()).dayOfMonth
            }.getOrDefault(0)
        }.eachCount()
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth()) {
            WEEK_DAYS.forEach { day ->
                Text(
                    day,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        var cell = 0
        repeat(weeks) {
            Row(modifier = Modifier.fillMaxWidth()) {
                repeat(7) {
                    val dayNum = cell - leadingBlanks + 1
                    val inMonth = dayNum in 1..daysInMonth
                    val isSelected = inMonth && selectedDate == yearMonth.atDay(dayNum).toString()
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .then(if (isSelected) Modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape) else Modifier)
                            .let { if (inMonth) it.clickable { onDayClick(yearMonth.atDay(dayNum).toString()) } else it },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (inMonth) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(dayNum.toString(), style = MaterialTheme.typography.bodyMedium)
                                if ((eventsByDay[dayNum] ?: 0) > 0) {
                                    Box(
                                        Modifier
                                            .size(6.dp)
                                            .background(MaterialTheme.colorScheme.primary, CircleShape),
                                    )
                                }
                            }
                        }
                    }
                    cell++
                }
            }
        }
    }
}

/** Формат «дд.мм.гггг ЧЧ:мм» из ISO-8601 (в часовом поясе устройства). */
private fun formatEventTime(startAt: String?): String {
    if (startAt.isNullOrBlank()) return ""
    return runCatching {
        val zdt = Instant.parse(startAt).atZone(ZoneId.systemDefault())
        zdt.format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
    }.getOrDefault("")
}
