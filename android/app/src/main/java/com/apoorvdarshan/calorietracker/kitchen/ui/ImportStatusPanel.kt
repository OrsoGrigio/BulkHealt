package com.apoorvdarshan.calorietracker.kitchen.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.apoorvdarshan.calorietracker.R
import com.apoorvdarshan.calorietracker.kitchen.ImportError
import com.apoorvdarshan.calorietracker.kitchen.data.ImportJobEntity
import com.apoorvdarshan.calorietracker.kitchen.data.ImportStatus

/**
 * Progress or failure of one import, with the way forward: wait, paste the caption, or retry.
 * Shown in the share sheet and at the top of the Recipes tab.
 */
@Composable
fun ImportStatusPanel(
    job: ImportJobEntity,
    onRetry: () -> Unit,
    onRetryWithText: (String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (job.status) {
            ImportStatus.QUEUED, ImportStatus.EXTRACTING -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.kitchen_importing), modifier = Modifier.padding(start = 12.dp))
                }
                Text(
                    stringResource(R.string.kitchen_importing_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                job.sharedUrl?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
            }
            ImportStatus.FAILED -> {
                var pasted by rememberSaveable(job.id) { mutableStateOf("") }
                val askForText = job.errorCode == ImportError.LINK_ONLY || job.errorCode == ImportError.NO_RECIPE ||
                    job.errorCode == ImportError.NETWORK
                Text(stringResource(R.string.kitchen_status_failed), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(messageFor(job.errorCode)), style = MaterialTheme.typography.bodyMedium)
                job.sharedUrl?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                if (askForText) {
                    OutlinedTextField(
                        value = pasted,
                        onValueChange = { pasted = it },
                        placeholder = { Text(stringResource(R.string.kitchen_paste_hint)) },
                        minLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.kitchen_cancel))
                    }
                    Button(
                        onClick = { if (askForText) onRetryWithText(pasted) else onRetry() },
                        enabled = !askForText || pasted.isNotBlank(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(if (askForText) R.string.kitchen_import else R.string.kitchen_retry))
                    }
                }
            }
            else -> Unit
        }
    }
}

private fun messageFor(code: String?): Int = when (code) {
    ImportError.LINK_ONLY -> R.string.kitchen_error_link_only
    ImportError.NO_RECIPE -> R.string.kitchen_error_no_recipe
    ImportError.UNREADABLE -> R.string.kitchen_error_unreadable
    ImportError.AI_UNAVAILABLE -> R.string.kitchen_error_ai
    ImportError.NETWORK -> R.string.kitchen_error_network
    else -> R.string.kitchen_error_unreadable
}
