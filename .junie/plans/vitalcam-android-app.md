---
sessionId: session-261220-135424-yfq0
---

# Requirements

### Overview & Goals
Build VitalCam as a new Kotlin Android app for the Presage SmartSpectra SDK Challenge: capture a selfie while measuring pulse and breathing, then save a photo stamped with those readings as a wellbeing diary entry.

### Scope
- **MVP:** CameraX front-camera preview, SmartSpectra spot measurement, hold-still countdown and lighting/stillness guidance, measurement-triggered photo capture, timestamped vitals badge, MediaStore save, Android share sheet, result screen, permissions/errors, and a clear non-medical disclaimer.
- **Stretch within the challenge window:** Room-backed photo/vitals history, gallery and detail screens, and a simple trend chart. Protect the capture MVP first; implement these only after the core flow is stable.
- **Not in the baseline:** AI captions, group readings, rear-camera mode, cloud accounts/sync, diagnosis or treatment advice, and iOS. AI must never receive images if separately reconsidered.

### Success Criteria
- A working on-device flow measures pulse and breathing through SmartSpectra and saves a photo with the corresponding timestamped readings.
- Poor signal, camera permission denial, SDK errors, and first-run offline validation produce understandable recovery guidance rather than crashes.
- A release/demo package is prepared for the December 27, 2026 submission deadline: public repository and setup README without secrets, screenshots, 60–90 second demo, release APK/install instructions, and DEV post using the Round Two template and `devchallenge` and `presagechallenge` tags.

# Technical Design

### Current Implementation
The repository is empty; there are no existing modules, conventions, or implementations to extend. The proposed structure below is therefore a greenfield design based on the brief.

### Key Decisions
- Use a single-Activity Kotlin app with Jetpack Compose, Material 3, and Compose Navigation; separate Camera, Result, Gallery, and Detail routes.
- CameraX owns preview and photo capture. `VitalsRepository` isolates SmartSpectra from UI/state code and exposes readings and quality/error information. The Day 1 SDK spike must verify that the SDK supports the intended CameraX-led input path; if not, adapt the camera boundary to the SDK-supported capture integration before proceeding, while retaining the repository abstraction.
- Use ViewModels with `StateFlow` for screen/capture state, Room for optional local vitals history, MediaStore for user-visible photos, and Coil for image loading.
- Keep the SmartSpectra API key in ignored `local.properties`, expose it to app code through `BuildConfig`, and never commit it.

### Proposed Structure & Flow
- `app/src/main/java/.../MainActivity.kt` and `navigation/AppNavHost.kt`: app entry point and Compose routes.
- `feature/camera/CameraScreen.kt` and `CameraViewModel.kt`: CameraX front-camera preview, countdown, quality guidance, permissions, and capture state (`Idle → Measuring → Captured → Saved`, plus `Error`).
- `data/vitals/VitalsRepository.kt`: sole SmartSpectra adapter, returning spot-measurement readings and actionable failure/quality state; provide a fake implementation for tests/demo resilience.
- `data/photo/PhotoRepository.kt`: compose the heart-rate, breathing-rate, and timestamp badge onto the captured bitmap; persist via MediaStore and provide a shareable URI.
- `feature/result/ResultScreen.kt`: display the stamped saved image and share action.
- Stretch history files: `data/local/` for Room entities/DAO/database, `data/history/` for history access, and `feature/gallery/` for gallery, detail, and trend visualization.
- Data flow: CameraX preview/capture and SmartSpectra readings feed `CameraViewModel`; successful measurement triggers photo capture; `PhotoRepository` stamps and saves it; Result displays and shares the saved artifact. History persistence links photo URI and vitals when the stretch scope is enabled.

### Privacy & Safety
Process frames on-device. Document that SmartSpectra may contact Presage for API-key validation/model loading, handle unavailable network access gracefully, and label all readings as informational wellness measurements—not diagnosis or treatment. Do not send images to any optional AI service.

# Testing

### Validation Approach
- Add unit tests around `CameraViewModel` state transitions using a fake `VitalsRepository`, including success, poor-quality guidance, permission/error paths, and recovery to a usable state.
- Verify photo-badge formatting and timestamp/readings association, and test Room DAO/repository behavior if history is implemented.
- Run the available Gradle build and automated unit/UI tests; exercise permission-granted and denied UI states with automated tests where the project test harness supports them.
- Keep real SmartSpectra measurements, CameraX frame compatibility, varied-light performance, and gallery/share behavior on physical devices as release acceptance checks; those require device access and are not represented as automated agent-verifiable tests.

# Delivery Steps

### ! Step 1: Bootstrap the Android app and prove the SmartSpectra integration
A new app builds, protects its API key, and has a verified path to a first SmartSpectra spot measurement.
- Create the Kotlin/Compose single-Activity project structure, Material 3 theme, navigation scaffold, and required camera permission setup.
- Add the SmartSpectra Android SDK following its official integration guidance and configure ignored `local.properties` to expose the key through `BuildConfig` without committing it.
- Implement the initial `VitalsRepository` adapter and a minimal device measurement spike that obtains pulse and breathing.
- Verify whether the SDK supports CameraX-led frame input; if it does not, adjust the measurement camera boundary to its supported mode before building the full capture flow.

### ✓ Step 2: Implement the CameraX measurement and capture flow
The camera screen guides a user through a measurement and transitions safely through capture or recoverable error states.
- Add front-camera preview and capture coordination in `feature/camera/CameraScreen.kt` and `CameraViewModel.kt`.
- Implement `Idle → Measuring → Captured → Saved` plus `Error` state, hold-still countdown, and understandable lighting/stillness quality feedback.
- Connect measurement completion to photo capture and cover camera permission denial, poor signal, SDK failure, and offline/key-validation errors.
- Add fake-repository tests for the principal state transitions and failure recovery.

### ✓ Step 3: Stamp, save, display, and share captured photos
A successful capture becomes a stamped photo visible on a result screen and available in the device gallery and share sheet.
- Implement `PhotoRepository` to composite heart rate, breathing rate, and timestamp onto the captured bitmap.
- Save the stamped artifact through MediaStore and expose its URI for display and Android sharing.
- Build the Result screen with the final image and share action; verify formatting and association of readings with the saved capture in automated tests where feasible.
- Show the wellness-only disclaimer in the capture/result experience.

### ✓ Step 4: Add optional local history and trends after MVP stability
Users can browse saved VitalCam entries and view simple trends when the core capture flow is stable and schedule permits.
- Add Room entities, DAO, database, and repository for photo URI plus associated vitals and timestamp.
- Implement Gallery and Detail routes with Coil-loaded saved images.
- Add a simple pulse/breathing trend chart using Compose Canvas or a lightweight chart dependency.
- Test local persistence and empty-history behavior; defer this entire stage if it threatens MVP stability or submission readiness.

### ! Step 5: Harden the experience and prepare challenge submission assets
The app and submission materials are ready for a stable demo and the December 27, 2026 challenge deadline.
- Polish onboarding, permission guidance, low-quality/error states, wellness disclaimer, app theme/icon, and countdown accessibility; avoid medical claims.
- Run the Gradle build and available automated tests, then complete device acceptance checks across repeated captures, lighting conditions, network availability, and gallery/share behavior.
- Prepare a README with setup steps and no API key, screenshots, a 60–90 second demo video, and release APK or install instructions.
- Draft and publish the DEV post using the Round Two template with `devchallenge` and `presagechallenge` tags; verify the official deadline time zone and leave the final day for fixes and submission.