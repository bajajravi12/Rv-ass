import type { AuditItem } from '../lib/types';

export const JOYRIDE_REPO_META = {
  repository: 'https://github.com/fundotinc/joyride',
  version: '0.1.25 (versionCode 26)',
  commit: '27703b048144f9b1b42c33e188bd7b03239a4fcb',
  license: 'MIT License — Copyright (c) 2026 Thomas Dimson and contributors',
  minSdk: 'API 33 (Android 13)',
  compileSdk: 'API 37 (Build Tools 37.0.0 / 36.0.0)',
  abi: 'arm64-v8a only',
  gradle: 'Gradle 9.6.1 · AGP 9.4.1 · Kotlin 2.3.10 · Java 17 target (JDK 21 dev)',
  originalPackage: 'inc.fun.joyride',
  targetPackage: 'com.rvassistant.android',
  maxSessionMs: 600000,
  handshakeTimeoutMs: 15000,
  holdLimitMs: 10000,
};

export const JOYRIDE_PERMISSIONS = [
  {
    name: 'android.permission.INTERNET',
    usage: 'WebRTC signaling, OAuth login, and API transport',
    rvStatus: 'Retained (Gemini API / local Termux proxy)',
  },
  {
    name: 'android.permission.ACCESS_NETWORK_STATE',
    usage: 'Monitors connectivity before starting live session',
    rvStatus: 'Retained',
  },
  {
    name: 'android.permission.RECORD_AUDIO',
    usage: 'Microphone capture for active voice session',
    rvStatus: 'Retained with explicit consent prompt',
  },
  {
    name: 'android.permission.FOREGROUND_SERVICE',
    usage: 'Base permission for persistent active session service',
    rvStatus: 'Retained',
  },
  {
    name: 'android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION',
    usage: 'Live screen capture stream during active session',
    rvStatus: 'Retained (optional, consent-gated)',
  },
  {
    name: 'android.permission.FOREGROUND_SERVICE_MICROPHONE',
    usage: 'Foreground microphone notification while listening',
    rvStatus: 'Retained (visible stop button in notification)',
  },
  {
    name: 'BIND_ACCESSIBILITY_SERVICE (SkydiveWindows)',
    usage: 'Reads focused window, performs taps, swipes, and text input',
    rvStatus: 'Replaced with strict allowlisted RvAccessibilityService',
  },
  {
    name: 'BIND_QUICK_SETTINGS_TILE (StartTile)',
    usage: 'One-tap Quick Settings toggle tile to start/stop assistant',
    rvStatus: 'Preserved & rebranded to RV Assistant',
  },
];

export const JOYRIDE_DEPENDENCIES = [
  { coord: 'androidx.activity:activity:1.13.0', role: 'ComponentActivity, permission launchers, edge-to-edge UI', status: 'Keep' },
  { coord: 'androidx.browser:browser:1.10.0', role: 'Custom Tabs for OpenAI PKCE login flow', status: 'Remove after dropping ChatLogin' },
  { coord: 'io.github.dokar3:quickjs-kt-android:1.0.3', role: 'Sandboxed QuickJS runtime for kernel/runtime/skydive/*.mjs', status: 'Replace with native Kotlin RvActionEngine' },
  { coord: 'org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2', role: 'Async coroutines and dispatcher orchestration', status: 'Keep' },
  { coord: 'io.github.webrtc-sdk:android:150.7871.10', role: 'OpenAI Skydive real-time WebRTC audio/video stream', status: 'Optional (replace with Gemini HTTP/Live SDK)' },
  { coord: 'junit:junit:4.13.2 + org.json:json:20250517', role: 'JVM unit tests', status: 'Keep' },
];

export const JOYRIDE_AUDIT_ITEMS: AuditItem[] = [
  {
    id: 'voice-bars',
    category: 'voice',
    component: 'VoiceBars & VoiceSpectrum',
    path: 'kernel/service/src/inc/fun/joyride/skydive/VoiceBars.kt',
    originalBehavior:
      'Critically damped 5-band spring physics (SPRING_TIME_MS = 52f) paired with VoiceSpectrum.java FFT bands. Pure UI visualization — no built-in Android SpeechRecognizer or TextToSpeech.',
    disposition: 'preserve',
    rvAssistantPlan:
      'Preserve the exact spring damping math for RV Assistant microphone visualizers (already ported to this workbench).',
    severity: 'info',
  },
  {
    id: 'voice-stt-tts',
    category: 'voice',
    component: 'STT / TTS Pipeline',
    path: 'Missing in Joyride (handled remotely via WebRTC audio)',
    originalBehavior:
      'Joyride streams raw mic audio over WebRTC (JavaAudioDeviceModule) to OpenAI Skydive and plays remote audio back. There is zero local SpeechRecognizer, TextToSpeech, or Hindi/Hinglish config.',
    disposition: 'add',
    rvAssistantPlan:
      'Add Android SpeechRecognizer (hi-IN, en-IN, en-US) and TextToSpeech with configurable speech rate, interrupt/stop control, and continuous session restart.',
    severity: 'warning',
  },
  {
    id: 'wake-word',
    category: 'voice',
    component: 'Offline Wake-Word Detection',
    path: 'Missing in Joyride',
    originalBehavior:
      'No wake-word engine exists. Sessions start manually via MainActivity, Quick Settings tile (StartTile.kt), or Home Screen widget (StartWidget.kt).',
    disposition: 'add',
    rvAssistantPlan:
      'Add pluggable offline wake-word interface (default "Hello RV") using openWakeWord / Porcupine / Sherpa-ONNX KWS inside a foreground microphone service. Never poll Gemini API for wake word.',
    severity: 'warning',
  },
  {
    id: 'ax-windows',
    category: 'automation',
    component: 'SkydiveWindows Accessibility Service',
    path: 'kernel/service/src/inc/fun/joyride/skydive/SkydiveWindows.kt',
    originalBehavior:
      'Tracks active/focused windows, exposes AccessibilityService InputMethod binding, dismisses end-session pill, and listens to TYPE_TOUCH_INTERACTION_START to let the user interrupt automation immediately.',
    disposition: 'preserve',
    rvAssistantPlan:
      'Preserve interrupt-on-user-touch and window lifecycle cleanup. Rebrand service label to "RV Controls" and restrict actions to explicit Gemini tool calls.',
    severity: 'info',
  },
  {
    id: 'ax-editor',
    category: 'automation',
    component: 'SkydiveEditor Sensitive Input Guard',
    path: 'kernel/service/src/inc/fun/joyride/skydive/SkydiveEditor.kt',
    originalBehavior:
      'Explicitly blocks password variations (0x81, 0x91, 0xe1, 0x12), verifies node windowId/packageName, avoids clipboard usage, and stops Tab/Enter from submitting Send/Go/Done unexpectedly.',
    disposition: 'preserve',
    rvAssistantPlan:
      'Keep and expand sensitive-field detection to also mask OTP, PIN, CVV, card numbers, and banking inputs before sending screen text to Gemini.',
    severity: 'info',
  },
  {
    id: 'ax-gesture',
    category: 'automation',
    component: 'SkydiveGesture & QuickJS Runtime',
    path: 'kernel/service/src/inc/fun/joyride/skydive/SkydiveGesture.kt + kernel/runtime/skydive/commands.mjs',
    originalBehavior:
      'Dispatches low-level pointer/coordinate strokes decoded via sandboxed QuickJS engine (10s max hold from timing.json). Designed for pixel-based desktop commands rather than structured app intents.',
    disposition: 'replace',
    rvAssistantPlan:
      'Replace coordinate-only desktop wire protocol with strict Kotlin Action Allowlist (open_app, web_search, youtube_search, open_url, read_screen, click_element, scroll_screen, summarize_page, prepare_message). Keep gesture fallback for approved UI node taps.',
    severity: 'warning',
  },
  {
    id: 'screen-capture',
    category: 'automation',
    component: 'SkydiveVideo MediaProjection',
    path: 'kernel/service/src/inc/fun/joyride/skydive/SkydiveVideo.kt',
    originalBehavior:
      'Captures screen via ScreenCapturerAndroid scaled to 540px short edge, max 30 FPS, 1.5 Mbps H.264, embedding STIME v3 SEI NTP timestamps for OpenAI WebRTC frame alignment.',
    disposition: 'replace',
    rvAssistantPlan:
      'Eliminate continuous 30 FPS H.264 streaming. Read structured Accessibility node trees on demand only after explicit user consent, cutting bandwidth, battery drain, and unintended visual exposure.',
    severity: 'info',
  },
  {
    id: 'auth-openai',
    category: 'auth',
    component: 'ChatLogin PKCE OAuth',
    path: 'app/src/main/java/inc/fun/joyride/ChatLogin.kt',
    originalBehavior:
      'Uses hardcoded public client ID app_EMoamEEZ73f0CkXaXp7hrann against https://auth.openai.com/oauth/authorize with localhost callback http://127.0.0.1:1455/auth/callback and AES-GCM AndroidKeyStore storage.',
    disposition: 'remove',
    rvAssistantPlan:
      'Remove OpenAI ChatGPT OAuth flow and ChatCredentials entitlement checks entirely. Reuse AndroidKeyStore AES-GCM pattern only if storing a local backend URL/token.',
    severity: 'critical',
  },
  {
    id: 'signaling-openai',
    category: 'auth',
    component: 'SkydiveSignaling Endpoint',
    path: 'kernel/service/src/inc/fun/joyride/skydive/SkydiveSignaling.java',
    originalBehavior:
      'Sends WebRTC SDP offer directly via POST to https://chatgpt.com/realtime/sd requiring a ChatGPT Pro Skydive entitlement (blocked in EU/UK/CH).',
    disposition: 'replace',
    rvAssistantPlan:
      'Replace with HTTPS POST calls to a private backend or local Termux proxy (http://127.0.0.1:8787/api/assistant/turn) that holds GEMINI_API_KEY in an environment variable.',
    severity: 'critical',
  },
  {
    id: 'foreground-timeout',
    category: 'build',
    component: 'SkydiveForeground Service',
    path: 'kernel/service/src/inc/fun/joyride/skydive/SkydiveForeground.kt',
    originalBehavior:
      'Runs foregroundServiceType="mediaProjection|microphone" with visible Stop notification and automatic 10-minute session cap (skydiveCallMs = 600000).',
    disposition: 'preserve',
    rvAssistantPlan:
      'Retain visible foreground service notification with one-tap Emergency Stop and configurable session timeout.',
    severity: 'info',
  },
  {
    id: 'security-manifest',
    category: 'security',
    component: 'Manifest Hardening & Backup',
    path: 'app/src/main/AndroidManifest.xml',
    originalBehavior:
      'Sets android:allowBackup="false", android:usesCleartextTraffic="false", and minimal permissions. Keeps MIT license and third-party nos-setup.txt notice.',
    disposition: 'preserve',
    rvAssistantPlan:
      'Preserve allowBackup=false and cleartext blocking. For local Termux proxy testing, add an explicit debug-only network_security_config permitting only 127.0.0.1 — never global cleartext.',
    severity: 'warning',
  },
  {
    id: 'security-branding',
    category: 'security',
    component: 'Branding, Package & Attribution',
    path: 'app/build.gradle.kts + app/src/main/res/values/strings.xml',
    originalBehavior:
      'Hardcodes namespace inc.fun.joyride, Joyride branding, OpenAI Skydive copy, and SKYDROID_STORE release signing env var (skydroid alias).',
    disposition: 'replace',
    rvAssistantPlan:
      'Rename package to com.rvassistant.android, update app_name to RV Assistant, create RV signing keystore env vars, and preserve original MIT License copyright notice in app/src/main/assets/licenses/.',
    severity: 'info',
  },
];

export const WAKE_WORD_ENGINES = [
  {
    engine: 'openWakeWord (ONNX / TFLite)',
    license: 'Apache 2.0',
    cost: 'Free / Open Source',
    androidSupport: 'ARM64 Android 9+ via TFLite / ONNX Runtime',
    customPhrase: 'Yes — train custom "Hello RV" model in Colab (~1 hr)',
    battery: 'Low (~1–2% per hr on CPU)',
    recommendation: 'Recommended for independent open-source APK',
  },
  {
    engine: 'Sherpa-ONNX Keyword Spotter',
    license: 'Apache 2.0',
    cost: 'Free / Open Source',
    androidSupport: 'ARM64 Android 8+ (offline Zipformer KWS)',
    customPhrase: 'Yes — configure "HELLO RV" token list without retraining',
    battery: 'Low (~1.5–3% per hr)',
    recommendation: 'Fastest setup for multilingual / Hinglish wake words',
  },
  {
    engine: 'Picovoice Porcupine',
    license: 'Proprietary SDK',
    cost: 'Free tier (requires AccessKey) / Paid commercial',
    androidSupport: 'Mature ARM64 Android SDK',
    customPhrase: 'Yes — via Picovoice Console',
    battery: 'Very low (<1% per hr)',
    recommendation: 'Avoid if strictly zero external keys / pure FOSS required',
  },
  {
    engine: 'Browser Web Speech Keyword Matcher',
    license: 'Web Standard (Browser Engine)',
    cost: 'Free (uses device/browser speech service)',
    androidSupport: 'Works in this web workbench preview; not true offline background KWS',
    customPhrase: 'Yes — live matching on "Hello RV" / "हेलो आरवी"',
    battery: 'Medium (active recognition stream)',
    recommendation: 'Used in this web workbench only — NOT for Android background mode',
  },
];
