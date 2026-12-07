package ru.svoytil.v2.ui.screens.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Card
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.svoytil.v2.R
import ru.svoytil.v2.domain.model.ContentMaterial
import ru.svoytil.v2.domain.model.ContentStatus
import ru.svoytil.v2.domain.repository.ContentRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.components.EmptyState
import ru.svoytil.v2.ui.components.StatusChip
import ru.svoytil.v2.ui.navigation.Route
import ru.svoytil.v2.ui.theme.LocalStatusColors
import javax.inject.Inject

data class ContentListUiState(
    val materials: List<ContentMaterial> = emptyList(),
    val isLoading: Boolean = true,
)

sealed interface ContentListIntent {
    data object Load : ContentListIntent
}

@HiltViewModel
class ContentListViewModel @Inject constructor(
    private val contentRepository: ContentRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ContentListUiState())
    val state: StateFlow<ContentListUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            contentRepository.observeMaterials().collect { list ->
                _state.update { it.copy(materials = list, isLoading = false) }
            }
        }
    }

    fun onIntent(intent: ContentListIntent) = Unit
}

@Composable
fun ContentListScreen(
    onBack: () -> Unit,
    onNavigate: (Route) -> Unit,
    viewModel: ContentListViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val statusColors = LocalStatusColors.current

    Scaffold(
        topBar = { AppTopBar(title = stringResource(R.string.content_list_title), onNavigationClick = onBack) },
        floatingActionButton = {
            FloatingActionButton(onClick = { onNavigate(Route.ContentCreate()) }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.action_create))
            }
        },
    ) { padding ->
        if (state.materials.isEmpty() && !state.isLoading) {
            EmptyState(
                title = stringResource(R.string.empty_no_data),
                actionLabel = stringResource(R.string.action_create),
                onAction = { onNavigate(Route.ContentCreate()) },
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.materials, key = { it.id }) { material ->
                    Card(modifier = Modifier.fillMaxWidth(), onClick = { onNavigate(Route.ContentEdit(material.id)) }) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(material.title, style = MaterialTheme.typography.titleMedium)
                            material.preview?.let {
                                Text(it, style = MaterialTheme.typography.bodyMedium)
                            }
                            StatusChip(
                                label = material.status.toLabel(),
                                containerColor = material.status.toColor(statusColors),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContentStatus.toLabel(): String = when (this) {
    ContentStatus.DRAFT -> stringResource(R.string.content_status_draft)
    ContentStatus.ON_APPROVAL -> stringResource(R.string.content_status_on_approval)
    ContentStatus.APPROVED -> stringResource(R.string.content_status_approved)
    ContentStatus.REJECTED -> stringResource(R.string.content_status_rejected)
    ContentStatus.PUBLISHED -> stringResource(R.string.content_status_published)
}

@Composable
private fun ContentStatus.toColor(colors: ru.svoytil.v2.ui.theme.StatusColors) = when (this) {
    ContentStatus.DRAFT -> androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant
    ContentStatus.ON_APPROVAL -> colors.infoContainer
    ContentStatus.APPROVED, ContentStatus.PUBLISHED -> colors.successContainer
    ContentStatus.REJECTED -> androidx.compose.material3.MaterialTheme.colorScheme.errorContainer
}
