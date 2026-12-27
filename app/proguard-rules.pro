# VitalsCam release shrinking rules.
# Library consumer rules (Room, kotlinx.serialization, CameraX) cover their
# own models; keep only what reflection-based frameworks need here.

# kotlinx.serialization generated serializers are looked up by name.
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <methods>;
}
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room entities/DAOs are referenced from generated code.
-keep class com.vitalcam.app.data.local.** { *; }

# Keep BuildConfig fields used via reflection-free direct access (no rules
# needed), but keep the whole app package entry points conservative.
-keep class com.vitalcam.app.** { *; }

# CameraZoomController locates the camera bound by SmartSpectra's internal
# CameraX pipeline via reflection:
# ProcessCameraProvider.lifecycleCameraProvider ->
# LifecycleCameraProviderImpl.cameraX -> CameraX.getCameraRepository().
# Keep those class and field names so R8 does not break the lookup.
-keep class androidx.camera.lifecycle.ProcessCameraProvider { *; }
-keep class androidx.camera.lifecycle.LifecycleCameraProviderImpl { *; }
