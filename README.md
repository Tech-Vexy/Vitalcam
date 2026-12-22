# VitalCam

VitalCam is a Kotlin/Jetpack Compose Android wellbeing diary for the Presage SmartSpectra SDK Challenge. It measures pulse and breathing while a person takes a selfie, then saves a photo stamped with the stable readings and capture time.

## Features

- CameraX front-camera preview, countdown, and lighting/stillness guidance.
- SmartSpectra pulse and breathing measurements; photo capture waits for stable values.
- High-contrast timestamped badge, MediaStore save, result screen, and Android share sheet.
- Local Room history, gallery/detail views, simple recent-trend chart, and entry deletion.
- Runtime camera permission and recoverable setup/measurement/save errors.
- Demo mode: without a SmartSpectra API key the app emits simulated pulse and breathing readings so the full capture, save, and gallery flow can be tried on an emulator.

## Requirements and setup

- Android Studio with JDK 17 and Android SDK platform 36.1 (API 36, extension 1).
- The Gradle wrapper uses Gradle 8.13; a physical Android 9+ device with a front camera is required for measurement acceptance.
- A Presage SmartSpectra API key and network access for SDK authentication/model setup for real measurements. Without a key the app runs in demo mode with simulated readings. A stable phone support is recommended for breathing measurement; handheld camera motion can reduce signal quality.

1. Register for an API key in the [Presage developer portal](https://physiology.presagetech.com/auth/register).
2. Add `SMARTSPECTRA_API_KEY=your_key` to the root `local.properties`. If Android Studio already created the file, preserve its `sdk.dir` entry; otherwise copy `local.properties.example` first.
3. Sync the project in Android Studio, or run `./gradlew :app:assembleDebug` from a shell with JDK 17 and Android SDK 36.1 installed.
4. Install the debug build on a physical device, grant camera access when prompted, set the phone on a stable support, frame your face and upper chest in bright, even light, and start a measurement.

`local.properties` is ignored by Git. The key is exposed to app code through `BuildConfig` for the SDK spike, so it is extractable from a built APK. Do not distribute a build containing an unrestricted personal key; use Presage's documented OAuth option or an appropriately restricted challenge key for distribution.

## Architecture

- `CameraViewModel` owns countdown, guidance, stable-reading gating, and recoverable capture state.
- `SmartSpectraVitalsRepository` adapts SmartSpectra custom input and metrics; CameraX submits `ImageProxy` frames.
- `PhotoRepository` stamps and saves photos; `HistoryRepository` and Room keep the URI, readings, and capture time locally.
- Compose Navigation routes camera, result, gallery, and detail screens. Coil loads saved local image URIs.

## Consent, privacy, and data handling

- VitalCam requests Android camera permission before opening the camera. Measurement starts only after the user presses the start button; frames are sent to SmartSpectra through its on-device custom-input API and are not stored as raw video by VitalCam.
- SmartSpectra's aggregate session telemetry is explicitly disabled with `enableTelemetry = false`. The SDK can still contact Presage for authentication, entitlement, or model-related requests; see [SmartSpectra telemetry and privacy](https://smartspectra.presagetech.com/docs/telemetry-and-privacy) and Presage's [privacy policy](https://api.physiology.presagetech.com/privacypolicy).
- Stamped JPEGs are saved to the device's `Pictures/VitalCam` MediaStore collection. Room stores the photo URI, pulse, breathing rate, and capture timestamp in app-private storage; no VitalCam account, backend, or cloud sync is used.
- Sharing is user-initiated through Android's chooser. The selected recipient receives the chosen photo under that service's own policies.
- The Detail screen's delete action removes the photo from MediaStore and its corresponding Room entry. There is no separate VitalCam cloud copy. The optional AI caption service is not used and receives no images.

## Build and tests

```shell
./gradlew :app:testDebugUnitTest
./gradlew :app:connectedDebugAndroidTest
./gradlew :app:assembleDebug
```

Unit tests cover camera state transitions, quality guidance, recovery, timeout behavior, and badge formatting. Instrumented Room tests cover empty history, photo/vitals association, ordering, and deletion. Physical-device acceptance is still required for real SmartSpectra readings, varied lighting, permission recovery, first-run network behavior, repeated captures, MediaStore visibility, deletion, and sharing.

## Challenge submission

The official [Round Two challenge page](https://dev.to/challenges/presage-2026-12-09) lists the deadline as **December 27, 2026 at 11:59 PM PST** and requires a live-signal demo video, public repository/setup instructions, and a Consent and Data Handling section. The DEV post must include `devchallenge` and `presagechallenge` tags. A timed demo script and submission draft are in `docs/challenge/`.

No device screenshots, recorded demo, or signed release APK are included yet; those must be produced after installing and validating the app with a real device and authorized API key. To create a signed APK, use Android Studio's **Build > Generate Signed Bundle / APK** and keep the signing keystore and API key out of the repository.

## Disclaimer

VitalCam readings are informational wellness measurements only. They are not a diagnosis or a substitute for medical advice.