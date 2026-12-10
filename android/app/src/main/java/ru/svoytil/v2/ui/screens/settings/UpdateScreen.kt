package ru.svoytil.v2.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import ru.svoytil.v2.BuildConfig
import ru.svoytil.v2.R
import ru.svoytil.v2.data.repository.UpdateDownloadManager
import ru.svoytil.v2.data.repository.UpdateDownloadState
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.repository.UpdateRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.util.ApkInstaller
import javax.inject.Inject

data class UpdateUiState(
    val currentVersion: String = BuildConfig.VERSION_NAME,
    val latestVersion: String? = null,
    val changelog: String? = null,
    val error: String? = null,
)

sealed interface UpdateIntent {
    data object Check : UpdateIntent
    data object Download : UpdateIntent
}

@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val updateRepository: UpdateRepository,
    val downloadManager: UpdateDownloadManager,
) : ViewModel() {

    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    fun onIntent(intent: UpdateIntent) {
        when (intent) {
            UpdateIntent.Check -> viewModelScope.launch {
                when (val r = updateRepository.checkForUpdate(_state.value.currentVersion)) {
                    is DomainResult.Success -> _state.update {
                        it.copy(latestVersion = r.data?.version, changelog = r.data?.changelog)
                    }
                    is DomainResult.Error -> _state.update { it.copy(error = r.message) }
                }
            }
            UpdateIntent.Download -> viewModelScope.launch {
                val check = updateRepository.checkForUpdate(_state.value.currentVersion)
                val update = (check as? DomainResult.Success)?.data ?: return@launch
                downloadManager.download(update)
            }
        }
    }
}

@Composable
fun UpdateScreen(
    onBack: () -> Unit,
    viewModel: UpdateViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val downloadState by viewModel.downloadManager.state.collectAsState()
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.update_title), onNavigationClick = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.update_current_version, state.currentVersion))
            state.latestVersion?.let {
                Text(stringResource(R.string.update_new_version, it))
            } ?: Text(stringResource(R.string.update_up_to_date))

            state.changelog?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall)
            }

            when (val d = downloadState) {
                is UpdateDownloadState.Downloading -> {
                    val mb = d.downloadedBytes / 1048576.0
                    val label = if (d.totalBytes > 0) {
                        val percent = (d.progress * 100).toInt().coerceIn(0, 100)
                        "Скачивание… $percent% (${"%.1f".format(mb)} МБ)"
                    } else {
                        "Скачивание… ${"%.2f".format(mb)} МБ"
                    }
                    LinearProgressIndicator(progress = { d.progress }, modifier = Modifier.fillMaxWidth())
                    Text(
                        label,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                is UpdateDownloadState.Error -> Text(d.message, color = MaterialTheme.colorScheme.error)
                is UpdateDownloadState.Done -> Text(
                    stringResource(R.string.update_downloaded_verified),
                    style = MaterialTheme.typography.bodySmall,
                )
                UpdateDownloadState.Idle -> Unit
            }

            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }

            Button(
                onClick = { viewModel.onIntent(UpdateIntent.Check) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.action_check_updates))
            }
            if (state.latestVersion != null) {
                Button(
                    onClick = { viewModel.onIntent(UpdateIntent.Download) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = downloadState !is UpdateDownloadState.Downloading,
                ) {
                    Text(stringResource(R.string.action_download))
                }
            }
            (downloadState as? UpdateDownloadState.Done)?.let { done ->
                Button(
                    onClick = { ApkInstaller.install(context, done.apkPath) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.action_install))
                }
            }
        }
    }
}
