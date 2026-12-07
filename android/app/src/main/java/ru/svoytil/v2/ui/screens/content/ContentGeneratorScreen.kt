package ru.svoytil.v2.ui.screens.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import java.util.UUID
import javax.inject.Inject

data class ContentGeneratorUiState(
    val prompt: String = "",
    val type: ContentMaterialType = ContentMaterialType.NEWS,
    val generating: Boolean = false,
)

sealed interface ContentGeneratorIntent {
    data class PromptChanged(val value: String) : ContentGeneratorIntent
    data object Generate : ContentGeneratorIntent
}

@HiltViewModel
class ContentGeneratorViewModel @Inject constructor(
    private val contentRepository: ContentRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ContentGeneratorUiState())
    val state: StateFlow<ContentGeneratorUiState> = _state.asStateFlow()

    fun onIntent(intent: ContentGeneratorIntent) {
        when (intent) {
            is ContentGeneratorIntent.PromptChanged -> _state.update { it.copy(prompt = intent.value) }
            ContentGeneratorIntent.Generate -> viewModelScope.launch {
                _state.update { it.copy(generating = true) }
                contentRepository.generateWithLlm(
                    ContentMaterial(
                        id = UUID.randomUUID().toString(),
                        type = _state.value.type,
                        status = ContentStatus.DRAFT,
                        title = _state.value.prompt.take(80),
                        sourcePrompt = _state.value.prompt,
                    ),
                )
                _state.update { it.copy(generating = false) }
            }
        }
    }
}

@Composable
fun ContentGeneratorScreen(
    onBack: () -> Unit,
    viewModel: ContentGeneratorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.content_generate_title), onNavigationClick = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            OutlinedTextField(
                value = state.prompt,
                onValueChange = { viewModel.onIntent(ContentGeneratorIntent.PromptChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.content_field_body)) },
            )
            Button(
                onClick = { viewModel.onIntent(ContentGeneratorIntent.Generate) },
                modifier = Modifier.fillMaxWidth(),
                enabled = state.prompt.isNotBlank() && !state.generating,
            ) {
                Text(stringResource(R.string.content_generate_llm))
            }
            if (state.generating) {
                CircularProgressIndicator()
            }
        }
    }
}
