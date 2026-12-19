# RV Assistant (AARVI) — Native Android (Kotlin + Jetpack Compose)

Hybrid (Offline + Online) Android voice assistant preserving the original RV Assistant UI, theme, and architecture.

- **Identity:** `AARVI`
- **Wake Phrase:** `"Vini"`
- **User Address:** `Boss`
- **Languages:** Hindi, Hinglish, and English

## Hybrid Architecture
1. **Offline Local Router (`RvLocalCommandRouter` + `RvActionExecutor`):** Runs first with zero API key and zero internet:
   - Open allowlisted installed apps
   - Flashlight / Torch ON/OFF/Toggle (`CameraManager.setTorchMode`)
   - Alarm & Timer (`AlarmClock` intents)
   - Volume Up / Down / Mute / Unmute / Max / Panel (`AudioManager`)
   - Battery percentage & charging status (`BatteryManager`)
   - Local date & time
   - Media play / pause / next / previous (`AudioManager.dispatchMediaKeyEvent`)
   - Android Settings pages & Quick Settings / Wi-Fi / Mobile Data / Bluetooth panels
   - Lock screen (AccessibilityService, Android 9+) & navigation/scroll
   - Confirmation-gated call dialer (`ACTION_DIAL`) and WhatsApp draft (`wa.me`)
2. **Online Intelligence (`DirectGeminiClient` / `GeminiBackendClient`):** Used only when **Hybrid** mode is selected and internet is available (`ConnectivityManager` validated). Supports 3 encrypted API key slots (Android Keystore AES-256-GCM) with automatic 404/429/503 model & key failover.
3. **Offline Fallback:** If internet is unavailable or **Offline Only** mode is enabled, AARVI replies honestly: `"Boss, abhi internet nahi hai. Main offline mode mein hoon."`

## Zero API Keys in APK
No `GEMINI_API_KEY` is stored or compiled into this Android app or GitHub repo. Users add their own key locally inside **Settings** (encrypted via Android Keystore) or point to a backend proxy (`https://...` or local Termux proxy on `http://127.0.0.1:3000`).

## Build Debug APK (GitHub Actions — Recommended)
Push this repository to GitHub and open **Actions → Build RV Assistant Android APK** (`.github/workflows/android-apk.yml`). It installs JDK 17, Android SDK 35, Gradle 8.9, caches the Vosk `en-IN` model, runs `testDebugUnitTest assembleDebug`, and uploads:
- **Artifact name:** `rv-assistant-debug-apk`
- **Output path:** `android/app/build/outputs/apk/debug/app-debug.apk`

## APK Size Breakdown
- Without offline model/native libs: ~17 MB
- Current bundled build (`arm64-v8a` + `armeabi-v7a` + `vosk-model-small-en-in-0.4`): ~75 MB

## Offline Wake Word (`"Vini"`) — Acoustic Honesty & Custom Model Setup
Currently, `VoskWakeWordEngine.kt` uses **`vosk-model-small-en-in-0.4`** over silent 16kHz `AudioRecord` PCM (zero idle chime, zero cloud streaming) with:
- **Two-stage 20ms hotword pipeline** (`320` samples/chunk @ 16kHz):
  - *Stage 1 (Low-Power Gate):* RMS energy + zero-crossing rate (ZCR) speech filter with a **240ms circular pre-roll buffer** (12 chunks) skips heavy decoding during silence/hum/hiss without clipping `"V-"`.
  - *Stage 2 (Verification & Fast Wake-Up):* Core `"Vini"` matches trigger immediately mid-utterance; softer phonetic variants require 2 consecutive hits or final confirmation (silently discarding false noise). Supports one-shot commands (`"Vini YouTube kholo"`), instant haptic pulse, zero blocking TTS delay before listening, and fast 650–700ms endpointing.
- **Siri-style glowing screen border overlay** (`SiriEdgeBorderView`, touch-pass-through) + minimal bottom orb pill when triggered.
- **Quiet standby notification** (`IMPORTANCE_MIN`, silent, no badge, no live mic-percentage spam) — kept collapsed at the bottom of the shade as required by Android for foreground microphone services (Android 12+ also enforces the OS green mic privacy dot automatically).
- Constrained phonetic grammar strictly for `"Vini"` (`"vini"`, `"vinny"`, `"vinnie"`, `"veeni"`, `"wini"`, `"winnie"`, `"veeny"`, `"veni"`, `"bini"`, `"binny"`, `"we knee"`, `"[unk]"`).
- **Separate open-vocabulary offline command recognizer** sharing the already-loaded `Model` so commands work without internet.
- TTS self-trigger suppression + 500ms tail guard.

**Important limitation:** `vosk-model-small-en-in-0.4` is a general Indian-English model, not a dedicated acoustic model trained specifically on `"Vini"`. Noisy environments may still trigger occasional false wakes — lower the sensitivity slider in Settings if needed. Real-device accuracy has **not** been acoustically certified in CI. For dedicated custom hotword accuracy:

### Option A — Custom Sherpa-ONNX KWS Model (Recommended)
1. Install `sherpa-onnx` keyword spotter assets (encoder/decoder/joiner `.onnx` + `tokens.txt`).
2. Add your target keyword in `keywords.txt` using the model's tokenizer phones (e.g., `V I N I @Vini`).
3. Place the model files under `android/app/src/main/assets/sherpa-kws-vini/`.
4. Implement `OfflineWakeWordEngine` and assign it to `RvWakeWordService.registeredEngine`.

### Option B — Custom openWakeWord TFLite Model
1. Train a binary classifier for `"Vini"` using `openWakeWord` synthetic TTS + negative audio (~30–60 minutes on Colab).
2. Export `vini.tflite` into `android/app/src/main/assets/`.
3. Implement `OfflineWakeWordEngine` consuming 16kHz PCM frames and set `RvWakeWordService.registeredEngine`.

## Required Permissions & Known Android Limits
1. **Microphone** — Voice commands and silent foreground wake-word standby.
2. **Accessibility Service (Android 13+ sideloaded APKs)** — Open *App Info → 3 dots → Allow restricted settings*, then enable *Accessibility → RV Assistant (AARVI) Controls*.
3. **Notifications** — Required by Android for foreground microphone services with a Stop button.
4. **Display over other apps (`SYSTEM_ALERT_WINDOW`)** — Enables the top floating popup card on wake.
5. **Battery Optimization** — Set to *Unrestricted* (OEMs like Xiaomi, Vivo, Samsung, and Realme may still terminate background services). Force-stop and device reboot also stop listening until reopened.
6. **Google Play Protect Enhanced Fraud Protection:** On some devices in India, sideloaded debug APKs declaring both `BIND_ACCESSIBILITY_SERVICE` and `SYSTEM_ALERT_WINDOW` may be blocked during install without an "Install anyway" button. Use `adb install` or pause Play Protect temporarily only for your own verified build, then re-enable it.

## Attribution
Security masking flags (`0x81, 0x91, 0xe1, 0x12`), `allowBackup="false"`, and `VoiceBars` spring physics are adapted from `fundotinc/joyride` under the MIT License (`LICENSE`).
