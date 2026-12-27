package com.vitalcam.app.feature.camera

import android.content.Context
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
 * Drives manual camera zoom for the viewfinder. SmartSpectra owns the camera
 * session through its own internal CameraX pipeline, so the bound [Camera] is
 * located through CameraX's shared camera repository rather than by binding a
 * competing CameraX session. The same lookup also covers demo mode, where
 * VitalsCam binds CameraX itself.
 */
class CameraZoomController(context: Context) {
    private val appContext = context.applicationContext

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

    private val lock = Any()
    @Volatile
    private var lastKnownZoom = DEFAULT_ZOOM
    @Volatile
    private var lastKnownMinZoom = DEFAULT_ZOOM
    @Volatile
    private var lastKnownMaxZoom = DEFAULT_ZOOM
    private var pinchBaseRatio = -1f
    private var lastPinchAt = 0L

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
            pinchBaseRatio = -1f
            lastKnownZoom = DEFAULT_ZOOM
            lastKnownMinZoom = DEFAULT_ZOOM
            lastKnownMaxZoom = DEFAULT_ZOOM
        }
        mutableUiState.value = ZoomUiState()
    }

    /** Cumulative pinch scale since the gesture started. */
    fun onPinch(scale: Float) {
        val now = System.currentTimeMillis()
        val cam = camera ?: resolveCameraNow() ?: return
        val state = runCatching { cam.cameraInfo.zoomState.value }.getOrNull()
        val minZoom = state?.minZoomRatio ?: lastKnownMinZoom
        val maxZoom = state?.maxZoomRatio ?: lastKnownMaxZoom
        val currentZoom = state?.zoomRatio ?: lastKnownZoom
        synchronized(lock) {
            if (now - lastPinchAt > PINCH_GESTURE_GAP_MILLIS || pinchBaseRatio < 0f) {
                pinchBaseRatio = currentZoom.coerceIn(minZoom, maxZoom)
            }
            lastPinchAt = now
            lastKnownMinZoom = minZoom
            lastKnownMaxZoom = maxZoom
            val target = (pinchBaseRatio * scale).coerceIn(minZoom, maxZoom)
            runCatching { cam.cameraControl.setZoomRatio(target) }
            lastKnownZoom = target
        }
        publishCameraState(cam, preferredZoom = lastKnownZoom)
    }

    /** Double-tap toggles between the default framing and a closer 2x view. */
    fun onDoubleTap() {
        val cam = camera ?: resolveCameraNow() ?: return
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
        synchronized(lock) {
            lastKnownZoom = target
            lastKnownMinZoom = minZoom
            lastKnownMaxZoom = maxZoom
        }
        publishCameraState(cam, preferredZoom = target)
    }

    /**
     * Periodic state refresh (~2 Hz): resolves the camera bound by whichever
     * session owns it, reapplies the default zoom after a lens switch, and
     * keeps the on-screen ratio in sync with pinch/double-tap changes.
     */
    fun tick(frontCamera: Boolean) {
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
                    lastKnownZoom = DEFAULT_ZOOM
                }
            }
            bound
        } ?: run {
            mutableUiState.update { it.copy(zoomSupported = false) }
            return
        }

        publishCameraState(cam)
    }

    private fun publishCameraState(cam: Camera, preferredZoom: Float? = null) {
        val state = runCatching { cam.cameraInfo.zoomState.value }.getOrNull()
        val zoomRatio = preferredZoom ?: state?.zoomRatio ?: lastKnownZoom
        val minZoom = state?.minZoomRatio ?: lastKnownMinZoom
        val maxZoom = state?.maxZoomRatio ?: lastKnownMaxZoom
        val linearZoom = state?.linearZoom ?: -1f
        synchronized(lock) {
            lastKnownZoom = zoomRatio
            lastKnownMinZoom = minZoom
            lastKnownMaxZoom = maxZoom
        }
        mutableUiState.update {
            it.copy(
                zoomRatio = zoomRatio,
                minZoomRatio = minZoom,
                maxZoomRatio = maxZoom,
                linearZoom = linearZoom.coerceAtLeast(0f),
                zoomSupported = true,
            )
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
        const val PINCH_GESTURE_GAP_MILLIS = 400L
        const val DOUBLE_TAP_ZOOM = 2f
        const val DOUBLE_TAP_EPSILON = 0.05f
    }
}

data class ZoomUiState(
    val zoomRatio: Float = 1f,
    val minZoomRatio: Float = 1f,
    val maxZoomRatio: Float = 1f,
    val linearZoom: Float = 0f,
    val zoomSupported: Boolean = false,
)
