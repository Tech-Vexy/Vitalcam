# Repository Instructions

## Builds and Tests

- **Never run builds locally.** Do not run `./gradlew`, Gradle tasks, or local JDK/compiler builds on this machine.
- All builds, unit tests (`./gradlew testDebugUnitTest`), and release APK builds (`./gradlew assembleRelease`) are run in GitHub Actions CI via `.github/workflows/android-apk.yml`.
- Carefully review imports, Kotlin types, method signatures, and tests before pushing so CI succeeds on the first try.

## SmartSpectra SDK Reference

- Use `~/smartspectra-example` as the reference for SmartSpectra SDK (3.5.0) APIs, lifecycle handling, error codes, and metric extraction (`breathingMetrics`, `cardioMetrics`, `faceMetrics`).
