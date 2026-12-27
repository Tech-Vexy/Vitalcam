package com.vitalcam.app.feature.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitalcam.app.R
import com.vitalcam.app.data.history.HistoryRepository
import com.vitalcam.app.data.local.PhotoEntryEntity
import com.vitalcam.app.data.local.toSavedPhoto
import com.vitalcam.app.data.photo.PhotoBadgeFormatter
import com.vitalcam.app.ui.components.GlassCard
import kotlin.math.roundToInt

@Composable
fun InsightsScreen(historyRepository: HistoryRepository) {
    val entriesState = remember(historyRepository) {
        historyRepository.observeEntries()
    }.collectAsStateWithLifecycle<List<PhotoEntryEntity>?>(initialValue = null)
    val entries = entriesState.value

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.insights_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = stringResource(R.string.insights_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            )
        }

        when {
            entries == null -> BoxCenteredLoading()
            entries.isEmpty() -> GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.insights_empty),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            else -> {
                entries.firstOrNull()?.let { latest ->
                    LatestReadingCard(entry = latest)
                }
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    VitalsTrendChart(entries = entries)
                }
            }
        }
    }
}

@Composable
private fun BoxCenteredLoading() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator()
    }
}

@Composable
private fun LatestReadingCard(entry: PhotoEntryEntity) {
    val savedPhoto = remember(entry) { entry.toSavedPhoto() }
    val labels = remember(savedPhoto) {
        PhotoBadgeFormatter.format(savedPhoto.reading, savedPhoto.capturedAtMillis)
    }
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.insights_latest_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = labels.compactVitals ?: stringResource(R.string.gallery_no_vitals),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = labels.timestamp,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
            )
        }
    }
}

@Composable
private fun VitalsTrendChart(entries: List<PhotoEntryEntity>) {
    val pulseColor = MaterialTheme.colorScheme.primary
    val breathingColor = MaterialTheme.colorScheme.tertiary
    val dividerColor = MaterialTheme.colorScheme.outlineVariant

    val chronological = entries.take(TREND_ENTRY_LIMIT).reversed()
    val pulseSeries = chronological.mapNotNull { it.pulseRateBpm?.toFloat() }
    val breathingSeries = chronological.mapNotNull { it.breathingRateBpm?.toFloat() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.trends_title), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.pulse_label), color = pulseColor, style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.breathing_label), color = breathingColor, style = MaterialTheme.typography.bodySmall)
        }
        if (entries.isNotEmpty()) {
            // Average the same entries the chart draws, not the full history.
            val recentEntries = entries.take(TREND_ENTRY_LIMIT)
            val pulseValues = recentEntries.mapNotNull { it.pulseRateBpm }
            val breathingValues = recentEntries.mapNotNull { it.breathingRateBpm }
            val averagePulse = pulseValues.takeIf { it.isNotEmpty() }?.average()?.roundToInt()?.toString() ?: "—"
            val averageBreathing = breathingValues.takeIf { it.isNotEmpty() }?.average()?.roundToInt()?.toString() ?: "—"
            Text(
                text = stringResource(R.string.trend_averages, averagePulse, averageBreathing),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (entries.size < 2) {
            Text(stringResource(R.string.trend_needs_more_entries), style = MaterialTheme.typography.bodySmall)
        } else {
            val pulseValues = pulseSeries.joinToString(", ") { it.roundToInt().toString() }
            val breathingValues = breathingSeries.joinToString(", ") { it.roundToInt().toString() }
            val chartDescription = stringResource(
                R.string.trend_chart_description,
                pulseValues,
                breathingValues,
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .semantics { contentDescription = chartDescription },
            ) {
                val middle = size.height / 2f
                val horizontalPadding = 12.dp.toPx()
                val verticalPadding = 12.dp.toPx()
                drawLine(
                    color = dividerColor,
                    start = Offset(0f, middle),
                    end = Offset(size.width, middle),
                    strokeWidth = 1.dp.toPx(),
                )

                fun drawSeries(values: List<Float>, top: Float, bottom: Float, color: Color) {
                    if (values.size < 2) return
                    val minimum = values.minOrNull() ?: return
                    val maximum = values.maxOrNull() ?: return
                    val range = maximum - minimum
                    val path = Path()
                    val points = values.mapIndexed { index, value ->
                        val x = horizontalPadding +
                            (size.width - horizontalPadding * 2) * index / (values.size - 1)
                        val chartTop = top + verticalPadding
                        val chartBottom = bottom - verticalPadding
                        val y = if (range <= 0f) {
                            (top + bottom) / 2f
                        } else {
                            chartBottom - ((value - minimum) / range) * (chartBottom - chartTop)
                        }
                        Offset(x, y)
                    }
                    points.forEachIndexed { index, point ->
                        if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                    }
                    drawPath(
                        path = path,
                        color = color,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    points.forEach { point ->
                        drawCircle(color = color, radius = 3.5.dp.toPx(), center = point)
                    }
                }

                drawSeries(pulseSeries, 0f, middle, pulseColor)
                drawSeries(breathingSeries, middle, size.height, breathingColor)
            }
        }
    }
}

private const val TREND_ENTRY_LIMIT = 12
