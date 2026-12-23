package com.vitalcam.app.navigation

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.vitalcam.app.R
import com.vitalcam.app.data.history.HistoryRepository
import com.vitalcam.app.data.insight.InsightRepository
import com.vitalcam.app.data.local.VitalCamDatabase
import com.vitalcam.app.data.photo.PhotoRepository
import com.vitalcam.app.data.photo.SavedPhoto
import com.vitalcam.app.data.vitals.VitalsReading
import com.vitalcam.app.feature.camera.CameraScreen
import com.vitalcam.app.feature.detail.DetailScreen
import com.vitalcam.app.feature.gallery.GalleryScreen
import com.vitalcam.app.feature.placeholder.PlaceholderScreen
import com.vitalcam.app.feature.result.ResultScreen
import com.vitalcam.app.ui.theme.vitalCamGlassGradientColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private object Routes {
    const val CAMERA = "camera"
    const val RESULT = "result"
    const val GALLERY = "gallery"
    const val DETAIL = "detail"
    const val DETAIL_WITH_ID = "detail/{entryId}"
}

private sealed interface EntryLoadState {
    data object Loading : EntryLoadState
    data class Loaded(val photo: SavedPhoto?) : EntryLoadState
}

private object SavedPhotoKeys {
    const val URI = "saved_photo_uri"
    const val PULSE = "saved_photo_pulse"
    const val BREATHING = "saved_photo_breathing"
    const val READING_AT = "saved_photo_reading_at"
    const val CAPTURED_AT = "saved_photo_captured_at"
    const val HISTORY_SAVED = "saved_photo_history_saved"
    const val ENTRY_ID = "saved_photo_entry_id"
}

@Composable
fun AppNavHost(navController: NavHostController = rememberNavController()) {
    val context = LocalContext.current
    val photoRepository = remember(context) { PhotoRepository(context.applicationContext) }
    val historyRepository = remember(context) {
        HistoryRepository(VitalCamDatabase.getInstance(context).photoEntryDao())
    }
    val insightRepository = remember { InsightRepository() }
    val appScope = rememberCoroutineScope()
    // entryId -> insight generation in flight; drives the "generating" state on the result screen.
    val pendingInsights = remember { mutableStateMapOf<Long, Boolean>() }
    NavHost(
        navController = navController,
        startDestination = Routes.CAMERA,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .background(
                Brush.verticalGradient(vitalCamGlassGradientColors()),
            ),
    ) {
        composable(Routes.CAMERA) {
            CameraScreen(
                onOpenGallery = { navController.navigate(Routes.GALLERY) },
                onPhotoSaved = { photo ->
                    val entryId = runCatching { historyRepository.save(photo) }.getOrNull()
                    navController.currentBackStackEntry?.savedStateHandle?.apply {
                        set(SavedPhotoKeys.URI, photo.uri.toString())
                        set(SavedPhotoKeys.PULSE, photo.reading.pulseRateBpm)
                        set(SavedPhotoKeys.BREATHING, photo.reading.breathingRateBpm)
                        set(SavedPhotoKeys.READING_AT, photo.reading.observedAtMillis)
                        set(SavedPhotoKeys.CAPTURED_AT, photo.capturedAtMillis)
                        set(SavedPhotoKeys.HISTORY_SAVED, entryId != null)
                        set(SavedPhotoKeys.ENTRY_ID, entryId)
                    }
                    navController.navigate(Routes.RESULT)
                    if (entryId != null && insightRepository.isEnabled) {
                        pendingInsights[entryId] = true
                        appScope.launch {
                            try {
                                val insight = insightRepository.generateInsight(
                                    photo.reading,
                                    historyRepository.recentEntries(INSIGHT_CONTEXT_ENTRIES),
                                )
                                if (insight != null) {
                                    historyRepository.updateInsight(entryId, insight)
                                }
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                // Insights are best-effort; the entry simply keeps no insight.
                            } finally {
                                pendingInsights.remove(entryId)
                            }
                        }
                    }
                },
            )
        }
        composable(Routes.RESULT) { backStackEntry ->
            val savedPhoto = remember(backStackEntry) {
                navController.previousBackStackEntry?.savedStateHandle?.toSavedPhoto()
            }
            val historyWarning = remember(backStackEntry) {
                navController.previousBackStackEntry?.savedStateHandle?.get<Boolean>(SavedPhotoKeys.HISTORY_SAVED) == false
            }
            val entryId = remember(backStackEntry) {
                navController.previousBackStackEntry?.savedStateHandle?.get<Long>(SavedPhotoKeys.ENTRY_ID)
            }
            var insight by remember(entryId) { mutableStateOf<String?>(null) }
            LaunchedEffect(entryId) {
                if (entryId != null) {
                    historyRepository.observePhoto(entryId).collect { photo ->
                        insight = photo?.insight
                    }
                }
            }
            val insightPending = entryId != null && pendingInsights[entryId] == true
            if (savedPhoto == null) {
                PlaceholderScreen(title = stringResource(R.string.result_missing))
            } else {
                val context = LocalContext.current
                ResultScreen(
                    photo = savedPhoto,
                    historyWarning = historyWarning,
                    insight = insight,
                    insightPending = insightPending,
                    onShare = { shareSavedPhoto(context, savedPhoto) },
                    onRetake = {
                        navController.navigate(Routes.CAMERA) {
                            popUpTo(Routes.CAMERA) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                    onOpenGallery = { navController.navigate(Routes.GALLERY) },
                )
            }
        }
        composable(Routes.GALLERY) {
            GalleryScreen(
                historyRepository = historyRepository,
                onEntryClick = { entryId -> navController.navigate("${Routes.DETAIL}/$entryId") },
            )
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
}

private const val INSIGHT_CONTEXT_ENTRIES = 5

private fun shareSavedPhoto(context: Context, photo: SavedPhoto) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, photo.uri)
        clipData = ClipData.newUri(context.contentResolver, "VitalCam photo", photo.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(sendIntent, context.getString(R.string.share_chooser_title)),
    )
}

private fun SavedStateHandle.toSavedPhoto(): SavedPhoto? {
    val uri = get<String>(SavedPhotoKeys.URI) ?: return null
    val pulseRate = get<Double>(SavedPhotoKeys.PULSE) ?: return null
    val breathingRate = get<Double>(SavedPhotoKeys.BREATHING) ?: return null
    val capturedAtMillis = get<Long>(SavedPhotoKeys.CAPTURED_AT) ?: return null
    val readingAtMillis = get<Long>(SavedPhotoKeys.READING_AT) ?: capturedAtMillis
    return SavedPhoto(
        uri = Uri.parse(uri),
        reading = VitalsReading(
            pulseRateBpm = pulseRate,
            breathingRateBpm = breathingRate,
            observedAtMillis = readingAtMillis,
        ),
        capturedAtMillis = capturedAtMillis,
    )
}