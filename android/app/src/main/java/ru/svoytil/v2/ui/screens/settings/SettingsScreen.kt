package ru.svoytil.v2.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import ru.svoytil.v2.data.datastore.PreferencesDataStore
import ru.svoytil.v2.data.repository.SettingKeys
import ru.svoytil.v2.domain.model.AssistantStatus
import ru.svoytil.v2.domain.model.ThemeMode
import ru.svoytil.v2.domain.repository.SettingsRepository
import ru.svoytil.v2.service.AssistantController
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.components.AssistantIndicator
import ru.svoytil.v2.ui.navigation.Route
import javax.inject.Inject

data class SettingsUiState(
    val wakeWord: String = "",
    val jokes: Boolean = false,
    val notifications: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val assistantEnabled: Boolean = false,
    val assistantStatus: AssistantStatus = AssistantStatus.OFF,
    val assistantDownloadProgress: Int = 0,
)

sealed interface SettingsIntent {
    data class WakeWordChanged(val value: String) : SettingsIntent
    data class JokesChanged(val value: Boolean) : SettingsIntent
    data class NotificationsChanged(val value: Boolean) : SettingsIntent
    data class ThemeChanged(val mode: ThemeMode) : SettingsIntent
    data object ToggleAssistant : SettingsIntent
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val preferencesDataStore: PreferencesDataStore,
    private val assistantController: AssistantController,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    jokes = settingsRepository.getSetting(SettingKeys.JOKES) == "true",
                    notifications = settingsRepository.getSetting(SettingKeys.NOTIFICATIONS) == "true",
                )
            }
        }
        viewModelScope.launch {
            preferencesDataStore.themeMode.collect { mode ->
                _state.update { it.copy(themeMode = mode) }
            }
        }
        viewModelScope.launch {
            preferencesDataStore.wakeWord.collect { word ->
                _state.update { it.copy(wakeWord = word) }
            }
        }
        viewModelScope.launch {
            preferencesDataStore.assistantEnabled.collect { enabled ->
                _state.update { it.copy(assistantEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            assistantController.status.collect { status ->
                _state.update { it.copy(assistantStatus = status) }
            }
        }
        viewModelScope.launch {
            assistantController.downloadProgress.collect { p ->
                _state.update { it.copy(assistantDownloadProgress = p) }
            }
        }
    }

    fun onIntent(intent: SettingsIntent) {
        when (intent) {
            is SettingsIntent.WakeWordChanged -> {
                _state.update { it.copy(wakeWord = intent.value) }
                viewModelScope.launch {
                    settingsRepository.setSetting(SettingKeys.WAKE_WORD, intent.value)
                    preferencesDataStore.setWakeWord(intent.value.trim().lowercase())
                }
            }
            is SettingsIntent.JokesChanged -> {
                _state.update { it.copy(jokes = intent.value) }
                viewModelScope.launch { settingsRepository.setSetting(SettingKeys.JOKES, intent.value.toString()) }
            }
            is SettingsIntent.NotificationsChanged -> {
                _state.update { it.copy(notifications = intent.value) }
                viewModelScope.launch { settingsRepository.setSetting(SettingKeys.NOTIFICATIONS, intent.value.toString()) }
            }
            is SettingsIntent.ThemeChanged -> viewModelScope.launch {
                preferencesDataStore.setTheme(intent.mode)
            }
            SettingsIntent.ToggleAssistant -> viewModelScope.launch {
                val enabled = _state.value.assistantEnabled
                preferencesDataStore.setAssistantEnabled(!enabled)
                if (!enabled) assistantController.start() else assistantController.stop()
            }
        }
    }
}

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onNavigate: (Route) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val audioPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) viewModel.onIntent(SettingsIntent.ToggleAssistant)
    }
    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.settings_title), onNavigationClick = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutlinedTextField(
                value = state.wakeWord,
                onValueChange = { viewModel.onIntent(SettingsIntent.WakeWordChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.settings_wake_word)) },
                singleLine = true,
            )
            // Голосовой помощник
            AssistantIndicator(status = state.assistantStatus)
            if (state.assistantStatus == AssistantStatus.LOADING && state.assistantDownloadProgress > 0) {
                val percent = state.assistantDownloadProgress.coerceIn(0, 100)
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { percent / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Загрузка модели… $percent%", style = MaterialTheme.typography.bodySmall)
            }
            SettingSwitch(
                title = stringResource(R.string.assistant_toggle),
                checked = state.assistantEnabled,
                onChecked = { enabled ->
                    if (enabled && !hasAudioPermission(context)) {
                        audioPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                    } else {
                        viewModel.onIntent(SettingsIntent.ToggleAssistant)
                    }
                },
            )
            SettingSwitch(
                title = stringResource(R.string.settings_jokes),
                checked = state.jokes,
                onChecked = { viewModel.onIntent(SettingsIntent.JokesChanged(it)) },
            )
            SettingSwitch(
                title = stringResource(R.string.settings_notifications),
                checked = state.notifications,
                onChecked = { viewModel.onIntent(SettingsIntent.NotificationsChanged(it)) },
            )
            Text(stringResource(R.string.settings_dark_theme), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ThemeMode.LIGHT, ThemeMode.DARK).forEach { mode ->
                    FilterChip(
                        selected = state.themeMode == mode,
                        onClick = { viewModel.onIntent(SettingsIntent.ThemeChanged(mode)) },
                        label = { Text(mode.toLabel()) },
                    )
                }
            }
            TextButton(onClick = { onNavigate(Route.SettingsFeatures) }) {
                Text(stringResource(R.string.settings_features))
            }
            TextButton(onClick = { onNavigate(Route.SettingsUpdate) }) {
                Text(stringResource(R.string.settings_update))
            }
            TextButton(onClick = { onNavigate(Route.SettingsDiagnostics) }) {
                Text(stringResource(R.string.settings_diagnostics))
            }
            TextButton(onClick = { onNavigate(Route.SettingsPhrases) }) {
                Text(stringResource(R.string.settings_phrases))
            }
        }
    }
}

private fun hasAudioPermission(context: android.content.Context): Boolean =
    androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED

@Composable
private fun SettingSwitch(title: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title)
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}

@Composable
private fun ThemeMode.toLabel(): String = when (this) {
    ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system)
    ThemeMode.LIGHT -> stringResource(R.string.settings_theme_light)
    ThemeMode.DARK -> stringResource(R.string.settings_theme_dark)
}
