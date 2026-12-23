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
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.vitalcam.app.R
import com.vitalcam.app.data.history.HistoryRepository
import com.vitalcam.app.data.photo.PhotoRepository
import com.vitalcam.app.data.photo.SavedPhoto
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.math.roundToInt

@Composable
fun CameraScreen(
    historyRepository: HistoryRepository,
    onOpenGallery: () -> Unit,
    onPhotoSaved: suspend (SavedPhoto) -> Unit,
    cameraViewModel: CameraViewModel = viewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val photoRepository = remember(context) { PhotoRepository(context.applicationContext) }
    val uiState by cameraViewModel.uiState.collectAsStateWithLifecycle()
    val entries by remember(historyRepository) {
        historyRepository.observeEntries().map { it.firstOrNull() }
    }.collectAsStateWithLifecycle(initialValue = null)
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    var cameraPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var permissionDenied by remember { mutableStateOf(false) }
    var canRequestPermissionAgain by remember { mutableStateOf(false) }
    var autoRequested by rememberSaveable { mutableStateOf(false) }
    var captureInProgress by remember { mutableStateOf(false) }
    var savingPhoto by remember { mutableStateOf(false) }
    var saveErrorMessage by remember { mutableStateOf<String?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraPermissionGranted = granted
        permissionDenied = !granted
        canRequestPermissionAgain = !granted && (context as? Activity)
            ?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA) } == true
    }

    // Ask for camera access as soon as the screen appears; once granted the
    // ViewModel starts SmartSpectra immediately so models download and
    // measurement runs in the background while the viewfinder is shown.
    LaunchedEffect(Unit) {
        if (!autoRequested && !cameraPermissionGranted) {
            autoRequested = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }
    LaunchedEffect(cameraPermissionGranted) {
        if (cameraPermissionGranted) cameraViewModel.startMeasurement(true)
    }

    fun savePhoto() {
        if (savingPhoto) return
        val bitmap = uiState.capturedPhoto ?: run {
            saveErrorMessage = context.getString(R.string.missing_photo_for_save)
            return
        }
        val reading = uiState.captureReading ?: uiState.reading ?: run {
            saveErrorMessage = context.getString(R.string.missing_vitals_for_save)
            return
        }
        val capturedAtMillis = uiState.capturedAtMillis ?: System.currentTimeMillis()
        savingPhoto = true
        scope.launch {
            try {
                val savedPhoto = photoRepository.save(bitmap, reading, capturedAtMillis)
                cameraViewModel.onPhotoSaved(savedPhoto)
                onPhotoSaved(savedPhoto)
            } catch (error: Exception) {
                saveErrorMessage = error.message ?: context.getString(R.string.photo_save_failed)
                cameraViewModel.onSaveFailed()
            } finally {
                savingPhoto = false
            }
        }
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            savePhoto()
        } else {
            saveErrorMessage = context.getString(R.string.legacy_storage_permission_denied)
        }
    }

    fun requestSavePhoto() {
        if (photoRepository.hasRequiredStoragePermission()) {
            savePhoto()
        } else {
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    // Captures are saved automatically — there is no save button. The phase
    // flips to CAPTURED once the bitmap is ready, then we persist it.
    LaunchedEffect(uiState.phase) {
        if (uiState.phase == CameraPhase.CAPTURED) requestSavePhoto()
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                cameraPermissionGranted = granted
                if (granted) permissionDenied = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val cameraActive = cameraPermissionGranted && uiState.phase != CameraPhase.ERROR

    DisposableEffect(lifecycleOwner, cameraActive, previewView, cameraViewModel) {
        var provider: ProcessCameraProvider? = null
        var disposed = false
        if (cameraActive && previewView != null) {
            val providerFuture = ProcessCameraProvider.getInstance(context)
            providerFuture.addListener({
                try {
                    if (disposed) return@addListener
                    val cameraProvider = providerFuture.get()
                    val rotation = previewView?.display?.rotation ?: 0
                    val preview = Preview.Builder()
                        .setTargetRotation(rotation)
                        .build()
                    val capture = ImageCapture.Builder()
                        .setTargetRotation(rotation)
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    val analysis = ImageAnalysis.Builder()
                        .setTargetRotation(rotation)
                        .setOutputImageRotationEnabled(true)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(cameraExecutor, cameraViewModel::onCameraFrame)
                    preview.setSurfaceProvider(previewView?.surfaceProvider)
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_FRONT_CAMERA,
                        preview,
                        capture,
                        analysis,
                    )
                    provider = cameraProvider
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
        }
    }

    DisposableEffect(cameraExecutor) {
        onDispose {
            // The ViewModel's onCleared() stops the measurement when this
            // destination is popped. Do not stop here: a configuration change
            // disposes this composition while the ViewModel should survive.
            cameraExecutor.shutdown()
        }
    }

    LaunchedEffect(uiState.phase, imageCapture) {
        if (uiState.phase != CameraPhase.CAPTURING) {
            captureInProgress = false
            return@LaunchedEffect
        }
        if (captureInProgress) return@LaunchedEffect
        // Wait for the camera to finish rebinding (for example after a rotation)
        // instead of failing a capture that is still pending.
        val capture = imageCapture ?: return@LaunchedEffect

        captureInProgress = true
        capture.takePicture(cameraExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val bitmap = try {
                    val rawBitmap = image.toBitmap()
                    val rotationDegrees = image.imageInfo.rotationDegrees
                    if (rotationDegrees == 0) {
                        rawBitmap
                    } else {
                        val transform = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                        Bitmap.createBitmap(
                            rawBitmap,
                            0,
                            0,
                            rawBitmap.width,
                            rawBitmap.height,
                            transform,
                            true,
                        ).also { rotatedBitmap ->
                            if (rotatedBitmap !== rawBitmap) rawBitmap.recycle()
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
                modifier = Modifier.fillMaxSize(),
                factory = { viewContext ->
                    PreviewView(viewContext).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        previewView = this
                    }
                },
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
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
                if (permissionDenied) {
                    if (canRequestPermissionAgain) {
                        Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                            Text(stringResource(R.string.grant_camera_permission))
                        }
                    }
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
            }
        }

        if (uiState.phase == CameraPhase.CAPTURING || uiState.phase == CameraPhase.CAPTURED || savingPhoto) {
            Box(modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.35f)))
        }

        if (cameraPermissionGranted) {
            VitalsChip(uiState = uiState, modifier = Modifier.align(Alignment.TopStart).padding(16.dp))

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LastPhotoThumbnail(
                    photoUri = entries?.photoUri,
                    onClick = onOpenGallery,
                    modifier = Modifier.size(48.dp),
                )
                androidx.compose.foundation.layout.Spacer(modifier = Modifier.weight(1f))
                ShutterButton(
                    enabled = uiState.phase == CameraPhase.MEASURING &&
                        uiState.reading?.pulseRateBpm != null &&
                        uiState.reading?.breathingRateBpm != null,
                    onClick = { cameraViewModel.captureNow() },
                    modifier = Modifier.size(76.dp),
                )
                androidx.compose.foundation.layout.Spacer(modifier = Modifier.weight(1f))
                androidx.compose.foundation.layout.Spacer(modifier = Modifier.size(48.dp))
            }
        }
    }

    if (uiState.phase == CameraPhase.ERROR) {
        AlertDialog(
            onDismissRequest = cameraViewModel::dismissError,
            title = { Text(stringResource(R.string.measurement_error_title)) },
            text = { Text(uiState.errorMessage.orEmpty()) },
            confirmButton = {
                Button(onClick = cameraViewModel::dismissError) {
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
private fun VitalsChip(
    uiState: CameraUiState,
    modifier: Modifier = Modifier,
) {
    val reading = uiState.reading
    val pulse = reading?.pulseRateBpm
    val breathing = reading?.breathingRateBpm
    val hasVitals = pulse != null && breathing != null
    val warning = when {
        uiState.phase != CameraPhase.MEASURING -> null
        uiState.guidance == CameraGuidance.ADD_LIGHT -> stringResource(R.string.add_light_guidance)
        uiState.guidance == CameraGuidance.HOLD_STILL -> stringResource(R.string.hold_still_guidance)
        else -> null
    }
    if (!hasVitals && warning == null && uiState.phase != CameraPhase.MEASURING) return
    val measuringDescription = stringResource(R.string.measuring_vitals)

    Surface(
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(20.dp),
        color = Color.Black.copy(alpha = 0.38f),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            when {
                hasVitals -> Text(
                    text = stringResource(
                        R.string.vitals_readout_format,
                        pulse!!.roundToInt(),
                        breathing!!.roundToInt(),
                    ),
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                )
                uiState.phase == CameraPhase.MEASURING -> CircularProgressIndicator(
                    modifier = Modifier
                        .size(16.dp)
                        .semantics { contentDescription = measuringDescription },
                    strokeWidth = 2.dp,
                    color = Color.White.copy(alpha = 0.85f),
                    trackColor = Color.White.copy(alpha = 0.2f),
                )
            }
            warning?.let {
                Text(
                    text = it,
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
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
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .background(Color.Black.copy(alpha = 0.3f)),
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
            androidx.compose.foundation.Image(
                painter = painterResource(R.drawable.ic_vitalcam_foreground),
                contentDescription = stringResource(R.string.open_gallery),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
            )
        }
    }
}

@Composable
private fun ShutterButton(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val alpha = if (enabled) 1f else 0.35f
    val description = stringResource(R.string.shutter_button_description)
    Box(
        modifier = modifier
            .clip(CircleShape)
            .border(4.dp, Color.White.copy(alpha = alpha), CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(6.dp)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(Color.White.copy(alpha = alpha)),
        )
    }
}
