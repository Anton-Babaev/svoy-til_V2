package ru.svoytil.v2.ui.screens.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import ru.svoytil.v2.R
import ru.svoytil.v2.domain.model.CalendarEvent
import ru.svoytil.v2.domain.model.Contact
import ru.svoytil.v2.domain.model.ContentMaterial
import ru.svoytil.v2.domain.repository.CalendarRepository
import ru.svoytil.v2.domain.repository.ContactRepository
import ru.svoytil.v2.domain.repository.ContentRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.components.EmptyState
import javax.inject.Inject

data class SearchUiState(
    val query: String = "",
    val contacts: List<Contact> = emptyList(),
    val events: List<CalendarEvent> = emptyList(),
    val materials: List<ContentMaterial> = emptyList(),
)

sealed interface SearchIntent {
    data class QueryChanged(val query: String) : SearchIntent
}

@HiltViewModel
class SearchViewModel @Inject constructor(
    contactRepository: ContactRepository,
    calendarRepository: CalendarRepository,
    contentRepository: ContentRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    // B-П1(4): стартовый запрос из голосовой команды «найди …».
    private val query = MutableStateFlow(
        savedStateHandle.get<String>(ru.svoytil.v2.ui.navigation.Route.Search.ARG_QUERY).orEmpty(),
    )

    val state = combine(
        query,
        contactRepository.observeContacts(),
        calendarRepository.observeEvents(null, null),
        contentRepository.observeMaterials(),
    ) { q, contacts, events, materials ->
        val term = q.trim()
        SearchUiState(
            query = q,
            // B-С5: поиск не только по названию, но и по содержимому/телефонам.
            contacts = if (term.isEmpty()) emptyList() else contacts.filter {
                it.displayName.contains(term, true) || it.phones.any { p -> p.number.contains(term, true) }
            },
            events = if (term.isEmpty()) emptyList() else events.filter {
                it.title.contains(term, true) ||
                    it.description.orEmpty().contains(term, true) ||
                    it.location.orEmpty().contains(term, true)
            },
            materials = if (term.isEmpty()) emptyList() else materials.filter {
                it.title.contains(term, true) ||
                    it.preview.orEmpty().contains(term, true) ||
                    it.body.orEmpty().contains(term, true)
            },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SearchUiState(),
    )

    fun onIntent(intent: SearchIntent) {
        when (intent) {
            is SearchIntent.QueryChanged -> query.value = intent.query
        }
    }
}

@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onNavigate: (ru.svoytil.v2.ui.navigation.Route) -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.search_title), onNavigationClick = onBack)
        OutlinedTextField(
            value = state.query,
            onValueChange = { viewModel.onIntent(SearchIntent.QueryChanged(it)) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
        )
        if (state.contacts.isEmpty() && state.events.isEmpty() && state.materials.isEmpty()) {
            EmptyState(title = stringResource(R.string.search_empty))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.contacts.isNotEmpty()) {
                    item { Text(stringResource(R.string.search_scope_contacts), style = MaterialTheme.typography.titleSmall) }
                    items(state.contacts) { c ->
                        // B-С5: тап по результату открывает сущность.
                        Text(
                            "• ${c.displayName}",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onNavigate(ru.svoytil.v2.ui.navigation.Route.ContactDetail(c.id)) }
                                .padding(vertical = 8.dp),
                        )
                    }
                }
                if (state.events.isNotEmpty()) {
                    item { Text(stringResource(R.string.search_scope_calendar), style = MaterialTheme.typography.titleSmall) }
                    items(state.events) { e ->
                        val day = e.startAt?.take(10)
                        Text(
                            "• ${e.title}",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (day != null) {
                                        onNavigate(ru.svoytil.v2.ui.navigation.Route.CalendarDay(day))
                                    }
                                }
                                .padding(vertical = 8.dp),
                        )
                    }
                }
                if (state.materials.isNotEmpty()) {
                    item { Text(stringResource(R.string.search_scope_content), style = MaterialTheme.typography.titleSmall) }
                    items(state.materials) { m ->
                        Text(
                            "• ${m.title}",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onNavigate(ru.svoytil.v2.ui.navigation.Route.ContentEdit(m.id)) }
                                .padding(vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}
