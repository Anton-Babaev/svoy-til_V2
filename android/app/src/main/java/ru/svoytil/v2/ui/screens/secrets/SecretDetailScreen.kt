package ru.svoytil.v2.ui.screens.secrets

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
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
import ru.svoytil.v2.domain.repository.SecretRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.navigation.Route
import java.util.Base64
import javax.inject.Inject

data class SecretDetailUiState(
    val isLoading: Boolean = true,
    val notFound: Boolean = false,
    val decryptFailed: Boolean = false,
    val name: String = "",
    val value: String = "",
    val note: String = "",
    val fields: List<SecretField> = emptyList(),
)

@HiltViewModel
class SecretDetailViewModel @Inject constructor(
    private val secretRepository: SecretRepository,
    private val cryptoManager: CryptoManager,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val id: String = savedStateHandle[Route.SecretDetail.ARG_ID] ?: ""

    private val _state = MutableStateFlow(SecretDetailUiState())
    val state: StateFlow<SecretDetailUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            secretRepository.observeSecret(id).collect { secret ->
                if (secret == null) {
                    _state.update { it.copy(isLoading = false, notFound = true) }
                    return@collect
                }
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
                }
                _state.update {
                    if (payload.isSuccess) {
                        val p = payload.getOrThrow()
                        it.copy(
                            isLoading = false,
                            name = secret.localLabel ?: secret.id.take(8),
                            value = p.value,
                            note = p.note,
                            fields = p.fields,
                        )
                    } else {
                        it.copy(
                            isLoading = false,
                            decryptFailed = true,
                            name = secret.localLabel ?: secret.id.take(8),
                        )
                    }
                }
            }
        }
    }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            secretRepository.deleteSecret(id)
            onDone()
        }
    }
}

@Composable
fun SecretDetailScreen(
    onBack: () -> Unit,
    onNavigate: (Route) -> Unit,
    viewModel: SecretDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    var pendingDelete by remember { mutableStateOf(false) }
    var showValue by remember { mutableStateOf(false) }
    var revealError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }

    Scaffold(
        topBar = { AppTopBar(title = "Секрет", onNavigationClick = onBack) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                state.isLoading -> Text(stringResource(R.string.loading))
                state.notFound -> Text("Секрет не найден")
                state.decryptFailed -> Text("Не удалось расшифровать секрет")
                else -> {
                    Text(state.name, style = MaterialTheme.typography.headlineSmall)
                    if (state.value.isNotBlank()) {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                                Text("Значение", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    if (showValue) state.value else "••••••••",
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                TextButton(onClick = {
                                    if (showValue) {
                                        showValue = false
                                    } else if (activity != null) {
                                        revealSecretValue(
                                            activity,
                                            onRevealed = { showValue = true; revealError = null },
                                            onError = { revealError = it },
                                        )
                                    } else {
                                        revealError = "Биометрия недоступна на этом экране"
                                    }
                                }) {
                                    Text(if (showValue) "Скрыть" else "Показать")
                                }
                                if (!revealError.isNullOrBlank()) {
                                    Text(
                                        revealError!!,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                    if (state.fields.isNotEmpty()) {
                        state.fields.forEach { field ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                                    Text(field.key, style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        if (showValue) field.value else "••••••••",
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                }
                            }
                        }
                    }
                    if (state.note.isNotBlank()) {
                        Text(state.note, style = MaterialTheme.typography.bodyLarge)
                    }
                    Button(
                        onClick = { onNavigate(Route.SecretEdit(viewModel.id)) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.action_edit))
                    }
                    OutlinedButton(
                        onClick = { pendingDelete = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    if (pendingDelete) {
        AlertDialog(
            onDismissRequest = { pendingDelete = false },
            title = { Text(stringResource(R.string.action_delete)) },
            text = { Text("Удалить этот секрет?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = false
                        viewModel.delete(onDone = onBack)
                    },
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

private fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}

/** Вторая проверка по отпечатку перед показом скрытого значения (без обхода). */
private fun revealSecretValue(activity: FragmentActivity, onRevealed: () -> Unit, onError: (String) -> Unit) {
    val authenticators = BIOMETRIC_STRONG
    val manager = BiometricManager.from(activity)
    val can = manager.canAuthenticate(authenticators)
    if (can != BiometricManager.BIOMETRIC_SUCCESS) {
        onError("Биометрия недоступна — отпечаток не настроен или сканер недоступен")
        return
    }
    val builder = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Подтвердите доступ")
        .setSubtitle("Приложите палец к сканеру")
        .setNegativeButtonText("Отмена")
        .setAllowedAuthenticators(authenticators)
    val executor = androidx.core.content.ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(activity, executor, object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            onRevealed()
        }

        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
            if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                errorCode != BiometricPrompt.ERROR_CANCELED &&
                errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
            ) {
                onError(errString.toString())
            }
        }
    })
    try {
        prompt.authenticate(builder.build())
    } catch (e: Exception) {
        onError(e.message ?: "Не удалось запустить сканер отпечатков")
    }
}
