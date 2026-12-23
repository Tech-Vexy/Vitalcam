package com.vitalcam.app.feature.camera

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.content.Intent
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vitalcam.app.BuildConfig
import com.vitalcam.app.R
import com.vitalcam.app.data.photo.PhotoRepository
import com.vitalcam.app.data.photo.SavedPhoto
import com.vitalcam.app.ui.components.GlassCard
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

@Composable
fun CameraScreen(
    onOpenGallery: () -> Unit,
    onPhotoSaved: suspend (SavedPhoto) -> Unit,
    cameraViewModel: CameraViewModel = viewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val photoRepository = remember(context) { PhotoRepository(context.applicationContext) }
    val uiState by cameraViewModel.uiState.collectAsStateWithLifecycle()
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
        if (!granted) cameraViewModel.startMeasurement(cameraPermissionGranted = false)
    }

    // Ask for camera access as soon as the screen appears instead of waiting
    // for the user to tap start; Android only shows the dialog while it still
    // can, otherwise the denial path below falls back to app settings.
    LaunchedEffect(Unit) {
        if (!autoRequested && !cameraPermissionGranted) {
            autoRequested = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun savePhoto() {
        if (savingPhoto) return
        val bitmap = uiState.capturedPhoto ?: run {
            saveErrorMessage = context.getString(R.string.missing_photo_for_save)
            return
        }
        val reading = uiState.reading ?: run {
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

    fun requestSavePhoto() {
        if (photoRepository.hasRequiredStoragePermission()) {
            savePhoto()
        } else {
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    val cameraActive = cameraPermissionGranted &&
        uiState.phase != CameraPhase.CAPTURED &&
        uiState.phase != CameraPhase.SAVED &&
        uiState.phase != CameraPhase.ERROR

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
            // The ViewModel's onCleared() cancels an in-flight measurement when this
            // destination is popped. Do not cancel here: a configuration change disposes
            // this composition while the ViewModel (and measurement) should survive.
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineLarge,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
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
                Text(
                    text = if (permissionDenied) {
                        stringResource(R.string.camera_permission_denied)
                    } else {
                        stringResource(R.string.camera_permission_required)
                    },
                    modifier = Modifier.align(Alignment.Center),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            uiState.capturedPhoto
                ?.takeIf { uiState.phase == CameraPhase.CAPTURED || uiState.phase == CameraPhase.SAVED }
                ?.let { bitmap ->
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.captured_photo_description),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = uiState.statusText(),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = uiState.guidanceText(),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                )

                uiState.reading?.let { reading ->
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Text(reading.pulseRateBpm?.let { stringResource(R.string.pulse_reading, it.toInt()) } ?: stringResource(R.string.pulse_unavailable))
                        Text(reading.breathingRateBpm?.let { stringResource(R.string.breathing_reading, it.toInt()) } ?: stringResource(R.string.breathing_unavailable))
                    }
                }

                if (uiState.phase == CameraPhase.CAPTURED) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = ::requestSavePhoto, enabled = !savingPhoto) {
                            Text(stringResource(if (savingPhoto) R.string.saving_photo else R.string.save_photo))
                        }
                        OutlinedButton(
                            onClick = {
                                cameraViewModel.startOver()
                            },
                        ) {
                            Text(stringResource(R.string.retake_photo))
                        }
                    }
                } else {
                    Button(
                        enabled = uiState.phase != CameraPhase.IDLE || cameraPermissionGranted,
                        onClick = {
                            when (uiState.phase) {
                                CameraPhase.IDLE -> {
                                    if (cameraPermissionGranted) cameraViewModel.startMeasurement(true)
                                    else permissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                                CameraPhase.MEASURING, CameraPhase.CAPTURING -> cameraViewModel.cancelMeasurement()
                                CameraPhase.CAPTURED, CameraPhase.SAVED -> {
                                    cameraViewModel.startOver()
                                }
                                CameraPhase.ERROR -> cameraViewModel.dismissError()
                            }
                        },
                    ) {
                        Text(uiState.buttonText(cameraPermissionGranted))
                    }
                }
                if (!cameraPermissionGranted && permissionDenied) {
                    if (canRequestPermissionAgain) {
                        TextButton(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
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
                OutlinedButton(
                    onClick = {
                        if (uiState.phase == CameraPhase.MEASURING || uiState.phase == CameraPhase.CAPTURING) {
                            cameraViewModel.cancelMeasurement()
                        }
                        onOpenGallery()
                    },
                ) {
                    Text(stringResource(R.string.open_gallery))
                }
                Text(
                    text = stringResource(R.string.wellness_disclaimer),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                )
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
private fun CameraUiState.statusText(): String = when (phase) {
    CameraPhase.IDLE -> stringResource(R.string.camera_ready)
    CameraPhase.MEASURING -> if (countdownSeconds > 0) {
        stringResource(R.string.hold_still_countdown, countdownSeconds)
    } else {
        stringResource(R.string.measurement_in_progress)
    }
    CameraPhase.CAPTURING -> stringResource(R.string.capturing_photo)
    CameraPhase.CAPTURED -> stringResource(R.string.photo_captured)
    CameraPhase.SAVED -> stringResource(R.string.photo_saved)
    CameraPhase.ERROR -> errorMessage.orEmpty()
}

@Composable
private fun CameraUiState.guidanceText(): String = when (phase) {
    CameraPhase.MEASURING -> when (guidance) {
        CameraGuidance.WAITING -> stringResource(R.string.waiting_for_camera_quality)
        CameraGuidance.ADD_LIGHT -> stringResource(R.string.add_light_guidance)
        CameraGuidance.HOLD_STILL -> stringResource(R.string.hold_still_guidance)
        CameraGuidance.STEADY -> stringResource(R.string.steady_guidance)
    }
    CameraPhase.IDLE -> if (BuildConfig.SMARTSPECTRA_API_KEY.isBlank()) {
        stringResource(R.string.demo_mode_notice)
    } else {
        stringResource(R.string.bootstrap_message)
    }
    else -> stringResource(R.string.wellness_disclaimer)
}

@Composable
private fun CameraUiState.buttonText(cameraPermissionGranted: Boolean): String = when (phase) {
    CameraPhase.IDLE -> if (cameraPermissionGranted) stringResource(R.string.start_measurement) else stringResource(R.string.grant_camera_permission)
    CameraPhase.MEASURING, CameraPhase.CAPTURING -> stringResource(R.string.cancel_measurement)
    CameraPhase.CAPTURED, CameraPhase.SAVED -> stringResource(R.string.take_another_photo)
    CameraPhase.ERROR -> stringResource(R.string.dismiss)
}