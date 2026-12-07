package ru.svoytil.v2.ui.screens.secrets

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.svoytil.v2.R
import ru.svoytil.v2.data.security.CryptoManager
import ru.svoytil.v2.domain.model.KdfParams
import ru.svoytil.v2.domain.model.Secret
import ru.svoytil.v2.domain.repository.SecretRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.navigation.Route
import java.util.Base64
import java.util.UUID
import javax.inject.Inject

data class SecretEditorUiState(
    val name: String = "",
    val value: String = "",
    val note: String = "",
    val fields: List<SecretField> = emptyList(),
    val saving: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null,
)

sealed interface SecretEditorIntent {
    data class NameChanged(val value: String) : SecretEditorIntent
    data class ValueChanged(val value: String) : SecretEditorIntent
    data class NoteChanged(val value: String) : SecretEditorIntent
    data object AddField : SecretEditorIntent
    data class FieldKeyChanged(val index: Int, val value: String) : SecretEditorIntent
    data class FieldValueChanged(val index: Int, val value: String) : SecretEditorIntent
    data class RemoveField(val index: Int) : SecretEditorIntent
    data object Save : SecretEditorIntent
}

@HiltViewModel
class SecretEditorViewModel @Inject constructor(
    private val secretRepository: SecretRepository,
    private val cryptoManager: CryptoManager,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val id: String = savedStateHandle[Route.SecretEdit.ARG_ID] ?: ""
    val isEdit: Boolean = id.isNotBlank()

    private val _state = MutableStateFlow(SecretEditorUiState(loaded = !isEdit))
    val state: StateFlow<SecretEditorUiState> = _state.asStateFlow()

    init {
        if (isEdit) {
            viewModelScope.launch {
                secretRepository.observeSecret(id).collect { secret ->
                    if (secret == null || _state.value.loaded) return@collect
                    val payload = runCatching {
                        val bytes = withContext(Dispatchers.IO) {
                            cryptoManager.decrypt(
                                CryptoManager.EncryptedPayload(
                                    iv = Base64.getUrlDecoder().decode(secret.iv),
                                    ciphertext = Base64.getUrlDecoder().decode(secret.ciphertext),
                                    tag = Base64.getUrlDecoder().decode(secret.tag),
                                ),
                            )
                        }
                        SecretPayloadCodec.decode(String(bytes, Charsets.UTF_8))
                    }.getOrElse { SecretPayload() }
                    _state.update {
                        it.copy(
                            name = secret.localLabel ?: "",
                            value = payload.value,
                            note = payload.note,
                            fields = payload.fields,
                            loaded = true,
                        )
                    }
                }
            }
        }
    }

    fun onIntent(intent: SecretEditorIntent) {
        when (intent) {
            is SecretEditorIntent.NameChanged -> _state.update { it.copy(name = intent.value) }
            is SecretEditorIntent.ValueChanged -> _state.update { it.copy(value = intent.value) }
            is SecretEditorIntent.NoteChanged -> _state.update { it.copy(note = intent.value) }
            SecretEditorIntent.AddField -> _state.update { it.copy(fields = it.fields + SecretField()) }
            is SecretEditorIntent.FieldKeyChanged -> _state.update {
                it.copy(fields = it.fields.mapIndexed { idx, f -> if (idx == intent.index) f.copy(key = intent.value) else f })
            }
            is SecretEditorIntent.FieldValueChanged -> _state.update {
                it.copy(fields = it.fields.mapIndexed { idx, f -> if (idx == intent.index) f.copy(value = intent.value) else f })
            }
            is SecretEditorIntent.RemoveField -> _state.update {
                it.copy(fields = it.fields.filterIndexed { idx, _ -> idx != intent.index })
            }
            SecretEditorIntent.Save -> Unit  // сохранение — через suspend save() (см. кнопку)
        }
    }

    /** Сохраняет секрет; возвращает true при успехе (экран ждёт результата). */
    suspend fun save(): Boolean {
        val s = _state.value
        if (s.name.isBlank()) return false
        _state.update { it.copy(saving = true, error = null) }
        try {
            // Нулевое разглашение: шифруем payload (поля + заметку) AES-256-GCM на устройстве.
            val plaintext = SecretPayloadCodec.encode(
                value = s.value,
                note = s.note,
                fields = s.fields.filter { it.key.isNotBlank() || it.value.isNotBlank() },
            )
            val payload = withContext(Dispatchers.IO) {
                cryptoManager.encrypt(plaintext.toByteArray(Charsets.UTF_8))
            }
            val b64 = Base64.getUrlEncoder().withoutPadding()
            val result = secretRepository.saveSecret(
                Secret(
                    id = if (isEdit) id else UUID.randomUUID().toString(),
                    ciphertext = b64.encodeToString(payload.ciphertext),
                    iv = b64.encodeToString(payload.iv),
                    tag = b64.encodeToString(payload.tag),
                    kdfParams = KdfParams(),
                    localLabel = s.name,
                ),
            )
            if (result is ru.svoytil.v2.domain.model.DomainResult.Success) {
                return true
            } else {
                val msg = (result as ru.svoytil.v2.domain.model.DomainResult.Error).message
                Log.e(TAG, "saveSecret failed: $msg", result.cause)
                _state.update { it.copy(error = "Что-то пошло не так") }
                return false
            }
        } catch (e: Exception) {
            Log.e(TAG, "saveSecret exception", e)
            _state.update { it.copy(error = "Что-то пошло не так") }
            return false
        } finally {
            _state.update { it.copy(saving = false) }
        }
    }

    private companion object {
        const val TAG = "SecretEditor"
    }
}

@Composable
fun SecretEditorScreen(
    onBack: () -> Unit,
    onNavigate: (Route) -> Unit,
    viewModel: SecretEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val scope = rememberCoroutineScope()
    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(
            title = stringResource(
                if (viewModel.isEdit) R.string.secret_edit_title else R.string.secret_create_title,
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
            if (!state.loaded) {
                Text(stringResource(R.string.loading))
            } else {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = { viewModel.onIntent(SecretEditorIntent.NameChanged(it)) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.secret_field_name)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = state.value,
                    onValueChange = { viewModel.onIntent(SecretEditorIntent.ValueChanged(it)) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Значение") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                state.fields.forEachIndexed { index, field ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = field.key,
                            onValueChange = { viewModel.onIntent(SecretEditorIntent.FieldKeyChanged(index, it)) },
                            modifier = Modifier.weight(1f),
                            label = { Text("Ключ") },
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = field.value,
                            onValueChange = { viewModel.onIntent(SecretEditorIntent.FieldValueChanged(index, it)) },
                            modifier = Modifier.weight(1f).padding(start = 8.dp),
                            label = { Text("Значение") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                        )
                        IconButton(onClick = { viewModel.onIntent(SecretEditorIntent.RemoveField(index)) }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                }
                OutlinedButton(
                    onClick = { viewModel.onIntent(SecretEditorIntent.AddField) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.secret_field_add))
                }
                OutlinedTextField(
                    value = state.note,
                    onValueChange = { viewModel.onIntent(SecretEditorIntent.NoteChanged(it)) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.secret_field_note)) },
                )
                state.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = {
                        // Дожидаемся сохранения: уходим назад только при успехе.
                        scope.launch { if (viewModel.save()) onBack() }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = state.name.isNotBlank() && !state.saving,
                ) {
                    Text(stringResource(R.string.action_save))
                }
            }
        }
    }
}
