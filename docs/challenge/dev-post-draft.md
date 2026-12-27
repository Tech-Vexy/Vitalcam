---
title: "VitalsCam: a wellbeing diary through your camera"
published: false
tags: devchallenge, presagechallenge
---

*This is a submission for the [Presage SmartSpectra SDK Challenge: Round Two](https://dev.to/challenges/presage-2026-12-09).*

## What I Built

VitalsCam is an Android camera app with background vitals. Pulse and breathing are measured while the camera is open, photos can be taken without waiting for stable readings, and each saved photo is stamped with the latest available vitals and capture time.

## Demo

[Add the 60–90 second live-device demo video URL after recording and verifying it.]

## Code

[Add the public repository URL after publishing the repository and checking that no API key or signing secret is present.]

## How It Responds to Human Signals

VitalsCam uses the Presage SmartSpectra Android SDK for pulse and breathing. The SDK owns camera input and preview; VitalsCam shows the latest readings in a camera-info-style side panel and does not block photo capture while SmartSpectra is still measuring. Lighting/stillness guidance is shown when the SDK reports poor signal quality.

## Prize Categories

VitalsCam responds to the Best Overall Human-Sensing App prompt and enters the Best Accessibility or Wellbeing Use prize category.

## Consent and Data Handling

VitalsCam asks for Android camera permission before showing the camera. Once the camera is ready, SmartSpectra measurement runs in the background without requiring a separate start action. Raw frames are processed by SmartSpectra on-device and are not stored as video by VitalsCam. SmartSpectra aggregate session telemetry is disabled in this build; the SDK may still contact Presage for authentication, entitlement, or model-related requests. See [SmartSpectra telemetry and privacy](https://smartspectra.presagetech.com/docs/telemetry-and-privacy).

Stamped photos are saved to the device's `Pictures/VitalsCam` MediaStore collection. App-private Room history stores each photo URI with pulse/breathing values, facial expression, and timestamp. The user can share a photo through Android's chooser or delete it and its local history entry from the detail screen. VitalsCam has no accounts or backend sync; all processing — SmartSpectra measurements and on-device ML Kit face detection for auto-framing — stays on the device except for the SDK's own Presage service calls.

## Agent Session

[Optional: add a curated agent-session link if you choose to share one.]

## What I Learned / What's Next

[Replace this note with device-tested observations, limitations, and next steps. Be precise about which devices and lighting conditions were actually tested.]

---

**Before publishing:** replace both URL placeholders, attach real screenshots, record the live demo, confirm a public repository with no credentials, and verify all claims against the actual device run. The official entry deadline is December 27, 2026 at 11:59 PM PST.