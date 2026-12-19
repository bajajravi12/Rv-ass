# RV Assistant — Native Android (Kotlin + Jetpack Compose)

Real Android application executing voice recognition (`SpeechRecognizer`), spoken replies (`TextToSpeech`), app launches, Chrome/YouTube intents, foreground app detection, and consent-gated `AccessibilityService` automation against your RV Assistant backend proxy.

## Zero API Keys in APK
No `GEMINI_API_KEY` is stored or compiled into this Android app. Configure your HTTPS server (or local Termux proxy on `http://127.0.0.1:3000`) inside **Settings → Backend Base URL**.

## Build Debug APK (GitHub Actions — Recommended)
Push this repository to GitHub and trigger **Actions → Build RV Assistant Android APK**. The workflow (`.github/workflows/android-apk.yml`) installs JDK 17, Android SDK 35, Gradle 8.9, runs `testDebugUnitTest`, builds `app-debug.apk`, and publishes it as a downloadable artifact.

## Build Locally (Android Studio or Linux/CI)
```bash
cd android
gradle testDebugUnitTest assembleDebug
```
Output APK: `android/app/build/outputs/apk/debug/app-debug.apk`.

## Required Manual Device Permissions
1. **Microphone** — Voice commands & foreground service standby.
2. **Accessibility Service (Android 13+ sideloaded APK)** — Open *App Info → 3 dots → Allow restricted settings*, then enable *Settings → Accessibility → RV Assistant Controls*.
3. **Notifications** — Required for foreground microphone service notification with Stop action.
4. **Battery Optimization** — Set to *Unrestricted* (OEMs like Xiaomi, Vivo, Samsung, and Realme may still restrict background services).

## Offline Wake Word ("Hello RV")
`RvWakeWordService.kt` provides the Android Foreground Microphone Service and `OfflineWakeWordEngine` interface without streaming idle audio to Gemini. **No wake-word model binary is bundled yet.** Attach a Sherpa-ONNX KWS or openWakeWord TFLite model to `RvWakeWordService.registeredEngine` before shipping hands-free wake detection.

## Attribution
Security masking flags (`0x81, 0x91, 0xe1, 0x12`), `allowBackup="false"`, and `VoiceBars` spring physics are adapted from `fundotinc/joyride` under the MIT License (`LICENSE`).
