# VitalsCam

VitalsCam is a Kotlin/Jetpack Compose Android camera app with background vitals for the Presage SmartSpectra SDK Challenge. It measures pulse and breathing while the camera is open, lets the user take photos without waiting for stable readings, then saves each photo stamped with the latest available vitals and capture time.

## Features

- Front/back camera preview with headless background vitals measurement.
- SmartSpectra pulse and breathing measurements run silently while the camera is open; photo capture never waits for stable values.
- A compact side panel shows live pulse and breathing values, measurement status, and lighting/stillness hints while SmartSpectra measures. After a capture, the panel shows the values attached to the photo for a few seconds; the same values and the capture time are stamped onto the saved JPEG.
- Local Room history, gallery/detail views, simple recent-trend chart, and entry deletion.
- Runtime camera permission and recoverable setup/measurement/save errors.
- Demo mode: without a SmartSpectra API key the app emits simulated pulse and breathing readings so the full capture, save, and gallery flow can be tried on an emulator.
- Optional AI insight: after each save, a [Koog](https://koog.dev) prompt-executor client backed by NVIDIA NIM writes a short wellness comment from the readings and recent history, shown on the result and detail screens.

## Requirements and setup

- Android Studio with JDK 17 and Android SDK platform 36.1 (API 36, extension 1).
- The Gradle wrapper uses Gradle 8.13; a physical Android 9+ device with a front camera is required for live-vitals acceptance.
- A Presage SmartSpectra API key and network access for SDK authentication/model setup for real measurements. Without a key the app runs in demo mode with simulated readings. A stable phone support is recommended for breathing measurement; handheld camera motion can reduce signal quality.

1. Register for an API key in the [Presage developer portal](https://physiology.presagetech.com/auth/register).
2. Add `SMARTSPECTRA_API_KEY=your_key` to the root `local.properties`. If Android Studio already created the file, preserve its `sdk.dir` entry; otherwise copy `local.properties.example` first.
3. Optional: add `NIM_API_KEY=your_key` (from [build.nvidia.com](https://build.nvidia.com)) to enable AI insights; `NIM_MODEL` overrides the default `meta/llama-3.1-8b-instruct`. Without it the app works normally and simply skips insight generation.
4. Sync the project in Android Studio, or run `./gradlew :app:assembleDebug` from a shell with JDK 17 and Android SDK 36.1 installed.
5. Install the debug build on a physical device, grant camera access when prompted, frame your face and upper chest in bright, even light, and take a photo. Measurement runs headlessly while the camera is open; the right-side panel shows live values and hints, and after a capture shows the values attached to the photo.

- `local.properties` is ignored by Git. Keys are exposed to app code through `BuildConfig` for the SDK spike, so they are extractable from a built APK. Do not distribute a build containing an unrestricted personal key; use Presage's documented OAuth option or an appropriately restricted challenge key for distribution.

## Architecture

- `CameraViewModel` owns camera readiness, capture state, background vitals state, and recoverable error handling.
- `SmartSpectraVitalsRepository` configures SmartSpectra's managed camera (`useCamera` and `previewSurfaceProvider`) and maps its metrics stream; VitalsCam saves a copy of the SDK's latest image-output frame. CameraX remains the capture path only in no-key demo mode.
- `PhotoRepository` stamps and saves photos; `HistoryRepository` and Room keep the URI, readings, capture time, and AI insight locally.
- `InsightRepository` calls NVIDIA NIM through Koog's OpenAI-compatible prompt executor after each save; insights are best-effort and skipped without `NIM_API_KEY`.
- Compose Navigation routes camera, result, gallery, and detail screens. Coil loads saved local image URIs.

## Consent, privacy, and data handling

- VitalsCam requests Android camera permission before opening the camera. Once the camera is ready, SmartSpectra measurement runs in the background without requiring a separate start action; the SDK owns camera capture and processes frames on-device, while VitalsCam does not store raw video.
- SmartSpectra's aggregate session telemetry is explicitly disabled with `enableTelemetry = false`. The SDK can still contact Presage for authentication, entitlement, or model-related requests; see [SmartSpectra telemetry and privacy](https://smartspectra.presagetech.com/docs/telemetry-and-privacy) and Presage's [privacy policy](https://api.physiology.presagetech.com/privacypolicy).
- Stamped JPEGs are saved to the device's `Pictures/VitalsCam` MediaStore collection. Room stores the photo URI, pulse, breathing rate, capture timestamp, and optional AI insight in app-private storage; no VitalsCam account, backend, or cloud sync is used.
- Sharing is user-initiated through Android's chooser. The selected recipient receives the chosen photo under that service's own policies.
- When `NIM_API_KEY` is configured, the pulse, breathing rate, capture time, and up to five recent readings (numbers only — never the photo) are sent to NVIDIA's `integrate.api.nvidia.com` chat completions endpoint to generate the optional insight text. No images leave the device for the AI feature, and insights are stored only in the app-private Room database.

## Build and tests

```shell
./gradlew :app:testDebugUnitTest
./gradlew :app:connectedDebugAndroidTest
./gradlew :app:assembleDebug
```

Unit tests cover camera-first capture, background vitals state, quality guidance, recovery, timeout behavior, and badge formatting. Instrumented Room tests cover empty history, photo/vitals association, ordering, and deletion. Physical-device acceptance is still required for real SmartSpectra readings, varied lighting, permission recovery, first-run network behavior, repeated captures, MediaStore visibility, deletion, and sharing.

## Challenge submission

The official [Round Two challenge page](https://dev.to/challenges/presage-2026-12-09) lists the deadline as **December 27, 2026 at 11:59 PM PST** and requires a live-signal demo video, public repository/setup instructions, and a Consent and Data Handling section. The DEV post must include `devchallenge` and `presagechallenge` tags. A timed demo script and submission draft are in `docs/challenge/`.

No device screenshots, recorded demo, or signed release APK are included yet; those must be produced after installing and validating the app with a real device and authorized API key. To create a signed APK, use Android Studio's **Build > Generate Signed Bundle / APK** and keep the signing keystore and API key out of the repository.

## Disclaimer

VitalsCam readings are informational wellness measurements only. They are not a diagnosis or a substitute for medical advice.