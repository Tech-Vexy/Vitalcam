package com.vitalcam.app.navigation

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.vitalcam.app.R
import com.vitalcam.app.data.history.HistoryRepository
import com.vitalcam.app.data.local.VitalCamDatabase
import com.vitalcam.app.data.photo.PhotoRepository
import com.vitalcam.app.data.photo.SavedPhoto
import com.vitalcam.app.feature.camera.CameraScreen
import com.vitalcam.app.feature.detail.DetailScreen
import com.vitalcam.app.feature.gallery.GalleryScreen
import com.vitalcam.app.feature.insights.InsightsScreen
import com.vitalcam.app.feature.placeholder.PlaceholderScreen
import com.vitalcam.app.feature.settings.SettingsScreen
import com.vitalcam.app.ui.theme.vitalCamGlassGradientColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.map

private object Routes {
    const val SCAN = "scan"
    const val INSIGHTS = "insights"
    const val DIARY = "diary"
    const val SETTINGS = "settings"
    const val DETAIL = "detail"
    const val DETAIL_WITH_ID = "detail/{entryId}"
}

private val TOP_LEVEL_ROUTES = setOf(Routes.SCAN, Routes.INSIGHTS, Routes.DIARY, Routes.SETTINGS)

private enum class AppNavIcon {
    SCAN,
    INSIGHTS,
    DIARY,
    SETTINGS,
}

private data class AppTab(
    val route: String,
    val labelRes: Int,
    val icon: AppNavIcon,
)

private val APP_TABS = listOf(
    AppTab(Routes.SCAN, R.string.nav_scan, AppNavIcon.SCAN),
    AppTab(Routes.INSIGHTS, R.string.nav_insights, AppNavIcon.INSIGHTS),
    AppTab(Routes.DIARY, R.string.nav_diary, AppNavIcon.DIARY),
    AppTab(Routes.SETTINGS, R.string.nav_settings, AppNavIcon.SETTINGS),
)

private sealed interface EntryLoadState {
    data object Loading : EntryLoadState
    data class Loaded(val photo: SavedPhoto?) : EntryLoadState
}

@Composable
fun AppNavHost(navController: NavHostController = rememberNavController()) {
    val context = LocalContext.current
    val photoRepository = remember(context) { PhotoRepository(context.applicationContext) }
    val historyRepository = remember(context) {
        HistoryRepository(VitalCamDatabase.getInstance(context).photoEntryDao())
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute != null && currentRoute in TOP_LEVEL_ROUTES

    fun navigateToTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(vitalCamGlassGradientColors())),
    ) {
        NavHost(
            navController = navController,
            startDestination = Routes.SCAN,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            composable(Routes.SCAN) {
                CameraScreen(
                    historyRepository = historyRepository,
                    onOpenGallery = { navigateToTopLevel(Routes.DIARY) },
                    onPhotoSaved = { photo ->
                        try {
                            historyRepository.save(photo)
                            true
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            false
                        }
                    },
                )
            }
            composable(Routes.INSIGHTS) {
                InsightsScreen(historyRepository = historyRepository)
            }
            composable(Routes.DIARY) {
                GalleryScreen(
                    historyRepository = historyRepository,
                    onEntryClick = { entryId -> navController.navigate("${Routes.DETAIL}/$entryId") },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen()
            }
            composable(
                route = Routes.DETAIL_WITH_ID,
                arguments = listOf(navArgument("entryId") { type = NavType.LongType }),
            ) { entry ->
                val entryId = entry.arguments?.getLong("entryId") ?: -1L
                val entryFlow = remember(historyRepository, entryId) {
                    historyRepository.observePhoto(entryId).map { EntryLoadState.Loaded(it) }
                }
                val entryState = entryFlow.collectAsStateWithLifecycle<EntryLoadState>(
                    initialValue = EntryLoadState.Loading,
                )
                when (val loadState = entryState.value) {
                    EntryLoadState.Loading -> {
                        PlaceholderScreen(title = stringResource(R.string.loading_entry))
                    }
                    is EntryLoadState.Loaded -> {
                        val photo = loadState.photo
                        if (photo == null) {
                            PlaceholderScreen(title = stringResource(R.string.entry_not_found))
                        } else {
                            DetailScreen(
                                photo = photo,
                                onBack = { navController.popBackStack() },
                                onShare = { shareSavedPhoto(context, photo) },
                                onDelete = {
                                    photoRepository.delete(photo.uri)
                                    historyRepository.delete(entryId)
                                    navController.popBackStack()
                                },
                            )
                        }
                    }
                }
            }
        }
        if (showBottomBar) {
            AppBottomBar(
                selectedRoute = currentRoute,
                onSelect = { route -> navigateToTopLevel(route) },
            )
        }
    }
}

@Composable
private fun AppBottomBar(
    selectedRoute: String?,
    onSelect: (String) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(64.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            APP_TABS.forEach { tab ->
                val selected = tab.route == selectedRoute
                val label = stringResource(tab.labelRes)
                val tint = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f)
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (selected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            } else {
                                Color.Transparent
                            },
                        )
                        .clickable { onSelect(tab.route) }
                        .semantics { contentDescription = label }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    AppNavIcon(tab.icon, tint = tint)
                    Text(
                        text = label,
                        color = tint,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun AppNavIcon(kind: AppNavIcon, tint: Color) {
    Canvas(modifier = Modifier.size(24.dp)) {
        val strokeWidth = 1.7.dp.toPx()
        when (kind) {
            AppNavIcon.SCAN -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(size.width * 0.20f, size.height * 0.30f),
                    size = Size(size.width * 0.60f, size.height * 0.46f),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                )
                drawCircle(
                    color = tint,
                    radius = size.width * 0.115f,
                    center = Offset(size.width * 0.50f, size.height * 0.53f),
                    style = Stroke(width = strokeWidth),
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(size.width * 0.42f, size.height * 0.21f),
                    size = Size(size.width * 0.16f, size.height * 0.08f),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }
            AppNavIcon.INSIGHTS -> {
                drawLine(
                    color = tint,
                    start = Offset(size.width * 0.16f, size.height * 0.82f),
                    end = Offset(size.width * 0.86f, size.height * 0.82f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(size.width * 0.16f, size.height * 0.82f),
                    end = Offset(size.width * 0.16f, size.height * 0.18f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
                val trend = Path().apply {
                    moveTo(size.width * 0.24f, size.height * 0.70f)
                    lineTo(size.width * 0.40f, size.height * 0.44f)
                    lineTo(size.width * 0.56f, size.height * 0.58f)
                    lineTo(size.width * 0.80f, size.height * 0.26f)
                }
                drawPath(
                    path = trend,
                    color = tint,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
            AppNavIcon.DIARY -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(size.width * 0.18f, size.height * 0.24f),
                    size = Size(size.width * 0.64f, size.height * 0.52f),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                )
                drawCircle(
                    color = tint,
                    radius = size.width * 0.07f,
                    center = Offset(size.width * 0.33f, size.height * 0.39f),
                )
                val scene = Path().apply {
                    moveTo(size.width * 0.21f, size.height * 0.68f)
                    lineTo(size.width * 0.43f, size.height * 0.45f)
                    lineTo(size.width * 0.53f, size.height * 0.58f)
                    lineTo(size.width * 0.65f, size.height * 0.42f)
                    lineTo(size.width * 0.81f, size.height * 0.68f)
                    close()
                }
                drawPath(path = scene, color = tint)
            }
            AppNavIcon.SETTINGS -> {
                listOf(0.32f, 0.50f, 0.68f).forEachIndexed { index, yFraction ->
                    val y = size.height * yFraction
                    drawLine(
                        color = tint,
                        start = Offset(size.width * 0.20f, y),
                        end = Offset(size.width * 0.80f, y),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round,
                    )
                    val knobX = when (index) {
                        0 -> size.width * 0.64f
                        1 -> size.width * 0.38f
                        else -> size.width * 0.56f
                    }
                    drawCircle(
                        color = tint,
                        radius = size.width * 0.075f,
                        center = Offset(knobX, y),
                    )
                }
            }
        }
    }
}

private fun shareSavedPhoto(context: Context, photo: SavedPhoto) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, photo.uri)
        clipData = ClipData.newUri(context.contentResolver, "VitalsCam photo", photo.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(sendIntent, context.getString(R.string.share_chooser_title)),
    )
}
