# VitalsCam release shrinking rules.
# Library consumer rules (Room, kotlinx.serialization, Koog, CameraX) cover
# their own models; keep only what reflection-based frameworks need here.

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
