package com.vitalcam.app.feature.gallery

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.vitalcam.app.R
import com.vitalcam.app.data.history.HistoryRepository
import com.vitalcam.app.data.local.PhotoEntryEntity
import com.vitalcam.app.data.local.toSavedPhoto
import com.vitalcam.app.data.photo.PhotoBadgeFormatter
import com.vitalcam.app.ui.components.GlassCard
import kotlin.math.roundToInt

@Composable
fun GalleryScreen(
    historyRepository: HistoryRepository,
    onBack: () -> Unit,
    onEntryClick: (Long) -> Unit,
) {
    // Null means Room has not emitted the first list yet, so the empty state does not flash.
    val entriesState = remember(historyRepository) {
        historyRepository.observeEntries()
    }.collectAsStateWithLifecycle<List<PhotoEntryEntity>?>(initialValue = null)
    val entries = entriesState.value

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BackIconButton(onClick = onBack)
            Text(
                text = stringResource(R.string.gallery_title),
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        if (entries == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                GlassCard {
                    Text(
                        text = stringResource(R.string.gallery_empty),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        VitalsTrendChart(entries = entries.take(TREND_ENTRY_LIMIT))
                    }
                }
                items(entries, key = PhotoEntryEntity::id) { entry ->
                    val savedPhoto = entry.toSavedPhoto()
                    val labels = PhotoBadgeFormatter.format(savedPhoto.reading, savedPhoto.capturedAtMillis)
                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onEntryClick(entry.id) }
                            .semantics(mergeDescendants = true) {},
                        contentPadding = 0.dp,
                    ) {
                        Column {
                            AsyncImage(
                                model = savedPhoto.uri,
                                contentDescription = stringResource(R.string.gallery_photo_description),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(164.dp),
                            )
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = labels.compactVitals ?: "${labels.pulse} · ${labels.breathing}",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = labels.timestamp,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BackIconButton(onClick: () -> Unit) {
    val description = stringResource(R.string.back_button_description)
    val tint = MaterialTheme.colorScheme.onSurface
    Surface(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(20.dp)) {
                val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val arrow = Path().apply {
                    moveTo(size.width * 0.62f, size.height * 0.2f)
                    lineTo(size.width * 0.3f, size.height * 0.5f)
                    lineTo(size.width * 0.62f, size.height * 0.8f)
                }
                drawPath(arrow, color = tint, style = stroke)
            }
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
                    .height(140.dp)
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
                    val range = (maximum - minimum).coerceAtLeast(1f)
                    val path = Path()
                    val points = values.mapIndexed { index, value ->
                        val x = horizontalPadding +
                            (size.width - horizontalPadding * 2) * index / (values.size - 1)
                        val chartTop = top + verticalPadding
                        val chartBottom = bottom - verticalPadding
                        val y = chartBottom - ((value - minimum) / range) * (chartBottom - chartTop)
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
