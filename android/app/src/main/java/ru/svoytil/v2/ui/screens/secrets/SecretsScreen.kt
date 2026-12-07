package ru.svoytil.v2.ui.screens.secrets

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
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
import ru.svoytil.v2.domain.model.Secret
import ru.svoytil.v2.domain.repository.SecretRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.components.EmptyState
import ru.svoytil.v2.ui.navigation.Route
import javax.inject.Inject

data class SecretsUiState(
    val secrets: List<Secret> = emptyList(),
    val isLoading: Boolean = true,
)

sealed interface SecretsIntent {
    data class Delete(val id: String) : SecretsIntent
}

@HiltViewModel
class SecretsViewModel @Inject constructor(
    private val secretRepository: SecretRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(SecretsUiState())
    val state: StateFlow<SecretsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            secretRepository.observeSecrets().collect { list ->
                _state.update { it.copy(secrets = list, isLoading = false) }
            }
        }
    }

    fun onIntent(intent: SecretsIntent) {
        when (intent) {
            is SecretsIntent.Delete -> viewModelScope.launch { secretRepository.deleteSecret(intent.id) }
        }
    }
}

private fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}

@Composable
fun SecretsScreen(
    onBack: () -> Unit,
    onNavigate: (Route) -> Unit,
    viewModel: SecretsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    var isAuthenticated by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }

    // Разблокировка по отпечатку (как в v1): executor явно, только BIOMETRIC_STRONG.
    fun unlock() {
        val fragmentActivity = activity
        if (fragmentActivity == null) {
            authError = "Биометрия недоступна на этом экране"
            return
        }
        val authenticators = BIOMETRIC_STRONG
        val manager = BiometricManager.from(fragmentActivity)
        val can = manager.canAuthenticate(authenticators)
        when (can) {
            BiometricManager.BIOMETRIC_SUCCESS -> Unit
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> authError = "На телефоне нет сканера отпечатков"
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> authError = "Отпечаток не настроен — добавьте его в настройках телефона"
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> authError = "Сканер отпечатков недоступен"
            else -> authError = "Биометрия недоступна"
        }
        if (authError != null) return

        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Доступ к секретам")
            .setSubtitle("Приложите палец к сканеру")
            .setNegativeButtonText("Отмена")
            .setAllowedAuthenticators(authenticators)

        val executor = androidx.core.content.ContextCompat.getMainExecutor(fragmentActivity)
        val prompt = BiometricPrompt(
            fragmentActivity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    isAuthenticated = true
                    authError = null
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    when (errorCode) {
                        BiometricPrompt.ERROR_USER_CANCELED,
                        BiometricPrompt.ERROR_CANCELED,
                        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                        -> onBack()  // «Отмена» — возвращаемся на дашборд.

                        else -> authError = errString.toString()
                    }
                }
            },
        )
        try {
            prompt.authenticate(builder.build())
        } catch (e: Exception) {
            authError = e.message ?: "Не удалось запустить сканер отпечатков"
        }
    }

    LaunchedEffect(activity) {
        if (!isAuthenticated) unlock()
    }

    Scaffold(
        topBar = { AppTopBar(title = stringResource(R.string.secrets_title), onNavigationClick = onBack) },
        floatingActionButton = {
            if (isAuthenticated) {
                FloatingActionButton(onClick = { onNavigate(Route.SecretCreate) }) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.action_create))
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (!isAuthenticated) {
                // Экран блокировки (как в v1): без проверки список не показываем.
                Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("🔒", style = MaterialTheme.typography.displayLarge)
                    Text(
                        stringResource(R.string.secrets_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    Text(
                        "Для доступа приложите палец к сканеру отпечатков.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.outline,
                    )
                    if (!authError.isNullOrBlank()) {
                        Text(
                            authError!!,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                    androidx.compose.material3.Button(
                        onClick = { unlock() },
                        modifier = Modifier.padding(top = 24.dp),
                    ) {
                        Text("Разблокировать")
                    }
                }
            } else if (state.secrets.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.empty_no_data),
                    actionLabel = stringResource(R.string.action_create),
                    onAction = { onNavigate(Route.SecretCreate) },
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.secrets, key = { it.id }) { secret ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onNavigate(Route.SecretDetail(secret.id)) },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.Key, contentDescription = stringResource(R.string.cd_lock))
                                Text(
                                    secret.localLabel ?: secret.id.take(8),
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f).padding(start = 12.dp),
                                )
                                TextButton(onClick = { pendingDelete = secret.id }) {
                                    Text(stringResource(R.string.action_delete))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { id ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.action_delete)) },
            text = { Text(stringResource(R.string.action_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.onIntent(SecretsIntent.Delete(id))
                        pendingDelete = null
                    },
                ) {
                    Text(stringResource(R.string.action_confirm))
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
