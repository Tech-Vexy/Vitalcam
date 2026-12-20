---
title: "VitalCam: a wellbeing diary through your camera"
published: false
tags: devchallenge, presagechallenge
---

*This is a submission for the [Presage SmartSpectra SDK Challenge: Round Two](https://dev.to/challenges/presage-2026-12-09).*

## What I Built

VitalCam is an Android wellbeing diary that measures pulse and breathing while you take a selfie. After both readings are stable, it captures a photo, stamps the readings and capture time onto it, and saves the result for later review.

## Demo

[Add the 60–90 second live-device demo video URL after recording and verifying it.]

## Code

[Add the public repository URL after publishing the repository and checking that no API key or signing secret is present.]

## How It Responds to Human Signals

VitalCam uses the Presage SmartSpectra Android SDK for pulse and breathing. CameraX owns preview and capture; a `VitalsRepository` submits CameraX frames through SmartSpectra's custom-input API. The app waits for stable samples before taking a photo, and gives lighting/stillness guidance during the measurement.

## Prize Categories

VitalCam responds to the Best Overall Human-Sensing App prompt and enters the Best Accessibility or Wellbeing Use prize category.

## Consent and Data Handling

VitalCam asks for Android camera permission before showing the camera, and the user explicitly starts each measurement. Raw frames are submitted to SmartSpectra for on-device processing and are not stored as video by VitalCam. SmartSpectra aggregate session telemetry is disabled in this build; the SDK may still contact Presage for authentication, entitlement, or model-related requests. See [SmartSpectra telemetry and privacy](https://smartspectra.presagetech.com/docs/telemetry-and-privacy).

Stamped photos are saved to the device's `Pictures/VitalCam` MediaStore collection. App-private Room history stores each photo URI with pulse, breathing, and timestamp. The user can share a photo through Android's chooser or delete it and its local history entry from the detail screen. VitalCam has no accounts, backend sync, or optional AI caption service, and no image is sent to an AI service.

## Agent Session

[Optional: add a curated agent-session link if you choose to share one.]

## What I Learned / What's Next

[Replace this note with device-tested observations, limitations, and next steps. Be precise about which devices and lighting conditions were actually tested.]

---

**Before publishing:** replace both URL placeholders, attach real screenshots, record the live demo, confirm a public repository with no credentials, and verify all claims against the actual device run. The official entry deadline is December 27, 2026 at 11:59 PM PST.