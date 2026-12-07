package ru.svoytil.v2.ui.screens.documents

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.svoytil.v2.R
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.model.StoredFile
import ru.svoytil.v2.domain.repository.FileRepository
import ru.svoytil.v2.ui.components.AppTopBar
import java.util.UUID
import javax.inject.Inject

data class DocumentsUiState(
    val files: List<StoredFile> = emptyList(),
    val isLoading: Boolean = true,
    val uploading: Boolean = false,
    val error: String? = null,
)

sealed interface DocumentsIntent {
    data class Delete(val id: String) : DocumentsIntent
}

@HiltViewModel
class DocumentsViewModel @Inject constructor(
    private val fileRepository: FileRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val _state = MutableStateFlow(DocumentsUiState())
    val state: StateFlow<DocumentsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            // Подтягиваем список с сервера (в т.ч. новые/общие файлы),
            // иначе локальный Room не знает о свежих SHARED/PERSONAL.
            fileRepository.sync()
        }
        viewModelScope.launch {
            fileRepository.observeFiles().collect { list ->
                _state.update { it.copy(files = list, isLoading = false) }
            }
        }
    }

    fun onIntent(intent: DocumentsIntent) {
        when (intent) {
            is DocumentsIntent.Delete -> viewModelScope.launch { fileRepository.deleteFile(intent.id) }
        }
    }

    fun rename(id: String, newName: String, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val r = fileRepository.renameFile(id, newName)
            onDone(r is DomainResult.Success)
        }
    }

    fun open(file: StoredFile) {
        viewModelScope.launch {
            val r = fileRepository.downloadAndOpen(file)
            if (r is DomainResult.Error) {
                _state.update { it.copy(error = r.message) }
            }
        }
    }

    fun upload(uri: Uri, scope: String) {
        viewModelScope.launch {
            _state.update { it.copy(uploading = true, error = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = context.contentResolver
                    val rawName = resolver.query(uri, null, null, null, null)?.use { cursor ->
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
                    } ?: "document"
                    // Некоторые провайдеры отдают DISPLAY_NAME с кавычками («file.docx») — чистим.
                    val name = rawName.trim().trim('"').ifBlank { "document" }
                    val mime = resolver.getType(uri) ?: "application/octet-stream"
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                    val file = StoredFile(
                        id = UUID.randomUUID().toString(),
                        originalName = name,
                        mimeType = mime,
                        sizeBytes = bytes.size.toLong(),
                        scope = scope,
                    )
                    fileRepository.uploadFile(file, bytes)
                }
            }
            result.exceptionOrNull()?.let { e ->
                Log.e(TAG, "upload failed", e)
            }
            _state.update {
                val r = result.getOrNull()
                when {
                    result.isFailure -> it.copy(uploading = false, error = "Что-то пошло не так")
                    r is DomainResult.Error ->
                        it.copy(uploading = false, error = "Что-то пошло не так").also {
                            Log.e(TAG, "upload DomainResult.Error: ${r.message}", r.cause)
                        }
                    else -> it.copy(uploading = false)
                }
            }
        }
    }

    private companion object {
        const val TAG = "Documents"
    }
}

private fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}

@Composable
fun DocumentsScreen(
    onBack: () -> Unit,
    viewModel: DocumentsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    val currentOnBack by rememberUpdatedState(onBack)

    // Просматриваемый раздел: null = корень; "PERSONAL" / "SHARED" = открытый список.
    var section by remember { mutableStateOf<String?>(null) }
    // «Личные» требуют биометрии перед показом.
    var personalGranted by remember { mutableStateOf(false) }

    var showAddChoice by remember { mutableStateOf(false) }
    var pendingScope by remember { mutableStateOf<String?>(null) }  // куда добавляем (после выбора)
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    var pendingRename by remember { mutableStateOf<StoredFile?>(null) }
    var renameText by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val scope = pendingScope
        if (uri != null && scope != null) viewModel.upload(uri, scope)
        pendingScope = null
    }

    // Биометрия для «Личных».
    fun requestPersonal() {
        val fragmentActivity = activity
        if (fragmentActivity == null) { personalGranted = true; section = "PERSONAL"; return }
        val authenticators = BIOMETRIC_STRONG
        val manager = BiometricManager.from(fragmentActivity)
        val can = manager.canAuthenticate(authenticators)
        if (can != BiometricManager.BIOMETRIC_SUCCESS) {
            personalGranted = true
            section = "PERSONAL"
            return
        }
        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Доступ к личным документам")
            .setSubtitle("Приложите палец к сканеру")
            .setNegativeButtonText("Отмена")
            .setAllowedAuthenticators(authenticators)
        val executor = androidx.core.content.ContextCompat.getMainExecutor(fragmentActivity)
        val prompt = BiometricPrompt(
            fragmentActivity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    personalGranted = true
                    section = "PERSONAL"
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    // Отказ/отмена — остаёмся в разделе «Документы».
                    section = null
                }
            },
        )
        try {
            prompt.authenticate(builder.build())
        } catch (e: Exception) {
            section = null
        }
    }

    val personal = state.files.filter { it.scope == "PERSONAL" }
    val shared = state.files.filter { it.scope == "SHARED" }

    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(
            title = stringResource(R.string.documents_title),
            onNavigationClick = {
                if (section != null) section = null else onBack()
            },
        )

        when (section) {
            null -> {
                // Корень: «Добавить» (+ «Личные»/«Общие», если уже есть файлы).
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (personal.isNotEmpty()) {
                        Button(onClick = { requestPersonal() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Личные")
                        }
                    }
                    if (shared.isNotEmpty()) {
                        Button(onClick = { section = "SHARED" }, modifier = Modifier.fillMaxWidth()) {
                            Text("Общие")
                        }
                    }
                    Button(
                        onClick = { showAddChoice = true },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.uploading,
                    ) {
                        Text(if (state.uploading) stringResource(R.string.loading) else stringResource(R.string.action_add))
                    }
                    state.error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            "PERSONAL" -> FileList(
                files = personal,
                onRename = { f -> pendingRename = f; renameText = f.originalName },
                onDelete = { f -> pendingDelete = f.id },
                onOpen = { f -> viewModel.open(f) },
            )
            "SHARED" -> FileList(
                files = shared,
                onRename = { f -> pendingRename = f; renameText = f.originalName },
                onDelete = { f -> pendingDelete = f.id },
                onOpen = { f -> viewModel.open(f) },
            )
        }
    }

    // Диалог выбора раздела при добавлении.
    if (showAddChoice) {
        AlertDialog(
            onDismissRequest = { showAddChoice = false },
            title = { Text("Куда добавить?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        showAddChoice = false
                        pendingScope = "PERSONAL"
                        picker.launch(arrayOf("*/*"))
                    }, modifier = Modifier.fillMaxWidth()) { Text("В личные") }
                    TextButton(onClick = {
                        showAddChoice = false
                        pendingScope = "SHARED"
                        picker.launch(arrayOf("*/*"))
                    }, modifier = Modifier.fillMaxWidth()) { Text("В общие") }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showAddChoice = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    // Удаление с подтверждением.
    pendingDelete?.let { id ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.action_delete)) },
            text = { Text("Удалить документ с сервера?") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.onIntent(DocumentsIntent.Delete(id))
                    pendingDelete = null
                }) { Text(stringResource(R.string.action_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    // Переименование.
    pendingRename?.let { file ->
        AlertDialog(
            onDismissRequest = { pendingRename = null },
            title = { Text("Переименовать") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("Название") },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = renameText.trim()
                    if (name.isNotEmpty()) {
                        viewModel.rename(file.id, name)
                    }
                    pendingRename = null
                }) { Text(stringResource(R.string.action_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRename = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun FileList(
    files: List<StoredFile>,
    onRename: (StoredFile) -> Unit,
    onDelete: (StoredFile) -> Unit,
    onOpen: (StoredFile) -> Unit,
) {
    if (files.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Пока пусто", color = MaterialTheme.colorScheme.outline)
        }
        return
    }
    LazyColumn(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(files, key = { it.id }) { file ->
            Card(modifier = Modifier.fillMaxWidth().clickable { onOpen(file) }) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        file.originalName,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    // слева — переименовать, справа — удалить (иконки)
                    IconButton(onClick = { onRename(file) }) {
                        Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = "Переименовать")
                    }
                    IconButton(onClick = { onDelete(file) }) {
                        Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.action_delete), tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}
