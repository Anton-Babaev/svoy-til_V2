package ru.svoytil.v2.ui.screens.contacts

import android.app.DatePickerDialog
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.svoytil.v2.R
import ru.svoytil.v2.domain.repository.ContactRepository
import ru.svoytil.v2.ui.components.AppTopBar
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

data class ContactEditUiState(
    val photoPath: String? = null,
    val displayName: String = "",
    val website: String = "",
    val birthday: String = "",
    val note: String = "",
    val saving: Boolean = false,
)

sealed interface ContactEditIntent {
    data class PhotoPicked(val uri: Uri?) : ContactEditIntent
    data object DeletePhoto : ContactEditIntent
    data class NameChanged(val value: String) : ContactEditIntent
    data class WebsiteChanged(val value: String) : ContactEditIntent
    data class BirthdayChanged(val value: String) : ContactEditIntent
    data class NoteChanged(val value: String) : ContactEditIntent
    data object Save : ContactEditIntent
}

@HiltViewModel
class ContactEditViewModel @Inject constructor(
    private val contactRepository: ContactRepository,
    savedStateHandle: SavedStateHandle,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val id: String = savedStateHandle["id"] ?: ""

    private val _state = MutableStateFlow(ContactEditUiState())
    val state: StateFlow<ContactEditUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            contactRepository.observeContact(id).collect { contact ->
                if (contact != null) {
                    _state.update {
                        it.copy(
                            displayName = contact.displayName,
                            photoPath = contact.photoFileObjectId,
                            website = contact.website.orEmpty(),
                            birthday = contact.birthday.orEmpty(),
                            note = contact.note.orEmpty(),
                        )
                    }
                }
            }
        }
    }

    fun onIntent(intent: ContactEditIntent) {
        when (intent) {
            is ContactEditIntent.PhotoPicked -> intent.uri?.let { uri ->
                viewModelScope.launch { savePhoto(uri) }
            }
            ContactEditIntent.DeletePhoto -> viewModelScope.launch {
                contactRepository.updateContactPhoto(id, null)
                _state.update { it.copy(photoPath = null) }
            }
            is ContactEditIntent.NameChanged -> _state.update { it.copy(displayName = intent.value) }
            is ContactEditIntent.WebsiteChanged -> _state.update { it.copy(website = intent.value) }
            is ContactEditIntent.BirthdayChanged -> _state.update { it.copy(birthday = intent.value) }
            is ContactEditIntent.NoteChanged -> _state.update { it.copy(note = intent.value) }
            ContactEditIntent.Save -> viewModelScope.launch {
                _state.update { it.copy(saving = true) }
                val s = _state.value
                contactRepository.updateContactDetails(
                    id,
                    s.displayName.trim(),
                    s.website.trim().ifBlank { null },
                    s.birthday.trim().ifBlank { null },
                    s.note.trim().ifBlank { null },
                )
                _state.update { it.copy(saving = false) }
            }
        }
    }

    /** Удаляет контакт; вызывается только после подтверждения в диалоге. */
    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            contactRepository.deleteContact(id)
            onDone()
        }
    }

    /** Копирует выбранное фото в локальное хранилище и сохраняет путь у контакта. */
    private suspend fun savePhoto(uri: Uri) {
        _state.update { it.copy(saving = true) }
        val path = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.filesDir, "contacts").apply { mkdirs() }
                val target = File(dir, "photo_$id.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                target.absolutePath
            }.getOrNull()
        }
        if (path != null) {
            contactRepository.updateContactPhoto(id, path)
            _state.update { it.copy(photoPath = path, saving = false) }
        } else {
            _state.update { it.copy(saving = false) }
        }
    }
}

@Composable
fun ContactEditScreen(
    onBack: () -> Unit,
    viewModel: ContactEditViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        viewModel.onIntent(ContactEditIntent.PhotoPicked(uri))
    }

    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.contact_edit_title), onNavigationClick = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.photoPath?.let { path ->
                AsyncImage(
                    model = File(path),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(120.dp)
                        .clip(CircleShape),
                )
            }

            Button(
                onClick = {
                    picker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.saving,
            ) {
                Text(stringResource(R.string.action_change_photo))
            }

            if (state.photoPath != null) {
                OutlinedButton(
                    onClick = { viewModel.onIntent(ContactEditIntent.DeletePhoto) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            }

            OutlinedTextField(
                value = state.displayName,
                onValueChange = { viewModel.onIntent(ContactEditIntent.NameChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Имя") },
                singleLine = true,
            )
            OutlinedTextField(
                value = state.website,
                onValueChange = { viewModel.onIntent(ContactEditIntent.WebsiteChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Сайт") },
                singleLine = true,
            )
            OutlinedButton(
                onClick = {
                    showBirthdayPicker(context, state.birthday) {
                        viewModel.onIntent(ContactEditIntent.BirthdayChanged(it))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (state.birthday.isBlank()) "День рождения" else "День рождения: ${state.birthday}")
            }
            OutlinedTextField(
                value = state.note,
                onValueChange = { viewModel.onIntent(ContactEditIntent.NoteChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Заметка") },
                minLines = 2,
            )

            Button(
                onClick = {
                    scope.launch {
                        viewModel.onIntent(ContactEditIntent.Save)
                        onBack()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = state.displayName.isNotBlank() && !state.saving,
            ) {
                Text(stringResource(R.string.action_save))
            }
            OutlinedButton(
                onClick = { showDeleteConfirm = true },
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.saving,
            ) {
                Text(stringResource(R.string.contact_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.contact_delete_confirm_title)) },
            text = { Text(stringResource(R.string.contact_delete_confirm_message, state.displayName)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.delete(onDone = onBack)
                    },
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

private fun showBirthdayPicker(context: Context, initial: String, onResult: (String) -> Unit) {
    val today = LocalDate.now()
    val d = runCatching { LocalDate.parse(initial) }.getOrDefault(today)
    DatePickerDialog(
        context,
        { _, y, m, day -> onResult("%04d-%02d-%02d".format(y, m + 1, day)) },
        d.year,
        d.monthValue - 1,
        d.dayOfMonth,
    ).show()
}
