# Nexa — Android

Native Android client for Nexa cross-platform private messaging.

## Stack
- Kotlin
- Jetpack Compose + Material 3
- Material motion and animated state transitions
- Shared REST/WebSocket contract documented in `docs/API_CONTRACT.md`

## Build
Open this repository in Android Studio and run the `app` configuration. The project uses the Gradle wrapper and targets Android 8.0+ (API 26+).

## Current phase
Premium UI foundation: animated pairing flow, one-time pairing code generation/input, and a polished conversation screen. Cloud backend integration is a separate next phase; local preview interactions are not yet real cross-device messaging.
