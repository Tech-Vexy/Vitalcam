package com.vitalcam.app.feature.camera

import android.content.Context
import android.graphics.Rect
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraX
import androidx.camera.lifecycle.LifecycleCameraProvider
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs

/**
 * Drives camera zoom for the viewfinder. SmartSpectra owns the camera session
 * through its own internal CameraX pipeline, so the bound [Camera] is located
 * through the shared CameraX [androidx.camera.core.impl.CameraRepository]
 * rather than by binding a competing CameraX session. The same lookup also
 * covers demo mode, where VitalsCam binds CameraX itself.
 *
 * Auto-framing uses ML Kit face boxes to keep the face plus upper chest at a
 * comfortable size. Manual pinch zoom suspends auto-framing until the user
 * taps the Auto chip, toggles Frame off/on, or switches cameras.
 */
class CameraZoomController(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val mutableUiState = MutableStateFlow(ZoomUiState())
    val uiState: StateFlow<ZoomUiState> = mutableUiState.asStateFlow()

    @Volatile
    private var camera: Camera? = null

    @Volatile
    private var boundLensFacing = Int.MIN_VALUE

    @Volatile
    private var resetToDefaultPending = false

    @Volatile
    private var provider: ProcessCameraProvider? = null

    @Volatile
    private var providerLookupFailed = false

    @Volatile
    private var providerLookupStarted = false

    @Volatile
    private var currentLensFacing = Int.MIN_VALUE

    @Volatile
    private var autoFrameEnabled = prefs.getBoolean(KEY_AUTO_FRAME_ENABLED, true)

    @Volatile
    private var manualOverride = false

    // Auto-framing state. Mutated under [lock] from the caller's background thread.
    private val lock = Any()
    private var smoothedZoom = DEFAULT_ZOOM
    private var lastAppliedZoom = DEFAULT_ZOOM
    private var lastZoomAppliedAt = 0L
    private var pendingTargetZoom: Float? = null
    private var lastFaceAt = 0L
    private var pinchBaseRatio = -1f
    private var lastPinchAt = 0L
    private var lastKnownZoom = DEFAULT_ZOOM
    private var lastKnownMinZoom = DEFAULT_ZOOM
    private var lastKnownMaxZoom = DEFAULT_ZOOM
    private var faceBounds = emptyList<NormalizedFaceBounds>()
    private var frameWidth = 0
    private var frameHeight = 0

    /** Call whenever the front/back selection changes. */
    fun onCameraSwitched(frontCamera: Boolean) {
        synchronized(lock) {
            camera = null
            boundLensFacing = Int.MIN_VALUE
            currentLensFacing = if (frontCamera) {
                CameraSelector.LENS_FACING_FRONT
            } else {
                CameraSelector.LENS_FACING_BACK
            }
            resetToDefaultPending = true
            providerLookupFailed = false
            providerLookupStarted = false
            manualOverride = false
            pendingTargetZoom = null
            pinchBaseRatio = -1f
            lastFaceAt = 0L
            smoothedZoom = DEFAULT_ZOOM
            lastAppliedZoom = DEFAULT_ZOOM
            faceBounds = emptyList()
            frameWidth = 0
            frameHeight = 0
        }
        publishToggles()
    }

    fun setAutoFrameEnabled(enabled: Boolean) {
        synchronized(lock) {
            autoFrameEnabled = enabled
            if (enabled) manualOverride = false
            pendingTargetZoom = null
            prefs.edit().putBoolean(KEY_AUTO_FRAME_ENABLED, enabled).apply()
        }
        publishToggles()
    }

    /** Re-enables auto-framing after a manual pinch override. */
    fun resumeAutoFraming() {
        synchronized(lock) {
            manualOverride = false
            pendingTargetZoom = null
        }
        publishToggles()
    }

    /** Cumulative pinch scale since the gesture started; suspends auto-framing. */
    fun onPinch(scale: Float) {
        val now = System.currentTimeMillis()
        val cam = camera ?: resolveCameraNow() ?: return
        // Read the live zoom state so a pinch works before the first tick or
        // face detection has populated the cached range.
        val state = runCatching { cam.cameraInfo.zoomState.value }.getOrNull()
        val minZoom = state?.minZoomRatio ?: lastKnownMinZoom
        val maxZoom = state?.maxZoomRatio ?: lastKnownMaxZoom
        val currentZoom = state?.zoomRatio ?: lastKnownZoom
        synchronized(lock) {
            if (now - lastPinchAt > PINCH_GESTURE_GAP_MILLIS || pinchBaseRatio < 0f) {
                pinchBaseRatio = currentZoom.coerceIn(minZoom, maxZoom)
            }
            lastPinchAt = now
            manualOverride = true
            pendingTargetZoom = null
            lastKnownMinZoom = minZoom
            lastKnownMaxZoom = maxZoom
            lastKnownZoom = currentZoom
            val target = (pinchBaseRatio * scale).coerceIn(minZoom, maxZoom)
            runCatching { cam.cameraControl.setZoomRatio(target) }
            smoothedZoom = target
            lastAppliedZoom = target
            lastZoomAppliedAt = now
        }
        publishToggles()
    }

    /** Double-tap toggles between the default framing and a closer 2x view. */
    fun onDoubleTap() {
        val cam = camera ?: resolveCameraNow() ?: return
        val now = System.currentTimeMillis()
        synchronized(lock) {
            manualOverride = true
            pendingTargetZoom = null
            val state = runCatching { cam.cameraInfo.zoomState.value }.getOrNull()
            val minZoom = state?.minZoomRatio ?: lastKnownMinZoom
            val maxZoom = state?.maxZoomRatio ?: lastKnownMaxZoom
            val current = state?.zoomRatio ?: lastKnownZoom
            val target = (if (abs(current - DEFAULT_ZOOM) < DOUBLE_TAP_EPSILON) {
                DOUBLE_TAP_ZOOM
            } else {
                DEFAULT_ZOOM
            }).coerceIn(minZoom, maxZoom)
            runCatching { cam.cameraControl.setZoomRatio(target) }
            smoothedZoom = target
            lastAppliedZoom = target
            lastKnownZoom = target
            lastZoomAppliedAt = now
        }
        publishToggles()
    }

    /** Largest-face box from ML Kit, in preview bitmap pixels. */
    fun onFacesDetected(faces: List<Rect>, imageWidth: Int, imageHeight: Int) {
        if (imageWidth <= 0 || imageHeight <= 0) return
        if (faces.isEmpty()) {
            synchronized(lock) { faceBounds = emptyList() }
            return
        }
        val face = faces.maxByOrNull { it.width().toLong() * it.height() } ?: return
        val cam = camera ?: return
        synchronized(lock) {
            lastFaceAt = System.currentTimeMillis()
            frameWidth = imageWidth
            frameHeight = imageHeight
            faceBounds = listOf(
                NormalizedFaceBounds(
                    left = (face.left.toFloat() / imageWidth).coerceIn(0f, 1f),
                    top = (face.top.toFloat() / imageHeight).coerceIn(0f, 1f),
                    right = (face.right.toFloat() / imageWidth).coerceIn(0f, 1f),
                    bottom = (face.bottom.toFloat() / imageHeight).coerceIn(0f, 1f),
                ),
            )
            val zoomState = runCatching { cam.cameraInfo.zoomState.value }.getOrNull() ?: return
            val minZoom = zoomState.minZoomRatio
            val maxZoom = zoomState.maxZoomRatio
            lastKnownMinZoom = minZoom
            lastKnownMaxZoom = maxZoom
            lastKnownZoom = zoomState.zoomRatio
            val target = FaceFraming.targetZoomRatio(
                faceLeft = face.left,
                faceTop = face.top,
                faceRight = face.right,
                faceBottom = face.bottom,
                imageWidth = imageWidth,
                imageHeight = imageHeight,
                currentZoom = zoomState.zoomRatio,
                minZoom = minZoom,
                maxZoom = maxZoom,
            )
            pendingTargetZoom = target
        }
    }

    /**
     * Periodic tick (~7-8 Hz): resolves the bound camera, refreshes the zoom
     * state shown in the UI, applies smoothed auto-framing targets, and eases
     * back to 1.0x after the face has been missing for a while.
     */
    fun tick(frontCamera: Boolean) {
        val now = System.currentTimeMillis()
        val facing = if (frontCamera) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }

        val cam = synchronized(lock) {
            var bound = camera
            val boundFacing = bound?.let {
                runCatching { it.cameraInfo.lensFacing }.getOrNull()
            }
            if (bound == null || boundLensFacing != facing || boundFacing != facing) {
                bound = findBoundCamera(facing)
                camera = bound
                boundLensFacing = if (bound != null) facing else Int.MIN_VALUE
                if (bound != null && resetToDefaultPending) {
                    runCatching {
                        bound.cameraInfo.zoomState.value?.let { state ->
                            bound.cameraControl.setZoomRatio(
                                DEFAULT_ZOOM.coerceIn(state.minZoomRatio, state.maxZoomRatio),
                            )
                        }
                    }
                    resetToDefaultPending = false
                    pendingTargetZoom = null
                    lastFaceAt = 0L
                    smoothedZoom = DEFAULT_ZOOM
                    lastAppliedZoom = DEFAULT_ZOOM
                }
            }
            bound
        } ?: run {
            mutableUiState.update { it.copy(zoomSupported = false, framingHintVisible = false) }
            return
        }

        val zoomState = runCatching { cam.cameraInfo.zoomState.value }.getOrNull()
        val zoomRatio = zoomState?.zoomRatio ?: lastKnownZoom
        val minZoom = zoomState?.minZoomRatio ?: lastKnownMinZoom
        val maxZoom = zoomState?.maxZoomRatio ?: lastKnownMaxZoom
        val linearZoom = zoomState?.linearZoom ?: -1f

        var framingHint = false
        var boundsSnapshot = emptyList<NormalizedFaceBounds>()
        var snapshotFrameWidth = 0
        var snapshotFrameHeight = 0
        synchronized(lock) {
            lastKnownZoom = zoomRatio
            lastKnownMinZoom = minZoom
            lastKnownMaxZoom = maxZoom
            if (lastFaceAt == 0L || now - lastFaceAt > NO_FACE_TIMEOUT_MILLIS) {
                faceBounds = emptyList()
            }
            val autoActive = autoFrameEnabled && !manualOverride
            if (!autoActive) {
                pendingTargetZoom = null
                smoothedZoom = zoomRatio
                lastAppliedZoom = zoomRatio
            } else {
                framingHint = lastFaceAt == 0L || now - lastFaceAt > NO_FACE_TIMEOUT_MILLIS
                if (pendingTargetZoom == null &&
                    (lastFaceAt == 0L || now - lastFaceAt > NO_FACE_TIMEOUT_MILLIS)
                ) {
                    // No usable face for a while: ease back to the default framing.
                    pendingTargetZoom = DEFAULT_ZOOM
                }
                pendingTargetZoom?.let { target ->
                    smoothedZoom += (target - smoothedZoom) * SMOOTHING_FACTOR
                    if (now - lastZoomAppliedAt >= ZOOM_APPLY_INTERVAL_MILLIS &&
                        abs(smoothedZoom - lastAppliedZoom) >= MIN_APPLIED_DELTA
                    ) {
                        val clamped = smoothedZoom.coerceIn(minZoom, maxZoom)
                        runCatching { cam.cameraControl.setZoomRatio(clamped) }
                        lastAppliedZoom = clamped
                        lastZoomAppliedAt = now
                    }
                    if (abs(target - smoothedZoom) < TARGET_SETTLED_DELTA) {
                        pendingTargetZoom = null
                        smoothedZoom = zoomRatio
                    }
                }
            }
            boundsSnapshot = faceBounds
            snapshotFrameWidth = frameWidth
            snapshotFrameHeight = frameHeight
        }

        mutableUiState.update {
            it.copy(
                zoomRatio = zoomRatio,
                minZoomRatio = minZoom,
                maxZoomRatio = maxZoom,
                linearZoom = linearZoom.coerceAtLeast(0f),
                zoomSupported = true,
                autoFrameEnabled = autoFrameEnabled,
                manualOverride = manualOverride,
                framingHintVisible = framingHint,
                faceBounds = boundsSnapshot,
                frameWidth = snapshotFrameWidth,
                frameHeight = snapshotFrameHeight,
            )
        }
    }

    private fun publishToggles() {
        synchronized(lock) {
            mutableUiState.update {
                it.copy(
                    autoFrameEnabled = autoFrameEnabled,
                    manualOverride = manualOverride,
                )
            }
        }
    }

    /**
     * Finds the [Camera] already bound by whichever session owns the camera
     * (SmartSpectra's internal CameraX pipeline or VitalsCam's demo-mode
     * CameraX binding) via CameraX's shared camera repository. Returns null
     * while no session is bound or if CameraX internals are unavailable.
     */
    private fun findBoundCamera(lensFacing: Int): Camera? {
        if (providerLookupFailed) return null
        val camProvider = try {
            provider ?: ProcessCameraProvider.getInstance(appContext).get().also { provider = it }
        } catch (error: Exception) {
            providerLookupFailed = true
            return null
        }
        return cameraInRepository(camProvider, lensFacing)
    }

    /**
     * Non-blocking camera lookup for gesture callbacks on the main thread.
     * Uses the already-resolved [provider] (kicked off asynchronously so a
     * gesture in the first frames is not dropped) and never calls the
     * blocking `ListenableFuture.get()`.
     */
    private fun resolveCameraNow(): Camera? {
        val facing = currentLensFacing
        if (facing == Int.MIN_VALUE || providerLookupFailed) return null
        ensureProviderAsync()
        val camProvider = provider ?: return null
        return synchronized(lock) {
            val existing = camera
            val existingFacing = existing?.let {
                runCatching { it.cameraInfo.lensFacing }.getOrNull()
            }
            if (existing != null && boundLensFacing == facing && existingFacing == facing) {
                existing
            } else {
                cameraInRepository(camProvider, facing)?.also {
                    camera = it
                    boundLensFacing = facing
                }
            }
        }
    }

    /** Starts provider resolution off the calling thread; safe to call repeatedly. */
    private fun ensureProviderAsync() {
        if (provider != null || providerLookupStarted || providerLookupFailed) return
        providerLookupStarted = true
        runCatching {
            val future = ProcessCameraProvider.getInstance(appContext)
            future.addListener(
                {
                    runCatching { provider = future.get() }
                        .onFailure { providerLookupFailed = true }
                },
                ContextCompat.getMainExecutor(appContext),
            )
        }.onFailure { providerLookupFailed = true }
    }

    private fun cameraInRepository(camProvider: ProcessCameraProvider, lensFacing: Int): Camera? {
        return try {
            val providerImpl = reflectiveField(
                camProvider,
                "lifecycleCameraProvider",
                LifecycleCameraProvider::class.java,
            ) ?: return null
            val cameraX = reflectiveField(providerImpl, "cameraX", CameraX::class.java)
                as? CameraX ?: return null
            val cameras = cameraX.cameraRepository.cameras
            // Strict lens-facing match: during a camera switch the repository
            // can briefly hold the outgoing lens, which must not be zoomed.
            cameras.filterIsInstance<Camera>()
                .firstOrNull { it.cameraInfo.lensFacing == lensFacing }
        } catch (error: Exception) {
            null
        }
    }

    /**
     * Reads a field by name, walking superclasses, then falls back to matching
     * by declared type. R8 may rename private fields in release builds;
     * proguard-rules.pro keeps the known names, and the type fallback covers
     * renames of the field itself.
     */
    private fun reflectiveField(target: Any, name: String, marker: Class<*>): Any? {
        fun find(predicate: (java.lang.reflect.Field) -> Boolean): Any? {
            var type: Class<*>? = target.javaClass
            while (type != null) {
                type.declaredFields.firstOrNull(predicate)?.let { field ->
                    runCatching {
                        field.isAccessible = true
                        return field.get(target)
                    }
                }
                type = type.superclass
            }
            return null
        }
        return find { it.name == name } ?: find { marker.isAssignableFrom(it.type) }
    }

    private companion object {
        const val DEFAULT_ZOOM = 1f
        const val NO_FACE_TIMEOUT_MILLIS = 2_000L
        const val ZOOM_APPLY_INTERVAL_MILLIS = 300L
        const val PINCH_GESTURE_GAP_MILLIS = 400L
        const val SMOOTHING_FACTOR = 0.35f
        const val MIN_APPLIED_DELTA = 0.03f
        const val TARGET_SETTLED_DELTA = 0.02f
        const val DOUBLE_TAP_ZOOM = 2f
        const val DOUBLE_TAP_EPSILON = 0.05f
        const val PREFS_NAME = "vitalcam_camera"
        const val KEY_AUTO_FRAME_ENABLED = "auto_frame_enabled"
    }
}

/** A detected face box normalized to preview-frame coordinates (0..1). */
data class NormalizedFaceBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

data class ZoomUiState(
    val zoomRatio: Float = 1f,
    val minZoomRatio: Float = 1f,
    val maxZoomRatio: Float = 1f,
    val linearZoom: Float = 0f,
    val zoomSupported: Boolean = false,
    val autoFrameEnabled: Boolean = true,
    val manualOverride: Boolean = false,
    val framingHintVisible: Boolean = false,
    val faceBounds: List<NormalizedFaceBounds> = emptyList(),
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
)
