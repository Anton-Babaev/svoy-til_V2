package ru.svoytil.v2.ui.screens.dashboard

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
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
import ru.svoytil.v2.domain.model.AssistantStatus
import ru.svoytil.v2.domain.model.ContentMaterialType
import ru.svoytil.v2.domain.repository.ContentRepository
import ru.svoytil.v2.service.AssistantController
import ru.svoytil.v2.ui.navigation.Route
import ru.svoytil.v2.ui.screens.content.ContentTypeSelection
import javax.inject.Inject

data class DashboardUiState(
    val onApprovalCount: Int = 0,
    val assistantStatus: AssistantStatus = AssistantStatus.OFF,
    val assistantEnabled: Boolean = false,
    val assistantDownloadProgress: Int = 0,
    val isLoading: Boolean = true,
)

sealed interface DashboardIntent {
    data object ToggleAssistant : DashboardIntent
}

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val contentRepository: ContentRepository,
    private val assistantController: AssistantController,
    private val preferencesDataStore: PreferencesDataStore,
    private val contentTypeSelection: ContentTypeSelection,
) : ViewModel() {

    private val _state = MutableStateFlow(DashboardUiState())
    val state: StateFlow<DashboardUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            contentRepository.observeOnApprovalCount().collect { count ->
                _state.update { it.copy(onApprovalCount = count, isLoading = false) }
            }
        }
        viewModelScope.launch {
            assistantController.status.collect { status ->
                _state.update { it.copy(assistantStatus = status) }
            }
        }
        viewModelScope.launch {
            assistantController.downloadProgress.collect { bytes ->
                _state.update { it.copy(assistantDownloadProgress = bytes) }
            }
        }
        viewModelScope.launch {
            preferencesDataStore.assistantEnabled.collect { enabled ->
                _state.update { it.copy(assistantEnabled = enabled) }
            }
        }
    }

    fun onIntent(intent: DashboardIntent) {
        when (intent) {
            DashboardIntent.ToggleAssistant -> viewModelScope.launch {
                val enabled = _state.value.assistantEnabled
                preferencesDataStore.setAssistantEnabled(!enabled)
                if (!enabled) assistantController.start() else assistantController.stop()
            }
        }
    }

    fun selectContentType(type: ContentMaterialType) {
        contentTypeSelection.type = type
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onNavigate: (Route) -> Unit,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var showTypeDialog by remember { mutableStateOf(false) }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                DashboardDrawerContent(
                    onNavigate = { route ->
                        scope.launch { drawerState.close() }
                        onNavigate(route)
                    },
                )
            }
        },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(R.drawable.ic_logo),
                                contentDescription = stringResource(R.string.cd_logo),
                                modifier = Modifier.size(28.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.dashboard_title))
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.action_menu))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Строка поиска (открывает экран поиска)
                Surface(
                    onClick = { onNavigate(Route.Search) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.action_search))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            stringResource(R.string.dashboard_search_hint),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                // Логотип ассоциации по центру (текст уже внутри логотипа).
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_logo),
                        contentDescription = stringResource(R.string.cd_logo),
                        modifier = Modifier
                            .fillMaxWidth(0.7f)
                            .padding(horizontal = 16.dp),
                    )
                }

                Spacer(Modifier.weight(1f))

                // Кнопка «На согласовании (N)»
                FilledTonalButton(
                    onClick = { onNavigate(Route.ContentApproval) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(
                            R.string.dashboard_approvals,
                            state.onApprovalCount,
                        ),
                    )
                }

                // Создать контент
                Button(
                    onClick = { showTypeDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text(stringResource(R.string.dashboard_create_content))
                }

                // Отступ от системных кнопок (навигационная панель).
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }

    if (showTypeDialog) {
        AlertDialog(
            onDismissRequest = { showTypeDialog = false },
            title = { Text(stringResource(R.string.dashboard_create_content)) },
            text = {
                Column {
                    listOf(
                        ContentMaterialType.NEWS to R.string.content_type_news,
                        ContentMaterialType.EVENT to R.string.content_type_event,
                        ContentMaterialType.PROJECT to R.string.content_type_project,
                        ContentMaterialType.SUPPORT_MEASURE to R.string.content_type_support_measure,
                    ).forEach { (type, label) ->
                        TextButton(
                            onClick = {
                                viewModel.selectContentType(type)
                                showTypeDialog = false
                                onNavigate(Route.ContentCreate)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(label))
                        }
                    }
                }
            },
            confirmButton = {},
        )
    }
}

@Composable
private fun DashboardDrawerContent(onNavigate: (Route) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
        )
        HorizontalDivider()
        DrawerItem(stringResource(R.string.menu_calendar)) { onNavigate(Route.Calendar) }
        DrawerItem(stringResource(R.string.menu_contacts)) { onNavigate(Route.Contacts) }
        DrawerItem(stringResource(R.string.menu_secrets)) { onNavigate(Route.Secrets) }
        DrawerItem(stringResource(R.string.menu_documents)) { onNavigate(Route.Documents) }
        DrawerItem(stringResource(R.string.menu_chat)) { onNavigate(Route.Chat) }
        DrawerItem(stringResource(R.string.menu_settings)) { onNavigate(Route.Settings) }
        DrawerItem(stringResource(R.string.menu_features)) { onNavigate(Route.SettingsFeatures) }
    }
}

@Composable
private fun DrawerItem(label: String, onClick: () -> Unit) {
    NavigationDrawerItem(
        label = { Text(label) },
        selected = false,
        onClick = onClick,
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}
