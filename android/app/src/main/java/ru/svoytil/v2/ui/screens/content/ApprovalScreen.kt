package ru.svoytil.v2.ui.screens.content

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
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
import ru.svoytil.v2.domain.model.ContentMaterialType
import ru.svoytil.v2.domain.model.ContentStatus
import ru.svoytil.v2.domain.repository.ContentRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.components.EmptyState
import ru.svoytil.v2.ui.components.StatusChip
import ru.svoytil.v2.ui.navigation.Route
import javax.inject.Inject

data class ApprovalUiState(
    val materials: List<ContentMaterial> = emptyList(),
    val isLoading: Boolean = true,
)

sealed interface ApprovalIntent {
    data class Decide(val id: String, val approve: Boolean) : ApprovalIntent
}

@HiltViewModel
class ApprovalViewModel @Inject constructor(
    private val contentRepository: ContentRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ApprovalUiState())
    val state: StateFlow<ApprovalUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            // Подтягиваем свежие материалы с сервера (в т.ч. созданные ИИ «на генерацию»),
            // иначе локальный Room не знает о новых ON_APPROVAL.
            contentRepository.sync()
        }
        viewModelScope.launch {
            contentRepository.observeMaterials(ContentStatus.ON_APPROVAL).collect { list ->
                _state.update { it.copy(materials = list, isLoading = false) }
            }
        }
    }

    fun onIntent(intent: ApprovalIntent) {
        when (intent) {
            is ApprovalIntent.Decide -> viewModelScope.launch {
                contentRepository.decideApproval(
                    intent.id,
                    if (intent.approve) ru.svoytil.v2.domain.model.ApprovalDecision.APPROVE
                    else ru.svoytil.v2.domain.model.ApprovalDecision.REJECT,
                )
            }
        }
    }
}

@Composable
fun ApprovalScreen(
    onBack: () -> Unit,
    onNavigate: (Route) -> Unit,
    viewModel: ApprovalViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.content_approval_title), onNavigationClick = onBack)
        if (state.materials.isEmpty() && !state.isLoading) {
            EmptyState(title = stringResource(R.string.dashboard_approvals_empty))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.materials, key = { it.id }) { material ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onNavigate(Route.ContentEdit(material.id)) },
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                material.type.toLabel(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(material.title, style = MaterialTheme.typography.titleMedium)
                            material.preview?.let {
                                Text(it, style = MaterialTheme.typography.bodyMedium)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = {
                                        viewModel.onIntent(ApprovalIntent.Decide(material.id, true))
                                        // После утверждения — сразу к выбору площадки публикации.
                                        onNavigate(Route.ContentPublish(material.id))
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(R.string.approval_approve))
                                }
                                TextButton(
                                    onClick = { viewModel.onIntent(ApprovalIntent.Decide(material.id, false)) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        stringResource(R.string.approval_reject),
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
}

@Composable
private fun ContentMaterialType.toLabel(): String = when (this) {
    ContentMaterialType.NEWS -> stringResource(R.string.content_type_news)
    ContentMaterialType.EVENT -> stringResource(R.string.content_type_event)
    ContentMaterialType.PROJECT -> stringResource(R.string.content_type_project)
    ContentMaterialType.SUPPORT_MEASURE -> stringResource(R.string.content_type_support_measure)
    ContentMaterialType.TEAM_MEMBER -> stringResource(R.string.content_type_team_member)
}
