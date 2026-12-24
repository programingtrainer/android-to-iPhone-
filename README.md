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
Username-based identity: pick a unique username once, then find any friend by name and message them instantly — no pairing codes. Includes a friend search screen, a chat dashboard, and (for the single admin account) a read-only user directory with account-ban controls. On first launch the app requests camera, microphone, location, media and notification permissions since this is a full messaging app (text, photos, and a foundation for voice/video). The admin screen intentionally has no way to view or trigger another user's camera, microphone or location — it only manages accounts.
