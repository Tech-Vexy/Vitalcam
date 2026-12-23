package com.vitalcam.app.feature.result

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vitalcam.app.R
import com.vitalcam.app.data.photo.PhotoBadgeFormatter
import com.vitalcam.app.data.photo.SavedPhoto
import com.vitalcam.app.ui.components.GlassCard

@Composable
fun ResultScreen(
    photo: SavedPhoto,
    historyWarning: Boolean,
    insight: String?,
    insightPending: Boolean,
    onShare: () -> Unit,
    onRetake: () -> Unit,
    onOpenGallery: () -> Unit,
) {
    // Returning to the camera after the save flow must recreate it cleanly;
    // the underlying camera entry no longer has its captured bitmap in memory.
    BackHandler(onBack = onRetake)
    val labels = PhotoBadgeFormatter.format(photo.reading, photo.capturedAtMillis)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.result_title), style = MaterialTheme.typography.headlineMedium)
        AsyncImage(
            model = photo.uri,
            contentDescription = stringResource(R.string.saved_photo_description),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        )
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(labels.pulse, style = MaterialTheme.typography.titleMedium)
                Text(labels.breathing, style = MaterialTheme.typography.titleMedium)
                Text(labels.timestamp, style = MaterialTheme.typography.bodyMedium)
                if (insight != null || insightPending) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.insight_title), style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = insight ?: stringResource(R.string.insight_generating),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                if (historyWarning) {
                    Text(
                        text = stringResource(R.string.history_save_warning),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Button(onClick = onShare, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.share_photo))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = onRetake) {
                        Text(stringResource(R.string.retake_photo))
                    }
                    OutlinedButton(onClick = onOpenGallery) {
                        Text(stringResource(R.string.open_gallery))
                    }
                }
                Text(
                    text = stringResource(R.string.wellness_disclaimer),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}