package ru.svoytil.v2.ui.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.repository.AuthRepository
import javax.inject.Inject

data class RegistrationUiState(
    val registrationCode: String = "",
    val deviceName: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
)

sealed interface RegistrationIntent {
    data class CodeChanged(val value: String) : RegistrationIntent
    data class NameChanged(val value: String) : RegistrationIntent
}

@HiltViewModel
class RegistrationViewModel @Inject constructor(
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(RegistrationUiState())
    val state: StateFlow<RegistrationUiState> = _state.asStateFlow()

    fun onIntent(intent: RegistrationIntent) {
        when (intent) {
            is RegistrationIntent.CodeChanged -> _state.update { it.copy(registrationCode = intent.value, error = null) }
            is RegistrationIntent.NameChanged -> _state.update { it.copy(deviceName = intent.value) }
        }
    }

    fun submit(onRegistered: () -> Unit) {
        val code = _state.value.registrationCode.trim()
        if (code.isBlank()) {
            _state.update { it.copy(error = "Введите код регистрации") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            val deviceName = _state.value.deviceName.trim().ifBlank { null }
            when (val result = authRepository.register(code, deviceName)) {
                is DomainResult.Success -> onRegistered()
                is DomainResult.Error -> _state.update { it.copy(isLoading = false, error = result.message) }
            }
        }
    }
}

@Composable
fun RegistrationScreen(
    onRegistered: () -> Unit,
    viewModel: RegistrationViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.registration_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = state.registrationCode,
            onValueChange = { viewModel.onIntent(RegistrationIntent.CodeChanged(it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.registration_code)) },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = state.deviceName,
            onValueChange = { viewModel.onIntent(RegistrationIntent.NameChanged(it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.registration_device_name)) },
            singleLine = true,
        )
        if (state.error != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                state.error.orEmpty(),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { viewModel.submit(onRegistered) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.isLoading,
        ) {
            Text(stringResource(R.string.registration_enter))
        }
    }
}
