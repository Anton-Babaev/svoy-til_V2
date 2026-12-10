package ru.svoytil.v2.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.svoytil.v2.R
import ru.svoytil.v2.domain.model.Setting
import ru.svoytil.v2.domain.repository.SettingsRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.components.EmptyState
import javax.inject.Inject

/** Пара «фраза → действие» из словаря пользователя. */
data class PhraseAlias(val phrase: String, val action: String)

/** Действия, доступные в словаре фраз. */
object PhraseActions {
    val ALL = listOf(
        "create:TASK" to R.string.phrases_action_task,
        "create:REMINDER" to R.string.phrases_action_reminder,
        "create:EVENT" to R.string.phrases_action_event,
        "open:calendar" to R.string.phrases_action_open_calendar,
        "open:contacts" to R.string.phrases_action_open_contacts,
        "open:secrets" to R.string.phrases_action_open_secrets,
        "open:documents" to R.string.phrases_action_open_documents,
        "search" to R.string.phrases_action_search,
    )

    fun label(action: String): Int = ALL.firstOrNull { it.first == action }?.second
        ?: R.string.phrases_action_task
}

private const val ALIAS_PREFIX = "alias_"

@HiltViewModel
class PhrasesViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    val aliases: StateFlow<List<PhraseAlias>> = settingsRepository.observeSettings()
        .map { map ->
            map.entries
                .filter { it.key.startsWith(ALIAS_PREFIX) && it.value.value.isNotBlank() }
                .map { PhraseAlias(it.key.removePrefix(ALIAS_PREFIX), it.value.value) }
                .sortedBy { it.phrase }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun add(phrase: String, action: String) {
        val key = ALIAS_PREFIX + phrase.trim().lowercase()
        if (key.length <= ALIAS_PREFIX.length || phrase.isBlank()) return
        viewModelScope.launch { settingsRepository.setSetting(key, action) }
    }

    fun remove(alias: PhraseAlias) {
        // Пустое значение = «удалено» (клиент его не показывает).
        viewModelScope.launch {
            settingsRepository.setSetting(ALIAS_PREFIX + alias.phrase, "")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhrasesScreen(
    onBack: () -> Unit,
    viewModel: PhrasesViewModel = hiltViewModel(),
) {
    val aliases by viewModel.aliases.collectAsState()
    var showAddDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { AppTopBar(title = stringResource(R.string.phrases_title), onNavigationClick = onBack) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = stringResource(R.string.action_add),
                )
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Text(
                stringResource(R.string.phrases_description),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(16.dp),
            )
            if (aliases.isEmpty()) {
                EmptyState(title = stringResource(R.string.phrases_empty))
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(aliases, key = { it.phrase }) { alias ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("«${alias.phrase}»", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    stringResource(PhraseActions.label(alias.action)),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            TextButton(onClick = { viewModel.remove(alias) }) {
                                Text(stringResource(R.string.action_delete))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddPhraseDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { phrase, action ->
                viewModel.add(phrase, action)
                showAddDialog = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddPhraseDialog(
    onDismiss: () -> Unit,
    onAdd: (String, String) -> Unit,
) {
    var phrase by remember { mutableStateOf("") }
    var action by remember { mutableStateOf(PhraseActions.ALL.first().first) }
    var expanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.phrases_add_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = phrase,
                    onValueChange = { phrase = it },
                    label = { Text(stringResource(R.string.phrases_field_phrase)) },
                    placeholder = { Text(stringResource(R.string.phrases_field_phrase_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                ) {
                    OutlinedTextField(
                        value = stringResource(PhraseActions.label(action)),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.phrases_field_action)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier.fillMaxWidth().menuAnchor(),
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        PhraseActions.ALL.forEach { (value, label) ->
                            DropdownMenuItem(
                                text = { Text(stringResource(label)) },
                                onClick = {
                                    action = value
                                    expanded = false
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onAdd(phrase, action) }, enabled = phrase.isNotBlank()) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
