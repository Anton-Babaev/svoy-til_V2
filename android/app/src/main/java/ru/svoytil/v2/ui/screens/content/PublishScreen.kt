package ru.svoytil.v2.ui.screens.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import ru.svoytil.v2.R
import ru.svoytil.v2.domain.model.Publication
import ru.svoytil.v2.domain.model.PublicationPlatform
import ru.svoytil.v2.domain.repository.ContentRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.components.StatusChip
import ru.svoytil.v2.ui.theme.LocalStatusColors
import javax.inject.Inject

data class PublishUiState(
    val publications: List<Publication> = emptyList(),
    val selectedPlatforms: Set<PublicationPlatform> = emptySet(),
)

sealed interface PublishIntent {
    data class TogglePlatform(val platform: PublicationPlatform) : PublishIntent
    data object Publish : PublishIntent
}

@HiltViewModel
class PublishViewModel @Inject constructor(
    private val contentRepository: ContentRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val materialId: String = savedStateHandle["id"] ?: ""

    private val _state = MutableStateFlow(PublishUiState())
    val state: StateFlow<PublishUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            contentRepository.observePublications(materialId).collect { list ->
                _state.update { it.copy(publications = list) }
            }
        }
    }

    fun onIntent(intent: PublishIntent) {
        when (intent) {
            is PublishIntent.TogglePlatform -> _state.update { s ->
                val next = s.selectedPlatforms.toMutableSet()
                if (!next.add(intent.platform)) next.remove(intent.platform)
                s.copy(selectedPlatforms = next)
            }
            PublishIntent.Publish -> viewModelScope.launch {
                contentRepository.publish(materialId, _state.value.selectedPlatforms.toList())
            }
        }
    }
}

@Composable
fun PublishScreen(
    onBack: () -> Unit,
    viewModel: PublishViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val statusColors = LocalStatusColors.current

    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.content_publish_title), onNavigationClick = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PublicationPlatform.entries.forEach { platform ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = platform in state.selectedPlatforms,
                        onCheckedChange = { viewModel.onIntent(PublishIntent.TogglePlatform(platform)) },
                    )
                    Text(platform.toLabel(), style = MaterialTheme.typography.bodyLarge)
                }
            }
            state.publications.forEach { p ->
                StatusChip(
                    label = p.status.toLabel(),
                    containerColor = p.status.toColor(statusColors),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Button(
                onClick = { viewModel.onIntent(PublishIntent.Publish) },
                modifier = Modifier.fillMaxWidth(),
                enabled = state.selectedPlatforms.isNotEmpty(),
            ) {
                Text(stringResource(R.string.publication_publish))
            }
        }
    }
}

@Composable
private fun PublicationPlatform.toLabel(): String = when (this) {
    PublicationPlatform.SITE -> stringResource(R.string.publication_platform_site)
    PublicationPlatform.VK -> stringResource(R.string.publication_platform_vk)
    PublicationPlatform.OK -> stringResource(R.string.publication_platform_ok)
    PublicationPlatform.MAX -> stringResource(R.string.publication_platform_max)
}

@Composable
private fun ru.svoytil.v2.domain.model.PublicationStatus.toLabel(): String = when (this) {
    ru.svoytil.v2.domain.model.PublicationStatus.PENDING -> stringResource(R.string.publication_status_pending)
    ru.svoytil.v2.domain.model.PublicationStatus.PUBLISHED -> stringResource(R.string.publication_status_published)
    ru.svoytil.v2.domain.model.PublicationStatus.FAILED -> stringResource(R.string.publication_status_failed)
}

@Composable
private fun ru.svoytil.v2.domain.model.PublicationStatus.toColor(colors: ru.svoytil.v2.ui.theme.StatusColors) = when (this) {
    ru.svoytil.v2.domain.model.PublicationStatus.PENDING -> colors.warningContainer
    ru.svoytil.v2.domain.model.PublicationStatus.PUBLISHED -> colors.successContainer
    ru.svoytil.v2.domain.model.PublicationStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
}
