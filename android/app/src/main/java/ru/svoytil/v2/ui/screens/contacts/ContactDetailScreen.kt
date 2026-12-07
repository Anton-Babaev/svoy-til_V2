package ru.svoytil.v2.ui.screens.contacts

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.svoytil.v2.R
import ru.svoytil.v2.domain.model.Contact
import ru.svoytil.v2.domain.repository.ContactRepository
import ru.svoytil.v2.ui.components.AppTopBar
import java.io.File
import javax.inject.Inject

@HiltViewModel
class ContactDetailViewModel @Inject constructor(
    private val contactRepository: ContactRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val id: String = savedStateHandle["id"] ?: ""

    val state = contactRepository.observeContact(id).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            contactRepository.deleteContact(id)
            onDone()
        }
    }
}

@Composable
fun ContactDetailScreen(
    onBack: () -> Unit,
    onNavigate: (ru.svoytil.v2.ui.navigation.Route) -> Unit,
    viewModel: ContactDetailViewModel = hiltViewModel(),
) {
    val contact by viewModel.state.collectAsState()
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.contact_detail_title), onNavigationClick = onBack)
        contact?.let { c: Contact ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(c.displayName, style = MaterialTheme.typography.headlineSmall)
                if (c.photoFileObjectId != null) {
                    AsyncImage(
                        model = File(c.photoFileObjectId),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(160.dp)
                            .clip(CircleShape)
                            .align(Alignment.CenterHorizontally),
                    )
                }
                c.website?.takeIf { it.isNotBlank() }?.let {
                    Text("Сайт: $it", style = MaterialTheme.typography.bodyMedium)
                }
                c.birthday?.takeIf { it.isNotBlank() }?.let {
                    Text("День рождения: $it", style = MaterialTheme.typography.bodyMedium)
                }
                c.note?.takeIf { it.isNotBlank() }?.let {
                    Text("Заметка: $it", style = MaterialTheme.typography.bodyMedium)
                }
                Text(stringResource(R.string.contact_phones), style = MaterialTheme.typography.titleSmall)
                c.phones.forEach { phone ->
                    Text(phone.number, style = MaterialTheme.typography.bodyLarge)
                    Button(
                        onClick = {
                            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${phone.number}")))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.action_call))
                    }
                }
                Button(
                    onClick = { onNavigate(ru.svoytil.v2.ui.navigation.Route.ContactEdit(c.id)) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.action_edit))
                }
                TextButton(
                    onClick = { viewModel.delete(onDone = onBack) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
