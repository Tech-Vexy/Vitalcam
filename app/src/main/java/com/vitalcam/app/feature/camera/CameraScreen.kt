package com.vitalcam.app.feature.camera

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.vitalcam.app.R
import com.vitalcam.app.data.history.HistoryRepository
import com.vitalcam.app.data.photo.PhotoBadgeFormatter
import com.vitalcam.app.data.photo.PhotoRepository
import com.vitalcam.app.data.photo.SavedPhoto
import com.vitalcam.app.data.vitals.VitalsReading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

private val VitalTeal = Color(0xFF75D8CF)
private val VitalAmber = Color(0xFFFFC15E)
private val GlassDark = Color.Black.copy(alpha = 0.42f)
private val GlassBorder = Color.White.copy(alpha = 0.18f)

@Composable
fun CameraScreen(
    historyRepository: HistoryRepository,
    onOpenGallery: () -> Unit,
    /** Returns false when the photo is saved but could not be added to history. */
    onPhotoSaved: suspend (SavedPhoto) -> Boolean,
    cameraViewModel: CameraViewModel = viewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val photoRepository = remember(context) { PhotoRepository(context.applicationContext) }
    val uiState by cameraViewModel.uiState.collectAsStateWithLifecycle()
    val latestPhotoUri by remember(historyRepository) {
        historyRepository.observeEntries().map { it.firstOrNull()?.photoUri }
    }.collectAsStateWithLifecycle(initialValue = null)
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    var cameraPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    var canRequestPermissionAgain by remember { mutableStateOf(false) }
    var autoRequested by rememberSaveable { mutableStateOf(false) }
    var captureInProgress by remember { mutableStateOf(false) }
    var savingPhoto by remember { mutableStateOf(false) }
    var saveErrorMessage by remember { mutableStateOf<String?>(null) }
    var historyWarning by remember { mutableStateOf(false) }
    var focusTapOffset by remember { mutableStateOf<Offset?>(null) }
    var focusTapNonce by remember { mutableStateOf(0) }
    var displayedCapturedInfo by remember { mutableStateOf<CapturedVitalsInfo?>(null) }
    val flashAlpha = remember { Animatable(0f) }
    val thumbnailScale = remember { Animatable(1f) }
    val zoomController = remember(context) { CameraZoomController(context) }
    val zoomUiState by zoomController.uiState.collectAsStateWithLifecycle()
    val faceDetector = remember {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .build(),
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraPermissionGranted = granted
        permissionDenied = !granted
        canRequestPermissionAgain = !granted && (context as? Activity)
            ?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA) } == true
    }

    LaunchedEffect(Unit) {
        if (!autoRequested && !cameraPermissionGranted) {
            autoRequested = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }
    LaunchedEffect(cameraPermissionGranted) {
        if (cameraPermissionGranted) cameraViewModel.onCameraReady(true)
    }
    LaunchedEffect(previewView) {
        cameraViewModel.onPreviewSurfaceProvider(previewView?.surfaceProvider)
    }

    // Keep ImageCapture flash mode in sync without rebinding the camera.
    LaunchedEffect(imageCapture, uiState.flashMode) {
        imageCapture?.flashMode = when (uiState.flashMode) {
            CameraFlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
            CameraFlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
            CameraFlashMode.ON -> ImageCapture.FLASH_MODE_ON
        }
    }

    // Brief auto-hiding focus ring after tapping the viewfinder.
    LaunchedEffect(focusTapNonce) {
        if (focusTapOffset != null) {
            delay(900)
            focusTapOffset = null
        }
    }

    // Keep the last captured vitals visible during the exit fade, and auto-hide
    // the post-capture vitals info panel so the viewfinder returns to clean mode.
    LaunchedEffect(uiState.lastCapturedInfo) {
        val info = uiState.lastCapturedInfo ?: return@LaunchedEffect
        displayedCapturedInfo = info
        delay(CAPTURED_INFO_DISPLAY_MILLIS)
        cameraViewModel.dismissCapturedInfo()
    }

    fun triggerShutterFlash() {
        scope.launch {
            flashAlpha.snapTo(0.65f)
            flashAlpha.animateTo(0f, animationSpec = tween(durationMillis = 180))
        }
    }

    fun pulseThumbnail() {
        scope.launch {
            thumbnailScale.snapTo(1.18f)
            thumbnailScale.animateTo(1f, animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing))
        }
    }

    fun savePhoto() {
        if (savingPhoto) return
        val bitmap = uiState.capturedPhoto ?: run {
            saveErrorMessage = context.getString(R.string.missing_photo_for_save)
            cameraViewModel.onSaveFailed()
            return
        }
        val capturedAtMillis = uiState.capturedAtMillis ?: System.currentTimeMillis()
        val reading = uiState.captureReading
            ?: uiState.reading
            ?: VitalsReading(observedAtMillis = capturedAtMillis)
        savingPhoto = true
        scope.launch {
            try {
                val savedPhoto = photoRepository.save(bitmap, reading, capturedAtMillis)
                cameraViewModel.onPhotoSaved(savedPhoto)
                if (!onPhotoSaved(savedPhoto)) historyWarning = true
                pulseThumbnail()
            } catch (error: Exception) {
                saveErrorMessage = error.message ?: context.getString(R.string.photo_save_failed)
                cameraViewModel.onSaveFailed()
            } finally {
                savingPhoto = false
            }
        }
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            savePhoto()
        } else {
            saveErrorMessage = context.getString(R.string.legacy_storage_permission_denied)
            cameraViewModel.onSaveFailed()
        }
    }

    fun requestSavePhoto() {
        if (photoRepository.hasRequiredStoragePermission()) {
            savePhoto()
        } else {
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    LaunchedEffect(uiState.phase) {
        if (uiState.phase == CameraPhase.CAPTURED) requestSavePhoto()
    }

    DisposableEffect(faceDetector) {
        onDispose { faceDetector.close() }
    }

    val cameraActive = cameraPermissionGranted && uiState.phase != CameraPhase.ERROR
    val lensFacing = if (uiState.isFrontCamera) {
        CameraSelector.LENS_FACING_FRONT
    } else {
        CameraSelector.LENS_FACING_BACK
    }

    // Switching lenses resets zoom to 1.0x and resumes auto-framing on the
    // newly bound camera session.
    LaunchedEffect(uiState.isFrontCamera) {
        zoomController.onCameraSwitched(uiState.isFrontCamera)
    }

    // Lightweight face detection on the composited preview (~7 FPS). Reading
    // PreviewView's bitmap avoids opening a second camera session, which would
    // conflict with the session SmartSpectra owns.
    LaunchedEffect(cameraActive) {
        while (isActive && cameraActive) {
            val view = previewView
            if (view != null) {
                val bitmap = withContext(Dispatchers.Default) {
                    runCatching { view.bitmap }.getOrNull()
                }
                if (bitmap != null) {
                    try {
                        val faces = withContext(Dispatchers.Default) {
                            Tasks.await(
                                faceDetector.process(InputImage.fromBitmap(bitmap, 0)),
                            )
                        }
                        zoomController.onFacesDetected(
                            faces.map { it.boundingBox },
                            bitmap.width,
                            bitmap.height,
                        )
                    } catch (_: Exception) {
                        // Detection is best-effort; the next frame retries.
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
            // tick() may block briefly while CameraX finishes initializing, so
            // keep it off the main thread.
            withContext(Dispatchers.Default) {
                zoomController.tick(uiState.isFrontCamera)
            }
            delay(FACE_SCAN_INTERVAL_MILLIS)
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA,
                    ) == PackageManager.PERMISSION_GRANTED
                    cameraPermissionGranted = granted
                    if (granted) {
                        permissionDenied = false
                        cameraViewModel.onCameraReady(true)
                    }
                }
                Lifecycle.Event.ON_PAUSE -> cameraViewModel.onHostStopped()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(lifecycleOwner, cameraActive, previewView, lensFacing, cameraViewModel, uiState.isDemoMode) {
        var provider: ProcessCameraProvider? = null
        var disposed = false
        if (cameraActive && previewView != null && uiState.isDemoMode) {
            val providerFuture = ProcessCameraProvider.getInstance(context)
            providerFuture.addListener({
                try {
                    if (disposed) return@addListener
                    val cameraProvider = providerFuture.get()
                    val selector = CameraSelector.Builder()
                        .requireLensFacing(lensFacing)
                        .build()
                    val resolvedSelector = if (cameraProvider.hasCamera(selector)) {
                        selector
                    } else if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    } else {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    }
                    val rotation = previewView?.display?.rotation ?: 0
                    val preview = Preview.Builder()
                        .setTargetRotation(rotation)
                        .build()
                    val capture = ImageCapture.Builder()
                        .setTargetRotation(rotation)
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .setFlashMode(
                            when (uiState.flashMode) {
                                CameraFlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
                                CameraFlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
                                CameraFlashMode.ON -> ImageCapture.FLASH_MODE_ON
                            },
                        )
                        .build()
                    val analysis = ImageAnalysis.Builder()
                        .setTargetRotation(rotation)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                        .setOutputImageRotationEnabled(true)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(cameraExecutor, cameraViewModel::onCameraFrame)
                    preview.setSurfaceProvider(previewView?.surfaceProvider)
                    cameraProvider.unbindAll()
                    val camera = cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        resolvedSelector,
                        preview,
                        capture,
                        analysis,
                    )
                    provider = cameraProvider
                    boundCamera = camera
                    hasFlashUnit = camera.cameraInfo.hasFlashUnit()
                    imageCapture = capture
                } catch (error: Exception) {
                    runCatching { providerFuture.get().unbindAll() }
                    cameraViewModel.onCameraError(
                        error.message ?: context.getString(R.string.camera_start_failed),
                    )
                }
            }, mainExecutor)
        }

        onDispose {
            disposed = true
            provider?.unbindAll()
            imageCapture = null
            boundCamera = null
            hasFlashUnit = false
        }
    }

    DisposableEffect(cameraExecutor) {
        onDispose { cameraExecutor.shutdown() }
    }

    LaunchedEffect(uiState.phase, imageCapture, uiState.isDemoMode) {
        if (uiState.phase != CameraPhase.CAPTURING) {
            captureInProgress = false
            return@LaunchedEffect
        }
        if (captureInProgress) return@LaunchedEffect

        if (!uiState.isDemoMode) {
            captureInProgress = true
            triggerShutterFlash()
            scope.launch {
                var bitmap: Bitmap? = null
                var attempts = 0
                while (bitmap == null && attempts < 20) {
                    // Prefer PreviewView's TextureView bitmap so SmartSpectra doesn't
                    // have to emit per-frame imageOutput Bitmaps during streaming.
                    bitmap = previewView?.bitmap ?: cameraViewModel.capturePreviewBitmap()
                    if (bitmap == null) {
                        delay(50)
                        attempts += 1
                    }
                }
                if (bitmap != null) {
                    cameraViewModel.onCaptureSucceeded(photo = bitmap)
                } else {
                    captureInProgress = false
                    cameraViewModel.onCaptureFailed(context.getString(R.string.capture_failed))
                }
            }
            return@LaunchedEffect
        }

        // CameraX may still be binding when the shutter is tapped; fail clearly
        // instead of leaving the CAPTURING state (and the shutter spinner) stuck.
        val capture = imageCapture
        if (capture == null) {
            captureInProgress = false
            cameraViewModel.onCaptureFailed(context.getString(R.string.capture_not_ready))
            return@LaunchedEffect
        }
        val mirrorHorizontally = uiState.isFrontCamera

        captureInProgress = true
        triggerShutterFlash()
        capture.takePicture(cameraExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val bitmap = try {
                    val rawBitmap = image.toBitmap()
                    val rotationDegrees = image.imageInfo.rotationDegrees
                    val transform = Matrix().apply {
                        if (rotationDegrees != 0) postRotate(rotationDegrees.toFloat())
                        if (mirrorHorizontally) postScale(-1f, 1f)
                    }
                    if (transform.isIdentity) {
                        rawBitmap
                    } else {
                        Bitmap.createBitmap(
                            rawBitmap,
                            0,
                            0,
                            rawBitmap.width,
                            rawBitmap.height,
                            transform,
                            true,
                        ).also { transformed ->
                            if (transformed !== rawBitmap) rawBitmap.recycle()
                        }
                    }
                } catch (_: Exception) {
                    null
                } finally {
                    image.close()
                }
                mainExecutor.execute {
                    if (bitmap == null) {
                        captureInProgress = false
                        cameraViewModel.onCaptureFailed(context.getString(R.string.capture_decode_failed))
                    } else {
                        cameraViewModel.onCaptureSucceeded(photo = bitmap)
                    }
                }
            }

            override fun onError(exception: ImageCaptureException) {
                mainExecutor.execute {
                    captureInProgress = false
                    cameraViewModel.onCaptureFailed(
                        exception.message ?: context.getString(R.string.capture_failed),
                    )
                }
            }
        })
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (cameraPermissionGranted) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(previewView, boundCamera) {
                        detectTapGestures(
                            onDoubleTap = { zoomController.onDoubleTap() },
                            onTap = { offset ->
                                val view = previewView ?: return@detectTapGestures
                                val camera = boundCamera ?: return@detectTapGestures
                                val point = view.meteringPointFactory.createPoint(offset.x, offset.y)
                                val action = FocusMeteringAction.Builder(
                                    point,
                                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
                                ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                                camera.cameraControl.startFocusAndMetering(action)
                                focusTapOffset = offset
                                focusTapNonce += 1
                            },
                        )
                    }
                    .pointerInput(previewView) {
                        detectTransformGestures { _, _, zoom, _ ->
                            zoomController.onPinch(zoom)
                        }
                    },
                factory = { viewContext ->
                    PreviewView(viewContext).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        previewView = this
                    }
                },
                onRelease = { releasedView ->
                    if (previewView === releasedView) {
                        cameraViewModel.onPreviewSurfaceProvider(null)
                    }
                },
            )

            // Face detection boxes, shown while auto-framing is locating a face.
            if (zoomUiState.faceBounds.isNotEmpty()) {
                FaceBoundsOverlay(
                    bounds = zoomUiState.faceBounds,
                    frameWidth = zoomUiState.frameWidth,
                    frameHeight = zoomUiState.frameHeight,
                )
            }

            // Focus ring feedback
            focusTapOffset?.let { offset ->
                val ringSize = 68.dp
                val halfRingPx = with(LocalDensity.current) { (ringSize / 2).roundToPx() }
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = offset.x.roundToInt() - halfRingPx,
                                y = offset.y.roundToInt() - halfRingPx,
                            )
                        }
                        .size(ringSize)
                        .border(1.5.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(14.dp)),
                )
            }
        } else {
            PermissionPrompt(
                permissionDenied = permissionDenied,
                canRequestAgain = !permissionDenied || canRequestPermissionAgain,
                onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onOpenSettings = {
                    val settingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                    context.startActivity(settingsIntent)
                },
            )
        }

        // Brief shutter flash animation — fades immediately instead of staying on while saving.
        if (flashAlpha.value > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = flashAlpha.value)),
            )
        }

        if (cameraPermissionGranted) {
            // Compact camera controls stay out of the viewfinder's right metadata rail.
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.Top,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AutoCapturePill(
                        enabled = uiState.autoCaptureEnabled,
                        onClick = cameraViewModel::toggleAutoCapture,
                    )
                    AutoFramePill(
                        enabled = zoomUiState.autoFrameEnabled,
                        onClick = {
                            zoomController.setAutoFrameEnabled(!zoomUiState.autoFrameEnabled)
                        },
                    )
                    if (hasFlashUnit) {
                        FlashModeButton(
                            flashMode = uiState.flashMode,
                            onClick = cameraViewModel::cycleFlashMode,
                        )
                    }
                }
            }

            // Subtle coaching hint when auto-framing cannot see a face.
            if (zoomUiState.framingHintVisible && zoomUiState.zoomSupported) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 64.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    shape = RoundedCornerShape(16.dp),
                    color = GlassDark,
                    border = BorderStroke(1.dp, GlassBorder),
                ) {
                    Text(
                        text = stringResource(R.string.framing_hint),
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }

            // Zoom indicator with a quick Auto chip while manual pinch zoom
            // has suspended auto-framing.
            if (zoomUiState.zoomSupported) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 92.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (zoomUiState.manualOverride && zoomUiState.autoFrameEnabled) {
                        AutoZoomChip(onClick = zoomController::resumeAutoFraming)
                    }
                    ZoomPill(zoomRatio = zoomUiState.zoomRatio)
                }
            }

            // Live side panel: shows the readings SmartSpectra produces in the
            // background, so progress is visible before any photo is taken.
            AnimatedVisibility(
                visible = uiState.lastCapturedInfo == null &&
                    uiState.vitalsStatus != VitalsStatus.IDLE,
                enter = fadeIn(animationSpec = tween(180)),
                exit = fadeOut(animationSpec = tween(180)),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp),
            ) {
                LiveVitalsPanel(
                    uiState = uiState,
                    onRetry = cameraViewModel::retryVitals,
                )
            }

            // After a capture the panel shows the values attached to the photo.
            AnimatedVisibility(
                visible = uiState.lastCapturedInfo != null,
                enter = fadeIn(animationSpec = tween(180)) +
                    slideInHorizontally(animationSpec = tween(220)) { it / 2 },
                exit = fadeOut(animationSpec = tween(260)) +
                    slideOutHorizontally(animationSpec = tween(260)) { it / 2 },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp),
            ) {
                (uiState.lastCapturedInfo ?: displayedCapturedInfo)?.let { info ->
                    CapturedVitalsInfoPanel(
                        info = info,
                        onDismiss = cameraViewModel::dismissCapturedInfo,
                    )
                }
            }

            // Bottom camera controls: thumbnail | shutter | flip camera.
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 28.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LastPhotoThumbnail(
                    photoUri = latestPhotoUri,
                    onClick = onOpenGallery,
                    modifier = Modifier
                        .size(50.dp)
                        .scale(thumbnailScale.value),
                )
                Spacer(modifier = Modifier.weight(1f))
                val canCapture = uiState.phase == CameraPhase.READY
                ShutterButton(
                    enabled = canCapture,
                    measuring = uiState.phase == CameraPhase.CAPTURING,
                    onClick = cameraViewModel::captureNow,
                    modifier = Modifier.size(76.dp),
                )
                Spacer(modifier = Modifier.weight(1f))
                SwitchCameraButton(
                    enabled = uiState.phase == CameraPhase.READY,
                    onClick = cameraViewModel::switchCamera,
                    modifier = Modifier.size(50.dp),
                )
            }
        }
    }

    if (uiState.phase == CameraPhase.ERROR) {
        AlertDialog(
            onDismissRequest = cameraViewModel::dismissError,
            title = { Text(stringResource(R.string.camera_error_title)) },
            text = { Text(uiState.errorMessage.orEmpty()) },
            confirmButton = {
                Button(onClick = cameraViewModel::dismissError) {
                    Text(stringResource(R.string.retry))
                }
            },
        )
    }

    uiState.captureErrorMessage?.let { message ->
        AlertDialog(
            onDismissRequest = cameraViewModel::dismissCaptureError,
            title = { Text(stringResource(R.string.capture_error_title)) },
            text = { Text(message) },
            confirmButton = {
                Button(onClick = cameraViewModel::dismissCaptureError) {
                    Text(stringResource(R.string.dismiss))
                }
            },
        )
    }

    if (historyWarning) {
        AlertDialog(
            onDismissRequest = { historyWarning = false },
            text = { Text(stringResource(R.string.history_save_warning)) },
            confirmButton = {
                Button(onClick = { historyWarning = false }) {
                    Text(stringResource(R.string.dismiss))
                }
            },
        )
    }

    if (saveErrorMessage != null) {
        AlertDialog(
            onDismissRequest = { saveErrorMessage = null },
            title = { Text(stringResource(R.string.photo_save_failed)) },
            text = { Text(saveErrorMessage.orEmpty()) },
            dismissButton = {
                if (!photoRepository.hasRequiredStoragePermission()) {
                    TextButton(
                        onClick = {
                            val settingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                            }
                            context.startActivity(settingsIntent)
                        },
                    ) {
                        Text(stringResource(R.string.open_app_settings))
                    }
                }
            },
            confirmButton = {
                Button(onClick = { saveErrorMessage = null }) {
                    Text(stringResource(R.string.dismiss))
                }
            },
        )
    }
}

@Composable
private fun PermissionPrompt(
    permissionDenied: Boolean,
    canRequestAgain: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text(
            text = if (permissionDenied) {
                stringResource(R.string.camera_permission_denied)
            } else {
                stringResource(R.string.camera_permission_required)
            },
            color = Color.White,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
        if (canRequestAgain) {
            Button(onClick = onRequestPermission) {
                Text(stringResource(R.string.grant_camera_permission))
            }
        }
        if (permissionDenied) {
            TextButton(onClick = onOpenSettings) {
                Text(stringResource(R.string.open_app_settings), color = VitalTeal)
            }
        }
    }
}

@Composable
private fun LiveVitalsPanel(
    uiState: CameraUiState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reading = uiState.captureReading ?: uiState.reading
    val pulse = reading?.pulseRateBpm?.roundToInt()?.toString() ?: "—"
    val breathing = reading?.breathingRateBpm?.roundToInt()?.toString() ?: "—"
    val expression = reading?.facialExpression?.takeIf { it.isNotBlank() } ?: "—"
    val expressionConfidence = reading?.facialExpressionConfidence?.roundToInt()?.takeIf { it > 0 }
    val expressionDisplay = if (expression != "—" && expressionConfidence != null) {
        "$expression $expressionConfidence%"
    } else {
        expression
    }
    val isError = uiState.vitalsStatus == VitalsStatus.ERROR
    val statusText = stringResource(
        when (uiState.vitalsStatus) {
            VitalsStatus.MEASURING -> R.string.vitals_status_measuring
            VitalsStatus.READY -> R.string.vitals_status_ready
            VitalsStatus.ERROR -> R.string.vitals_status_retry
            VitalsStatus.IDLE -> R.string.vitals_status_idle
        },
    )
    val hint = when {
        isError -> uiState.vitalsErrorMessage
            ?: stringResource(R.string.vitals_unavailable_tap_retry)
        !uiState.vitalsHint.isNullOrBlank() -> uiState.vitalsHint
        uiState.guidance == CameraGuidance.ADD_LIGHT -> stringResource(R.string.vitals_light_hint)
        uiState.guidance == CameraGuidance.HOLD_STILL -> stringResource(R.string.vitals_still_hint)
        else -> null
    }
    val statusColor = when (uiState.vitalsStatus) {
        VitalsStatus.READY -> VitalTeal
        VitalsStatus.MEASURING -> VitalTeal.copy(alpha = 0.75f)
        VitalsStatus.ERROR -> VitalAmber
        VitalsStatus.IDLE -> Color.White.copy(alpha = 0.45f)
    }

    Surface(
        modifier = modifier
            .width(148.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = isError, onClick = onRetry)
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(12.dp),
        color = GlassDark,
        border = BorderStroke(1.dp, GlassBorder),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(statusColor),
                    )
                    Text(
                        text = stringResource(R.string.vitals_panel_title),
                        color = Color.White.copy(alpha = 0.78f),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                        ),
                    )
                }
                if (uiState.isDemoMode) {
                    Text(
                        text = stringResource(R.string.vitals_demo_badge),
                        color = VitalAmber,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            VitalsMetricRow(
                label = stringResource(R.string.vitals_hr_label),
                value = if (pulse == "—") "—" else "$pulse bpm",
            )
            VitalsMetricRow(
                label = stringResource(R.string.vitals_rr_label),
                value = if (breathing == "—") "—" else "$breathing /min",
            )
            VitalsMetricRow(
                label = stringResource(R.string.vitals_expr_label),
                value = expressionDisplay,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 1.dp)
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.16f)),
            )
            Text(
                text = statusText,
                color = statusColor,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
            )
            hint?.let { hintText ->
                Text(
                    text = hintText,
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 9.sp,
                    lineHeight = 11.sp,
                )
            }
        }
    }
}

@Composable
private fun CapturedVitalsInfoPanel(
    info: CapturedVitalsInfo,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val labels = remember(info.reading, info.capturedAtMillis) {
        PhotoBadgeFormatter.format(info.reading, info.capturedAtMillis)
    }
    val pulse = info.reading.pulseRateBpm?.roundToInt()?.toString() ?: "—"
    val breathing = info.reading.breathingRateBpm?.roundToInt()?.toString() ?: "—"
    val expression = info.reading.facialExpression?.takeIf { it.isNotBlank() } ?: "—"
    val timeParts = remember(labels.timestamp) {
        labels.timestamp.split(" · ").map(String::trim).filter(String::isNotEmpty)
    }

    Surface(
        modifier = modifier
            .width(140.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onDismiss)
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(12.dp),
        color = GlassDark,
        border = BorderStroke(1.dp, GlassBorder),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(VitalTeal),
                    )
                    Text(
                        text = stringResource(R.string.vitals_panel_title),
                        color = Color.White.copy(alpha = 0.78f),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                        ),
                    )
                }
                if (info.isDemoMode) {
                    Text(
                        text = stringResource(R.string.vitals_demo_badge),
                        color = VitalAmber,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            VitalsMetricRow(
                label = stringResource(R.string.vitals_hr_label),
                value = if (pulse == "—") "—" else "$pulse bpm",
            )
            VitalsMetricRow(
                label = stringResource(R.string.vitals_rr_label),
                value = if (breathing == "—") "—" else "$breathing /min",
            )
            VitalsMetricRow(
                label = stringResource(R.string.vitals_expr_label),
                value = expression,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 1.dp)
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.16f)),
            )
            timeParts.forEach { part ->
                Text(
                    text = part,
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 9.5.sp,
                    lineHeight = 11.sp,
                )
            }
        }
    }
}

private const val CAPTURED_INFO_DISPLAY_MILLIS = 4_500L
private const val FACE_SCAN_INTERVAL_MILLIS = 140L

@Composable
private fun VitalsMetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.62f),
            style = MaterialTheme.typography.labelSmall,
        )
        Text(
            text = value,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        )
    }
}

@Composable
private fun AutoCapturePill(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val description = stringResource(R.string.auto_capture_description)
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        shape = RoundedCornerShape(18.dp),
        color = if (enabled) VitalTeal.copy(alpha = 0.28f) else GlassDark,
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) VitalTeal.copy(alpha = 0.85f) else GlassBorder,
        ),
    ) {
        Text(
            text = stringResource(R.string.auto_capture_label),
            color = if (enabled) VitalTeal else Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (enabled) FontWeight.Bold else FontWeight.Medium,
            ),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun FaceBoundsOverlay(
    bounds: List<NormalizedFaceBounds>,
    frameWidth: Int,
    frameHeight: Int,
) {
    if (frameWidth <= 0 || frameHeight <= 0) return
    Canvas(modifier = Modifier.fillMaxSize()) {
        // The detection boxes are normalized to the analyzed bitmap. Map them
        // through the same cover-and-crop transform PreviewView uses for
        // FILL_CENTER so the outline lands on the displayed face.
        val bitmapWidth = frameWidth.toFloat()
        val bitmapHeight = frameHeight.toFloat()
        val scale = max(size.width / bitmapWidth, size.height / bitmapHeight)
        val drawnWidth = bitmapWidth * scale
        val drawnHeight = bitmapHeight * scale
        val offsetX = (size.width - drawnWidth) / 2f
        val offsetY = (size.height - drawnHeight) / 2f
        val stroke = Stroke(width = 3.dp.toPx())
        val cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
        for (bound in bounds) {
            drawRoundRect(
                color = VitalTeal,
                topLeft = Offset(
                    offsetX + bound.left * drawnWidth,
                    offsetY + bound.top * drawnHeight,
                ),
                size = Size(
                    (bound.right - bound.left) * drawnWidth,
                    (bound.bottom - bound.top) * drawnHeight,
                ),
                cornerRadius = cornerRadius,
                style = stroke,
            )
        }
    }
}

@Composable
private fun AutoFramePill(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val description = stringResource(
        if (enabled) R.string.auto_frame_description else R.string.auto_frame_off_description,
    )
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        shape = RoundedCornerShape(18.dp),
        color = if (enabled) VitalTeal.copy(alpha = 0.28f) else GlassDark,
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) VitalTeal.copy(alpha = 0.85f) else GlassBorder,
        ),
    ) {
        Text(
            text = stringResource(R.string.auto_frame_label),
            color = if (enabled) VitalTeal else Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (enabled) FontWeight.Bold else FontWeight.Medium,
            ),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun AutoZoomChip(onClick: () -> Unit) {
    val description = stringResource(R.string.auto_zoom_resume_description)
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        shape = RoundedCornerShape(18.dp),
        color = VitalTeal.copy(alpha = 0.28f),
        border = BorderStroke(1.dp, VitalTeal.copy(alpha = 0.85f)),
    ) {
        Text(
            text = stringResource(R.string.auto_zoom_resume_label),
            color = VitalTeal,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun ZoomPill(zoomRatio: Float) {
    val description = stringResource(R.string.zoom_level_description, zoomRatio)
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .semantics { contentDescription = description },
        shape = RoundedCornerShape(18.dp),
        color = GlassDark,
        border = BorderStroke(1.dp, GlassBorder),
    ) {
        Text(
            text = "${String.format(Locale.US, "%.1f", zoomRatio)}×",
            color = Color.White.copy(alpha = 0.9f),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun FlashModeButton(
    flashMode: CameraFlashMode,
    onClick: () -> Unit,
) {
    val description = when (flashMode) {
        CameraFlashMode.OFF -> stringResource(R.string.flash_off_description)
        CameraFlashMode.AUTO -> stringResource(R.string.flash_auto_description)
        CameraFlashMode.ON -> stringResource(R.string.flash_on_description)
    }
    val tint = if (flashMode == CameraFlashMode.OFF) Color.White.copy(alpha = 0.78f) else VitalAmber
    Surface(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        shape = CircleShape,
        color = GlassDark,
        border = BorderStroke(1.dp, GlassBorder),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(18.dp)) {
                val bolt = Path().apply {
                    moveTo(size.width * 0.58f, size.height * 0.08f)
                    lineTo(size.width * 0.22f, size.height * 0.55f)
                    lineTo(size.width * 0.48f, size.height * 0.55f)
                    lineTo(size.width * 0.40f, size.height * 0.92f)
                    lineTo(size.width * 0.78f, size.height * 0.42f)
                    lineTo(size.width * 0.52f, size.height * 0.42f)
                    close()
                }
                drawPath(
                    path = bolt,
                    color = tint,
                    style = if (flashMode == CameraFlashMode.OFF) {
                        Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round)
                    } else {
                        androidx.compose.ui.graphics.drawscope.Fill
                    },
                )
                if (flashMode == CameraFlashMode.OFF) {
                    drawLine(
                        color = tint,
                        start = Offset(size.width * 0.14f, size.height * 0.14f),
                        end = Offset(size.width * 0.86f, size.height * 0.86f),
                        strokeWidth = 1.6.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
            if (flashMode == CameraFlashMode.AUTO) {
                Text(
                    text = "A",
                    color = tint,
                    fontSize = 7.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 5.dp, bottom = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun SwitchCameraButton(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.switch_camera_description)
    Surface(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = description },
        shape = CircleShape,
        color = GlassDark,
        border = BorderStroke(1.dp, GlassBorder),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(22.dp)) {
                val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val inset = size.width * 0.16f
                val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                drawArc(
                    color = Color.White,
                    startAngle = 210f,
                    sweepAngle = 120f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = stroke,
                )
                drawArc(
                    color = Color.White,
                    startAngle = 30f,
                    sweepAngle = 120f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = stroke,
                )
                // Arrowheads
                val topArrow = Path().apply {
                    moveTo(size.width * 0.72f, size.height * 0.18f)
                    lineTo(size.width * 0.84f, size.height * 0.34f)
                    lineTo(size.width * 0.64f, size.height * 0.36f)
                }
                val bottomArrow = Path().apply {
                    moveTo(size.width * 0.28f, size.height * 0.82f)
                    lineTo(size.width * 0.16f, size.height * 0.66f)
                    lineTo(size.width * 0.36f, size.height * 0.64f)
                }
                drawPath(topArrow, color = Color.White, style = stroke)
                drawPath(bottomArrow, color = Color.White, style = stroke)
            }
        }
    }
}

@Composable
private fun LastPhotoThumbnail(
    photoUri: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .border(1.5.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .background(GlassDark),
        contentAlignment = Alignment.Center,
    ) {
        if (photoUri != null) {
            AsyncImage(
                model = Uri.parse(photoUri),
                contentDescription = stringResource(R.string.open_gallery),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Image(
                painter = painterResource(R.drawable.ic_vitalcam_foreground),
                contentDescription = stringResource(R.string.open_gallery),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(2.dp),
            )
        }
    }
}

@Composable
private fun ShutterButton(
    enabled: Boolean,
    measuring: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val innerScale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.86f else 1f,
        animationSpec = tween(durationMillis = 100),
        label = "shutter-scale",
    )
    val alpha = if (enabled) 1f else 0.38f
    val description = stringResource(
        if (enabled) R.string.shutter_button_description else R.string.capture_not_ready,
    )
    Box(
        modifier = modifier
            .clip(CircleShape)
            .border(4.dp, Color.White.copy(alpha = alpha), CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (measuring) {
            CircularProgressIndicator(
                modifier = Modifier.fillMaxSize(),
                strokeWidth = 3.5.dp,
                color = VitalTeal.copy(alpha = 0.85f),
                trackColor = Color.Transparent,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp)
                .scale(innerScale)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = alpha)),
        )
    }
}
