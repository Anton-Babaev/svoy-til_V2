package ru.svoytil.v2.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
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
import ru.svoytil.v2.data.datastore.PreferencesDataStore
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.model.FeatureRequest
import ru.svoytil.v2.domain.model.FeatureRequestCategory
import ru.svoytil.v2.domain.repository.FeatureRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.components.EmptyState
import javax.inject.Inject

private val ImplementedColor = Color(0xFF2E7D32)

data class FeaturesUiState(
    val requests: List<FeatureRequest> = emptyList(),
    val title: String = "",
    val description: String = "",
    val editingId: String? = null,
    val isBusy: Boolean = false,
    val error: String? = null,
    val pendingDelete: FeatureRequest? = null,
)

sealed interface FeaturesIntent {
    data class TitleChanged(val value: String) : FeaturesIntent
    data class DescriptionChanged(val value: String) : FeaturesIntent
    data object Submit : FeaturesIntent
    data class EditRequest(val request: FeatureRequest) : FeaturesIntent
    data object CancelEdit : FeaturesIntent
    data class MarkImplemented(val request: FeatureRequest) : FeaturesIntent
    data class DeleteRequest(val request: FeatureRequest) : FeaturesIntent
    data object ConfirmDelete : FeaturesIntent
    data object DismissDelete : FeaturesIntent
}

@HiltViewModel
class FeaturesViewModel @Inject constructor(
    private val featureRepository: FeatureRepository,
    private val preferencesDataStore: PreferencesDataStore,
) : ViewModel() {

    private val _state = MutableStateFlow(FeaturesUiState())
    val state: StateFlow<FeaturesUiState> = _state.asStateFlow()

    init {
        reload()
        restoreDraft()
    }

    fun onIntent(intent: FeaturesIntent) {
        when (intent) {
            is FeaturesIntent.TitleChanged -> onTitleChanged(intent.value)
            is FeaturesIntent.DescriptionChanged -> onDescriptionChanged(intent.value)
            FeaturesIntent.Submit -> submit()
            is FeaturesIntent.EditRequest -> startEdit(intent.request)
            FeaturesIntent.CancelEdit -> cancelEdit()
            is FeaturesIntent.MarkImplemented -> markImplemented(intent.request)
            is FeaturesIntent.DeleteRequest -> _state.update { it.copy(pendingDelete = intent.request) }
            FeaturesIntent.ConfirmDelete -> confirmDelete()
            FeaturesIntent.DismissDelete -> _state.update { it.copy(pendingDelete = null) }
        }
    }

    private fun onTitleChanged(value: String) {
        _state.update { it.copy(title = value) }
        viewModelScope.launch { preferencesDataStore.setFeatureDraftTitle(value) }
    }

    private fun onDescriptionChanged(value: String) {
        _state.update { it.copy(description = value) }
        viewModelScope.launch { preferencesDataStore.setFeatureDraftDescription(value) }
    }

    private fun restoreDraft() {
        viewModelScope.launch {
            val title = preferencesDataStore.featureDraftTitle.first()
            val description = preferencesDataStore.featureDraftDescription.first()
            _state.update { it.copy(title = title, description = description) }
        }
    }

    private fun clearDraft() {
        viewModelScope.launch { preferencesDataStore.clearFeatureDraft() }
    }

    private fun startEdit(request: FeatureRequest) {
        _state.update {
            it.copy(editingId = request.id, title = request.title, description = request.description, error = null)
        }
    }

    private fun cancelEdit() {
        _state.update { it.copy(editingId = null, title = "", description = "", error = null) }
        clearDraft()
    }

    private fun reload() {
        viewModelScope.launch {
            when (val r = featureRepository.list()) {
                is DomainResult.Success -> _state.update { it.copy(requests = r.data) }
                is DomainResult.Error -> _state.update { it.copy(error = r.message) }
            }
        }
    }

    private fun submit() {
        val s = _state.value
        if (s.title.isBlank() || s.isBusy) return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, error = null) }
            val description = s.description.trim().ifBlank { null }
            val editingId = s.editingId
            val result = if (editingId == null) {
                featureRepository.submit(FeatureRequestCategory.FEATURE, s.title.trim(), description)
            } else {
                featureRepository.update(editingId, s.title.trim(), description, status = null)
            }
            when (result) {
                is DomainResult.Success -> {
                    clearDraft()
                    _state.update { it.copy(title = "", description = "", editingId = null, isBusy = false) }
                    reload()
                }
                is DomainResult.Error -> _state.update { it.copy(isBusy = false, error = result.message) }
            }
        }
    }

    private fun markImplemented(request: FeatureRequest) {
        if (request.status == "IMPLEMENTED" || _state.value.isBusy) return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, error = null) }
            val description = request.description.trim().ifBlank { null }
            when (val result = featureRepository.update(request.id, request.title, description, status = "IMPLEMENTED")) {
                is DomainResult.Success -> {
                    _state.update { it.copy(isBusy = false) }
                    reload()
                }
                is DomainResult.Error -> _state.update { it.copy(isBusy = false, error = result.message) }
            }
        }
    }

    private fun confirmDelete() {
        val target = _state.value.pendingDelete ?: return
        if (_state.value.isBusy) return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, error = null) }
            when (val result = featureRepository.delete(target.id)) {
                is DomainResult.Success -> {
                    _state.update { it.copy(isBusy = false, pendingDelete = null) }
                    reload()
                }
                is DomainResult.Error -> _state.update {
                    it.copy(isBusy = false, pendingDelete = null, error = result.message)
                }
            }
        }
    }
}

@Composable
fun FeaturesScreen(
    onBack: () -> Unit,
    viewModel: FeaturesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.features_title), onNavigationClick = onBack)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.editingId != null) {
                Text(
                    stringResource(R.string.features_editing),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            OutlinedTextField(
                value = state.title,
                onValueChange = { viewModel.onIntent(FeaturesIntent.TitleChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.content_field_title)) },
                singleLine = true,
            )
            OutlinedTextField(
                value = state.description,
                onValueChange = { viewModel.onIntent(FeaturesIntent.DescriptionChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.content_field_description)) },
            )
            if (state.error != null) {
                Text(
                    state.error.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (state.editingId == null) {
                Button(
                    onClick = { viewModel.onIntent(FeaturesIntent.Submit) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = state.title.isNotBlank() && !state.isBusy,
                ) {
                    Text(stringResource(R.string.action_send))
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.onIntent(FeaturesIntent.Submit) },
                        modifier = Modifier.weight(1f),
                        enabled = state.title.isNotBlank() && !state.isBusy,
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                    OutlinedButton(
                        onClick = { viewModel.onIntent(FeaturesIntent.CancelEdit) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            }
        }
        val active = state.requests.filter { it.status != "IMPLEMENTED" }
        val implemented = state.requests.filter { it.status == "IMPLEMENTED" }
        if (state.requests.isEmpty()) {
            EmptyState(title = stringResource(R.string.features_empty))
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(active, key = { it.id }) { request ->
                    FeatureRequestCard(
                        request = request,
                        onEdit = { viewModel.onIntent(FeaturesIntent.EditRequest(it)) },
                        onMarkImplemented = { viewModel.onIntent(FeaturesIntent.MarkImplemented(it)) },
                        onDelete = { viewModel.onIntent(FeaturesIntent.DeleteRequest(it)) },
                    )
                }
                if (implemented.isNotEmpty()) {
                    item(key = "header_implemented") {
                        Text(
                            stringResource(R.string.features_implemented),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                    }
                    items(implemented, key = { it.id }) { request ->
                        FeatureRequestCard(
                            request = request,
                            onEdit = { viewModel.onIntent(FeaturesIntent.EditRequest(it)) },
                            onMarkImplemented = { viewModel.onIntent(FeaturesIntent.MarkImplemented(it)) },
                            onDelete = { viewModel.onIntent(FeaturesIntent.DeleteRequest(it)) },
                        )
                    }
                }
            }
        }
    }

    state.pendingDelete?.let { request ->
        AlertDialog(
            onDismissRequest = { viewModel.onIntent(FeaturesIntent.DismissDelete) },
            title = { Text(stringResource(R.string.features_delete_title)) },
            text = { Text(stringResource(R.string.features_delete_message, request.title)) },
            confirmButton = {
                TextButton(onClick = { viewModel.onIntent(FeaturesIntent.ConfirmDelete) }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.onIntent(FeaturesIntent.DismissDelete) }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun FeatureRequestCard(
    request: FeatureRequest,
    onEdit: (FeatureRequest) -> Unit,
    onMarkImplemented: (FeatureRequest) -> Unit,
    onDelete: (FeatureRequest) -> Unit,
) {
    val implemented = request.status == "IMPLEMENTED"
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = if (implemented) "✓ ${request.title}" else request.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (implemented) ImplementedColor else MaterialTheme.colorScheme.onSurface,
                textDecoration = if (implemented) TextDecoration.LineThrough else TextDecoration.None,
            )
            if (request.description.isNotBlank()) {
                Text(request.description, style = MaterialTheme.typography.bodyMedium)
            }
            if (implemented) {
                Text(
                    stringResource(R.string.features_implemented),
                    style = MaterialTheme.typography.labelSmall,
                    color = ImplementedColor,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!implemented) {
                    TextButton(onClick = { onMarkImplemented(request) }) {
                        Text(stringResource(R.string.features_mark_implemented))
                    }
                    TextButton(onClick = { onEdit(request) }) {
                        Text(stringResource(R.string.features_edit))
                    }
                }
                TextButton(onClick = { onDelete(request) }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
