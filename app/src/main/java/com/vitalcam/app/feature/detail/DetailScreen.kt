package com.vitalcam.app.feature.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vitalcam.app.R
import com.vitalcam.app.data.photo.PhotoBadgeFormatter
import com.vitalcam.app.data.photo.SavedPhoto
import com.vitalcam.app.feature.gallery.BackIconButton
import com.vitalcam.app.ui.components.GlassCard
import kotlinx.coroutines.launch

@Composable
fun DetailScreen(
    photo: SavedPhoto,
    isGeneratingInsight: Boolean = false,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onDelete: suspend () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val deleteFailedFallback = stringResource(R.string.delete_failed_fallback)
    val labels = PhotoBadgeFormatter.format(photo.reading, photo.capturedAtMillis)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BackIconButton(onClick = onBack)
            Text(
                text = stringResource(R.string.detail_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(modifier = Modifier.weight(1f))
        }
        AsyncImage(
            model = photo.uri,
            contentDescription = stringResource(R.string.saved_photo_description),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(16.dp)),
        )
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(labels.pulse, style = MaterialTheme.typography.titleMedium)
                    Text(labels.breathing, style = MaterialTheme.typography.titleMedium)
                }
                Text(labels.expression, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = labels.timestamp,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                )
                when {
                    photo.insight != null -> Column(
                        modifier = Modifier.padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.insight_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(photo.insight, style = MaterialTheme.typography.bodyMedium)
                    }
                    isGeneratingInsight -> Row(
                        modifier = Modifier.padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Text(
                            text = stringResource(R.string.insight_generating),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.wellness_disclaimer),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = onShare,
                enabled = !deleting,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.share_photo))
            }
            OutlinedButton(
                onClick = { confirmDelete = true },
                enabled = !deleting,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(if (deleting) R.string.deleting_entry else R.string.delete_entry))
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { if (!deleting) confirmDelete = false },
            title = { Text(stringResource(R.string.delete_entry)) },
            text = { Text(stringResource(R.string.delete_entry_confirmation)) },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }, enabled = !deleting) {
                    Text(stringResource(R.string.cancel_action))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!deleting) {
                            deleting = true
                            scope.launch {
                                try {
                                    onDelete()
                                } catch (error: Exception) {
                                    deleting = false
                                    confirmDelete = false
                                    deleteError = error.message ?: deleteFailedFallback
                                }
                            }
                        }
                    },
                    enabled = !deleting,
                ) {
                    Text(stringResource(R.string.delete_entry))
                }
            },
        )
    }

    if (deleteError != null) {
        AlertDialog(
            onDismissRequest = { deleteError = null },
            title = { Text(stringResource(R.string.entry_delete_failed)) },
            text = { Text(deleteError.orEmpty()) },
            confirmButton = {
                Button(onClick = { deleteError = null }) {
                    Text(stringResource(R.string.dismiss))
                }
            },
        )
    }
}
