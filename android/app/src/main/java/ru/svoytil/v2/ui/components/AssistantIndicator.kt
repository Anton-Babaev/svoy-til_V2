package ru.svoytil.v2.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.svoytil.v2.R
import ru.svoytil.v2.domain.model.AssistantStatus
import ru.svoytil.v2.ui.theme.LocalStatusColors

/**
 * Индикатор статуса ассистента. Объявляется через liveRegion (07 §4.5),
 * чтобы TalkBack озвучивал смену статуса (hands-free).
 */
@Composable
fun AssistantIndicator(
    status: AssistantStatus,
    modifier: Modifier = Modifier,
) {
    val statusColors = LocalStatusColors.current
    val (label, contentColor) = when (status) {
        AssistantStatus.OFF -> stringResource(R.string.assistant_status_off) to
            MaterialTheme.colorScheme.onSurfaceVariant
        AssistantStatus.LOADING -> stringResource(R.string.assistant_status_loading) to
            statusColors.info
        AssistantStatus.LISTENING -> stringResource(R.string.assistant_status_listening) to
            statusColors.info
        AssistantStatus.SPEAKING -> stringResource(R.string.assistant_status_speaking) to
            statusColors.success
        AssistantStatus.RECORDING,
        AssistantStatus.PROCESSING,
        -> stringResource(R.string.assistant_status_processing) to statusColors.info
    }

    Row(
        modifier = modifier
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (status) {
            AssistantStatus.LOADING -> CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.dp,
            )
            AssistantStatus.OFF -> Icon(
                Icons.Filled.MicOff,
                contentDescription = stringResource(R.string.cd_mic_off),
                tint = contentColor,
            )
            else -> Icon(
                Icons.Filled.Mic,
                contentDescription = stringResource(R.string.cd_mic_on),
                tint = contentColor,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(text = label, color = contentColor, style = MaterialTheme.typography.bodyMedium)
    }
}
