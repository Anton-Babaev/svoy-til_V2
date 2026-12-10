package ru.svoytil.v2.ui.screens.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.svoytil.v2.R
import ru.svoytil.v2.domain.model.CalendarEvent
import ru.svoytil.v2.domain.repository.CalendarRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.components.EmptyState
import ru.svoytil.v2.ui.navigation.Route
import javax.inject.Inject

data class CalendarDayUiState(
    val date: String = "",
    val events: List<CalendarEvent> = emptyList(),
)

@HiltViewModel
class CalendarDayViewModel @Inject constructor(
    private val calendarRepository: CalendarRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val date: String = savedStateHandle["date"] ?: ""

    val state = calendarRepository.observeEvents(date, null).map { list ->
        CalendarDayUiState(date = date, events = list.filter { it.startAt?.startsWith(date) == true || it.allDay })
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CalendarDayUiState(date = date),
    )

    fun delete(id: String) {
        viewModelScope.launch { calendarRepository.deleteEvent(id) }
    }
}

@Composable
fun CalendarDayScreen(
    onBack: () -> Unit,
    onNavigate: (Route) -> Unit,
    viewModel: CalendarDayViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    var pendingDelete by remember { mutableStateOf<CalendarEvent?>(null) }
    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.calendar_day_title), onNavigationClick = onBack)
        if (state.events.isEmpty()) {
            EmptyState(title = stringResource(R.string.empty_no_data))
        } else {
            LazyColumn(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.events, key = { it.id }) { event ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(event.title, style = MaterialTheme.typography.titleMedium)
                            event.location?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { onNavigate(Route.CalendarEdit(event.id)) }) {
                                    Text(stringResource(R.string.action_edit))
                                }
                                TextButton(onClick = { pendingDelete = event }) {
                                    Text(
                                        stringResource(R.string.action_delete),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { event ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.calendar_delete_confirm_title)) },
            text = { Text(stringResource(R.string.calendar_delete_confirm_message, event.title)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.delete(event.id)
                        pendingDelete = null
                    },
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
