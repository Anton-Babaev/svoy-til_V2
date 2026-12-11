package ru.svoytil.v2.ui.screens.content

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
import ru.svoytil.v2.domain.model.ContentMaterial
import ru.svoytil.v2.domain.model.ContentMaterialType
import ru.svoytil.v2.domain.model.ContentMedia
import ru.svoytil.v2.domain.model.ContentStatus
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.repository.ContentRepository
import ru.svoytil.v2.ui.components.AppTopBar
import ru.svoytil.v2.ui.components.EmptyState
import ru.svoytil.v2.ui.components.StatusChip
import ru.svoytil.v2.ui.navigation.Route
import javax.inject.Inject

data class ApprovalUiState(
    val materials: List<ContentMaterial> = emptyList(),
    val isLoading: Boolean = true,
    val media: Map<String, List<ContentMedia>> = emptyMap(),
)

sealed interface ApprovalIntent {
    data class Decide(val id: String, val approve: Boolean) : ApprovalIntent
}

private data class PickedPhoto(
    val name: String,
    val mime: String,
    val bytes: ByteArray,
)

@HiltViewModel
class ApprovalViewModel @Inject constructor(
    private val contentRepository: ContentRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val _state = MutableStateFlow(ApprovalUiState())
    val state: StateFlow<ApprovalUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            // Подтягиваем свежие материалы с сервера (в т.ч. созданные ИИ «на генерацию»),
            // иначе локальный Room не знает о новых ON_APPROVAL.
            contentRepository.sync()
        }
        viewModelScope.launch {
            contentRepository.observeMaterials(ContentStatus.ON_APPROVAL).collect { list ->
                _state.update { it.copy(materials = list, isLoading = false) }
                // Подгружаем медиа (обложку и галерею) для каждой карточки.
                list.forEach { material -> refreshMedia(material.id) }
            }
        }
    }

    fun onIntent(intent: ApprovalIntent) {
        when (intent) {
            is ApprovalIntent.Decide -> viewModelScope.launch {
                contentRepository.decideApproval(
                    intent.id,
                    if (intent.approve) ru.svoytil.v2.domain.model.ApprovalDecision.APPROVE
                    else ru.svoytil.v2.domain.model.ApprovalDecision.REJECT,
                )
            }
        }
    }

    /** Читает выбранное изображение из системного URI и загружает его в поле `field` материала. */
    fun addPhoto(materialId: String, uri: Uri, field: String) {
        viewModelScope.launch {
            val picked = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = context.contentResolver
                    val rawName = resolver.query(uri, null, null, null, null)?.use { cursor ->
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
                    } ?: "photo.jpg"
                    val name = rawName.trim().trim('"').ifBlank { "photo.jpg" }
                    val mime = resolver.getType(uri) ?: "image/jpeg"
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                    PickedPhoto(name = name, mime = mime, bytes = bytes)
                }.getOrNull()
            }
            if (picked != null && picked.bytes.isNotEmpty()) {
                uploadPhoto(materialId, picked.bytes, picked.name, picked.mime, field)
            }
        }
    }

    /** Обёртка над репозиторием: загрузка фото в поле `field` материала (обложка/галерея). */
    suspend fun uploadPhoto(id: String, bytes: ByteArray, name: String, mime: String, field: String) {
        contentRepository.uploadContentMedia(
            materialId = id,
            field = field,
            fileName = name,
            bytes = bytes,
            mime = mime,
        )
        refreshMedia(id)
    }

    /** Обёртка над репозиторием: список медиа материала. */
    suspend fun listMedia(id: String): List<ContentMedia> =
        when (val result = contentRepository.listContentMedia(id)) {
            is DomainResult.Success -> result.data
            is DomainResult.Error -> emptyList()
        }

    /** Скачивает байты медиа через авторизованный Retrofit-репозиторий. */
    suspend fun downloadMedia(materialId: String, mediaId: String): ByteArray? =
        when (val result = contentRepository.downloadContentMedia(materialId, mediaId)) {
            is DomainResult.Success -> result.data
            is DomainResult.Error -> null
        }

    private fun refreshMedia(materialId: String) {
        viewModelScope.launch {
            val list = listMedia(materialId)
            _state.update { it.copy(media = it.media + (materialId to list)) }
        }
    }
}

@Composable
fun ApprovalScreen(
    onBack: () -> Unit,
    onNavigate: (Route) -> Unit,
    viewModel: ApprovalViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    var pendingPhotoMaterialId by remember { mutableStateOf<String?>(null) }
    var pendingPhotoField by remember { mutableStateOf("images") }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        val materialId = pendingPhotoMaterialId
        if (uri != null && materialId != null) viewModel.addPhoto(materialId, uri, pendingPhotoField)
        pendingPhotoMaterialId = null
    }

    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.content_approval_title), onNavigationClick = onBack)
        if (state.materials.isEmpty() && !state.isLoading) {
            EmptyState(title = stringResource(R.string.dashboard_approvals_empty))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.materials, key = { it.id }) { material ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onNavigate(Route.ContentEdit(material.id)) },
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                material.type.toLabel(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(material.title, style = MaterialTheme.typography.titleMedium)
                            material.preview?.let {
                                Text(it, style = MaterialTheme.typography.bodyMedium)
                            }

                            // Медиа: сначала обложка (image), ниже — галерея (images).
                            val allMedia = state.media[material.id].orEmpty()
                            val cover = allMedia.filter { it.field == "image" }
                            val gallery = allMedia.filter { it.field == "images" }
                            if (cover.isNotEmpty()) {
                                Text(
                                    stringResource(R.string.approval_cover),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                MediaThumbnailsRow(
                                    materialId = material.id,
                                    media = cover,
                                    downloadMedia = viewModel::downloadMedia,
                                )
                            }
                            if (gallery.isNotEmpty()) {
                                Text(
                                    stringResource(R.string.approval_photos),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                MediaThumbnailsRow(
                                    materialId = material.id,
                                    media = gallery,
                                    downloadMedia = viewModel::downloadMedia,
                                )
                            }
                            TextButton(
                                onClick = {
                                    pendingPhotoMaterialId = material.id
                                    pendingPhotoField = "image"
                                    photoPicker.launch("image/*")
                                },
                            ) {
                                Text(stringResource(R.string.approval_add_cover))
                            }
                            TextButton(
                                onClick = {
                                    pendingPhotoMaterialId = material.id
                                    pendingPhotoField = "images"
                                    photoPicker.launch("image/*")
                                },
                            ) {
                                Text(stringResource(R.string.approval_add_photo))
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = {
                                        viewModel.onIntent(ApprovalIntent.Decide(material.id, true))
                                        // После утверждения — сразу к выбору площадки публикации.
                                        onNavigate(Route.ContentPublish(material.id))
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(R.string.approval_approve))
                                }
                                TextButton(
                                    onClick = { viewModel.onIntent(ApprovalIntent.Decide(material.id, false)) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        stringResource(R.string.approval_reject),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaThumbnailsRow(
    materialId: String,
    media: List<ContentMedia>,
    downloadMedia: suspend (String, String) -> ByteArray?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        media.forEach { item ->
            MediaThumbnail(
                materialId = materialId,
                item = item,
                downloadMedia = downloadMedia,
            )
        }
    }
}

@Composable
private fun MediaThumbnail(
    materialId: String,
    item: ContentMedia,
    downloadMedia: suspend (String, String) -> ByteArray?,
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, materialId, item.id) {
        value = withContext(Dispatchers.IO) {
            downloadMedia(materialId, item.id)?.let { bytes ->
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        }
    }
    bitmap?.let { bmp ->
        Image(
            bitmap = bmp,
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
    }
}

@Composable
private fun ContentMaterialType.toLabel(): String = when (this) {
    ContentMaterialType.NEWS -> stringResource(R.string.content_type_news)
    ContentMaterialType.EVENT -> stringResource(R.string.content_type_event)
    ContentMaterialType.PROJECT -> stringResource(R.string.content_type_project)
    ContentMaterialType.SUPPORT_MEASURE -> stringResource(R.string.content_type_support_measure)
    ContentMaterialType.TEAM_MEMBER -> stringResource(R.string.content_type_team_member)
}
