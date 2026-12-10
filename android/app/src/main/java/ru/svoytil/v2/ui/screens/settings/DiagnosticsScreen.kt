package ru.svoytil.v2.ui.screens.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import ru.svoytil.v2.BuildConfig
import ru.svoytil.v2.R
import ru.svoytil.v2.data.datastore.PreferencesDataStore
import ru.svoytil.v2.data.remote.api.ApiService
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.util.AppLog
import java.io.File
import javax.inject.Inject

data class DiagnosticsUiState(
    val log: String = "",
    val diagAudio: Boolean = false,
    val sending: Boolean = false,
    val status: String? = null,
)

@HiltViewModel
class DiagnosticsViewModel @Inject constructor(
    private val api: ApiService,
    private val preferencesDataStore: PreferencesDataStore,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val _state = MutableStateFlow(DiagnosticsUiState())
    val state: StateFlow<DiagnosticsUiState> = _state.asStateFlow()

    init {
        refresh()
        viewModelScope.launch {
            preferencesDataStore.diagAudioEnabled.collect { enabled ->
                _state.update { it.copy(diagAudio = enabled) }
            }
        }
    }

    fun refresh() {
        _state.update { it.copy(log = AppLog.last(100)) }
    }

    fun setDiagAudio(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setDiagAudioEnabled(enabled) }
    }

    fun send() {
        if (_state.value.sending) return
        viewModelScope.launch {
            _state.update { it.copy(sending = true, status = null) }
            val logText = AppLog.last(300) +
                "\n--\napp=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
            val logPart = logText.toRequestBody("text/plain".toMediaType())

            val wavFile = File(context.filesDir, "logs/last_command.wav")
            val audioPart = if (_state.value.diagAudio && wavFile.exists() && wavFile.length() > 0) {
                MultipartBody.Part.createFormData(
                    "audio",
                    "last_command.wav",
                    wavFile.readBytes().toRequestBody("audio/wav".toMediaType()),
                )
            } else {
                null
            }

            val result = runCatching { api.sendDiagnostics(logPart, audioPart) }
            _state.update {
                if (result.isSuccess) {
                    it.copy(
                        sending = false,
                        status = context.getString(R.string.diag_sent),
                    )
                } else {
                    it.copy(
                        sending = false,
                        status = context.getString(R.string.diag_send_error)
                            + ": " + (result.exceptionOrNull()?.message ?: ""),
                    )
                }
            }
        }
    }
}

@Composable
fun DiagnosticsScreen(
    onBack: () -> Unit,
    viewModel: DiagnosticsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()

    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.diag_title), onNavigationClick = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.diag_description),
                style = MaterialTheme.typography.bodySmall,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.diag_audio_toggle), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        stringResource(R.string.diag_audio_toggle_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = state.diagAudio,
                    onCheckedChange = { viewModel.setDiagAudio(it) },
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { viewModel.send() },
                    enabled = !state.sending && state.log.isNotBlank(),
                ) {
                    Text(
                        if (state.sending) stringResource(R.string.diag_sending)
                        else stringResource(R.string.diag_send),
                    )
                }
                TextButton(onClick = { viewModel.refresh() }) {
                    Text(stringResource(R.string.diag_refresh))
                }
            }

            state.status?.let {
                Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }

            Text(
                if (state.log.isBlank()) stringResource(R.string.diag_log_empty) else state.log,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
