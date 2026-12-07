package ru.svoytil.v2.ui.screens.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.svoytil.v2.R
import ru.svoytil.v2.domain.model.Contact
import ru.svoytil.v2.domain.repository.ContactRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.components.EmptyState
import ru.svoytil.v2.ui.navigation.Route
import java.io.File
import javax.inject.Inject

data class ContactsUiState(
    val contacts: List<Contact> = emptyList(),
    val isLoading: Boolean = true,
    val importing: Boolean = false,
    val candidates: List<Contact> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
)

sealed interface ContactsIntent {
    data object LoadPhoneBook : ContactsIntent
    data class ToggleSelect(val id: String) : ContactsIntent
    data object SelectAll : ContactsIntent
    data object ImportSelected : ContactsIntent
    data object DismissPhoneBook : ContactsIntent
}

@HiltViewModel
class ContactsViewModel @Inject constructor(
    private val contactRepository: ContactRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ContactsUiState())
    val state: StateFlow<ContactsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            contactRepository.observeContacts().collect { list ->
                _state.update { it.copy(contacts = list, isLoading = false) }
            }
        }
    }

    fun onIntent(intent: ContactsIntent) {
        when (intent) {
            ContactsIntent.LoadPhoneBook -> {
                val existing = _state.value.contacts.map { it.id }.toSet()
                val candidates = contactRepository.readPhoneBook().filter { it.id !in existing }
                _state.update { it.copy(candidates = candidates, selectedIds = emptySet()) }
            }
            is ContactsIntent.ToggleSelect -> _state.update { s ->
                val sel = if (intent.id in s.selectedIds) s.selectedIds - intent.id else s.selectedIds + intent.id
                s.copy(selectedIds = sel)
            }
            ContactsIntent.SelectAll -> _state.update { s ->
                val all = s.candidates.map { it.id }.toSet()
                val allSelected = all.isNotEmpty() && s.selectedIds.containsAll(all)
                s.copy(selectedIds = if (allSelected) emptySet() else all)
            }
            ContactsIntent.ImportSelected -> viewModelScope.launch {
                val selected = _state.value.candidates.filter { it.id in _state.value.selectedIds }
                _state.update { it.copy(importing = true) }
                contactRepository.importContacts(selected)
                _state.update { it.copy(importing = false, candidates = emptyList(), selectedIds = emptySet()) }
            }
            ContactsIntent.DismissPhoneBook ->
                _state.update { it.copy(candidates = emptyList(), selectedIds = emptySet()) }
        }
    }
}

@Composable
fun ContactsScreen(
    onBack: () -> Unit,
    onNavigate: (Route) -> Unit,
    viewModel: ContactsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) viewModel.onIntent(ContactsIntent.LoadPhoneBook) }
    fun requestImport() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            viewModel.onIntent(ContactsIntent.LoadPhoneBook)
        } else {
            contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.contacts_title), onNavigationClick = onBack)
        if (state.contacts.isEmpty() && !state.isLoading) {
            EmptyState(
                title = stringResource(R.string.contacts_empty),
                actionLabel = stringResource(R.string.action_import),
                onAction = { requestImport() },
            )
        } else {
            LazyColumn(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Button(
                        onClick = { requestImport() },
                        enabled = !state.importing,
                    ) {
                        Text(stringResource(R.string.action_import))
                    }
                }
                items(state.contacts, key = { it.id }) { contact ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onNavigate(Route.ContactDetail(contact.id)) },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (contact.photoFileObjectId != null) {
                                AsyncImage(
                                    model = File(contact.photoFileObjectId),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(46.dp).clip(CircleShape),
                                )
                            } else {
                                Icon(
                                    Icons.Filled.Person,
                                    contentDescription = null,
                                    modifier = Modifier.size(46.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                contact.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.candidates.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { viewModel.onIntent(ContactsIntent.DismissPhoneBook) },
            title = { Text("Выбор контактов") },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    item {
                        val allIds = state.candidates.map { it.id }.toSet()
                        val allSelected = allIds.isNotEmpty() && state.selectedIds.containsAll(allIds)
                        TextButton(onClick = { viewModel.onIntent(ContactsIntent.SelectAll) }) {
                            Text(if (allSelected) "Снять все" else "Выбрать все")
                        }
                    }
                    items(state.candidates, key = { it.id }) { c ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = c.id in state.selectedIds,
                                onCheckedChange = { viewModel.onIntent(ContactsIntent.ToggleSelect(c.id)) },
                            )
                            Text(c.displayName, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.onIntent(ContactsIntent.ImportSelected) },
                    enabled = state.selectedIds.isNotEmpty(),
                ) {
                    Text(stringResource(R.string.action_import))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.onIntent(ContactsIntent.DismissPhoneBook) }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
