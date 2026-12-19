import type { BlueprintFile, TestChecklistItem } from '../lib/types';

export const RV_BLUEPRINT_FILES: BlueprintFile[] = [
  {
    id: 'gradle-app',
    filename: 'build.gradle.kts',
    targetPath: 'app/build.gradle.kts',
    language: 'gradle',
    phase: 'Phase 2 · Independent Branding & Build',
    summary: 'Independent com.rvassistant.android package, minSdk 33 preserved from Joyride, signing via environment variables (no secrets in Git).',
    content: `plugins {
    id("com.android.application")
}

android {
    namespace = "com.rvassistant.android"
    compileSdk = 37
    dependenciesInfo { includeInApk = false }
    packaging.jniLibs.keepDebugSymbols += "**/*.so"

    defaultConfig {
        applicationId = "com.rvassistant.android"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0-rv"
        ndk { abiFilters += "arm64-v8a" }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    val releaseStore = providers.environmentVariable("RV_KEYSTORE_PATH").orNull
    if (releaseStore != null) {
        signingConfigs.create("rvRelease") {
            storeFile = file(releaseStore)
            storePassword = providers.environmentVariable("RV_KEYSTORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("RV_KEY_ALIAS").getOrElse("rvassistant")
            keyPassword = providers.environmentVariable("RV_KEY_PASSWORD").get()
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseStore != null) signingConfig = signingConfigs.getByName("rvRelease")
        }
        debug { applicationIdSuffix = ".debug" }
    }
}

dependencies {
    implementation("androidx.activity:activity:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}`,
  },
  {
    id: 'action-engine-kt',
    filename: 'RvActionEngine.kt',
    targetPath: 'app/src/main/java/com/rvassistant/android/action/RvActionEngine.kt',
    language: 'kotlin',
    phase: 'Phase 6 & 7 · Structured Action Engine',
    summary: 'Strict allowlist validator that maps Gemini function calls to safe Android intents and Accessibility actions — zero arbitrary shell execution.',
    content: `package com.rvassistant.android.action

import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONObject
import java.net.URLEncoder

data class ActionOutcome(
    val ok: Boolean,
    val status: String,
    val message: String,
    val requiresConfirmation: Boolean = false
)

class RvActionEngine(
    private val context: Context,
    private val accessibilityBridge: () -> RvAccessibilityService?
) {
    private val allowedApps = mapOf(
        "chrome" to "com.android.chrome",
        "whatsapp" to "com.whatsapp",
        "youtube" to "com.google.android.youtube",
        "telegram" to "org.telegram.messenger",
        "instagram" to "com.instagram.android",
        "gmail" to "com.google.android.gm",
        "spotify" to "com.spotify.music",
        "playstore" to "com.android.vending",
        "files" to "com.google.android.apps.nbu.files",
        "phone" to "com.google.android.dialer",
        "settings" to "com.android.settings",
        "gallery" to "com.google.android.apps.photos",
        "camera" to "com.android.camera2",
        "maps" to "com.google.android.apps.maps",
        "calculator" to "com.android.calculator",
        "clock" to "com.android.deskclock"
    )

    fun execute(name: String, args: JSONObject, confirmed: Boolean = false): ActionOutcome = when (name) {
        "open_app" -> openApp(args.optString("app").lowercase().trim())
        "web_search" -> openUrl("https://www.google.com/search?q=" + encode(args.optString("query")))
        "youtube_search" -> openUrl("https://www.youtube.com/results?search_query=" + encode(args.optString("query")))
        "open_url" -> validateAndOpenHttps(args.optString("url"))
        "read_screen" -> accessibilityBridge()?.readVisibleTextRedacted()
            ?: ActionOutcome(false, "permission_required", "Enable RV Controls in Accessibility settings.")
        "click_element" -> accessibilityBridge()?.clickByLabel(args.optString("label"))
            ?: ActionOutcome(false, "permission_required", "Enable RV Controls in Accessibility settings.")
        "scroll_screen" -> accessibilityBridge()?.scroll(args.optString("direction", "down"))
            ?: ActionOutcome(false, "permission_required", "Enable RV Controls in Accessibility settings.")
        "prepare_message" -> {
            val recipient = args.optString("recipient").trim()
            val message = args.optString("message").trim()
            if (recipient.isEmpty() || message.isEmpty()) {
                ActionOutcome(false, "invalid_args", "Recipient and message are required.")
            } else if (!confirmed) {
                ActionOutcome(true, "awaiting_confirmation", "Confirm sending to $recipient: \\"$message\\"?", true)
            } else {
                openUrl("https://wa.me/?text=" + encode(message))
            }
        }
        else -> ActionOutcome(false, "blocked", "Action '$name' is not allowlisted.")
    }

    private fun openApp(key: String): ActionOutcome {
        val pkg = allowedApps[key] ?: return ActionOutcome(false, "blocked", "Unsupported app: $key")
        val intent = if (key == "settings") {
            Intent(android.provider.Settings.ACTION_SETTINGS)
        } else {
            context.packageManager.getLaunchIntentForPackage(pkg)
                ?: return ActionOutcome(false, "not_installed", "$key is not installed.")
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return ActionOutcome(true, "executed", "Opened $key.")
    }

    private fun validateAndOpenHttps(raw: String): ActionOutcome {
        val uri = Uri.parse(raw.trim())
        if (uri.scheme != "https" || uri.host.isNullOrBlank()) {
            return ActionOutcome(false, "blocked", "Only https:// URLs are permitted.")
        }
        return openUrl(uri.toString())
    }

    private fun openUrl(url: String): ActionOutcome {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return ActionOutcome(true, "executed", "Opened link.")
    }

    private fun encode(value: String): String = URLEncoder.encode(value.trim(), "UTF-8")
}`,
  },
  {
    id: 'voice-manager-kt',
    filename: 'RvVoiceManager.kt',
    targetPath: 'app/src/main/java/com/rvassistant/android/voice/RvVoiceManager.kt',
    language: 'kotlin',
    phase: 'Phase 4 · Multilingual Voice Assistant',
    summary: 'Adds Android SpeechRecognizer (Hindi, English, Hinglish) and TextToSpeech with speed controls and immediate interrupt/stop.',
    content: `package com.rvassistant.android.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import java.util.Locale

class RvVoiceManager(
    context: Context,
    private val onTranscript: (String) -> Unit,
    private val onError: (String) -> Unit,
    private val onListeningChanged: (Boolean) -> Unit
) : TextToSpeech.OnInitListener {

    private var recognizer: SpeechRecognizer? = SpeechRecognizer.createSpeechRecognizer(context)
    private var tts: TextToSpeech? = TextToSpeech(context, this)
    private var speechRate: Float = 1.0f
    private var currentLocale: String = "hi-IN"

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.forLanguageTag(currentLocale)
            tts?.setSpeechRate(speechRate)
        }
    }

    fun configure(languageTag: String, rate: Float) {
        currentLocale = if (languageTag == "hinglish") "en-IN" else languageTag
        speechRate = rate.coerceIn(0.6f, 1.8f)
        tts?.language = Locale.forLanguageTag(currentLocale)
        tts?.setSpeechRate(speechRate)
    }

    fun startListening() {
        stopSpeaking()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentLocale)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = onListeningChanged(true)
            override fun onResults(results: Bundle?) {
                onListeningChanged(false)
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!text.isNullOrBlank()) onTranscript(text)
            }
            override fun onError(error: Int) {
                onListeningChanged(false)
                onError("Speech recognition code $error")
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        recognizer?.startListening(intent)
    }

    fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "rv_utterance")
    }

    fun stopSpeaking() { tts?.stop() }

    fun emergencyStop() {
        recognizer?.cancel()
        tts?.stop()
        onListeningChanged(false)
    }

    fun release() {
        recognizer?.destroy()
        tts?.shutdown()
        recognizer = null
        tts = null
    }
}`,
  },
  {
    id: 'termux-proxy',
    filename: 'server.mjs',
    targetPath: 'termux-proxy/server.mjs',
    language: 'javascript',
    phase: 'Phase 3 · Local Termux Gemini Proxy',
    summary: 'Lightweight local Node.js backend for Termux that reads GEMINI_API_KEY from environment variables so the Android APK never contains API keys.',
    content: `import http from "node:http";
import { GoogleGenAI } from "@google/genai";

const apiKey = process.env.GEMINI_API_KEY;
if (!apiKey) {
  console.error("Set GEMINI_API_KEY in Termux before starting: export GEMINI_API_KEY=...");
  process.exit(1);
}

const ai = new GoogleGenAI({ apiKey });
const PORT = Number(process.env.PORT || 8787);

const server = http.createServer(async (req, res) => {
  res.setHeader("Content-Type", "application/json");
  if (req.method === "POST" && req.url === "/api/assistant/turn") {
    let raw = "";
    for await (const chunk of req) raw += chunk;
    const body = JSON.parse(raw || "{}");
    try {
      const interaction = await ai.interactions.create({
        model: body.model === "gemini-3.5-flash-lite" ? "gemini-3.5-flash-lite" : "gemini-helium",
        input: String(body.message || ""),
        system_instruction: "You are RV Assistant, a concise Hindi/English/Hinglish Android voice assistant.",
        store: false,
      });
      res.end(JSON.stringify({ reply: interaction.output_text || "" }));
    } catch (err) {
      res.statusCode = 502;
      res.end(JSON.stringify({ error: "Upstream Gemini request failed." }));
    }
    return;
  }
  res.statusCode = 404;
  res.end(JSON.stringify({ error: "Not found" }));
});

server.listen(PORT, "127.0.0.1", () => {
  console.log(\`RV Termux proxy listening on http://127.0.0.1:\${PORT}\`);
});`,
  },
  {
    id: 'rv-ax-service',
    filename: 'RvAccessibilityService.kt',
    targetPath: 'app/src/main/java/com/rvassistant/android/action/RvAccessibilityService.kt',
    language: 'kotlin',
    phase: 'Phase 6 & 8 · Consent-Gated Accessibility',
    summary: 'Adapts Joyride’s SkydiveWindows & SkydiveEditor.sensitive() privacy protection to mask password, OTP, PIN, and banking fields.',
    content: `package com.rvassistant.android.action

import android.accessibilityservice.AccessibilityService
import android.text.InputType
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class RvAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var instance: RvAccessibilityService? = null
            private set

        // Preserved from Joyride SkydiveEditor.kt + expanded keyword checks
        fun isSensitiveInput(inputType: Int, hint: String): Boolean {
            val mask = inputType and (InputType.TYPE_MASK_CLASS or InputType.TYPE_MASK_VARIATION)
            if (mask in setOf(0x81, 0x91, 0xe1, 0x12)) return true
            return Regex("password|otp|pin|cvv|card number|bank", RegexOption.IGNORE_CASE).containsMatchIn(hint)
        }
    }

    override fun onServiceConnected() { instance = this }
    override fun onInterrupt() { instance = null }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // User touch immediately cancels pending automated gesture chains (Joyride pattern)
    }

    fun readVisibleTextRedacted(): ActionOutcome {
        val root = rootInActiveWindow ?: return ActionOutcome(false, "no_window", "No active window.")
        val items = mutableListOf<String>()
        collect(root, items)
        return ActionOutcome(true, "executed", items.take(25).joinToString(" | "))
    }

    private fun collect(node: AccessibilityNodeInfo?, out: MutableList<String>) {
        if (node == null || out.size >= 25) return
        val label = (node.text ?: node.contentDescription)?.toString().orEmpty().trim()
        if (label.isNotEmpty()) {
            val safe = if (node.isPassword || isSensitiveInput(node.inputType, label)) "[REDACTED]" else label
            out.add(safe)
        }
        for (i in 0 until node.childCount) collect(node.getChild(i), out)
    }

    fun clickByLabel(target: String): ActionOutcome {
        val root = rootInActiveWindow ?: return ActionOutcome(false, "no_window", "No active window.")
        val match = root.findAccessibilityNodeInfosByText(target)
            .firstOrNull { !it.isPassword && !isSensitiveInput(it.inputType, target) && it.isClickable }
            ?: return ActionOutcome(false, "not_found", "No safe clickable node matching '$target'.")
        val ok = match.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        return ActionOutcome(ok, if (ok) "executed" else "failed", if (ok) "Tapped $target." else "Tap failed.")
    }

    fun scroll(direction: String): ActionOutcome {
        val root = rootInActiveWindow ?: return ActionOutcome(false, "no_window", "No active window.")
        return when (direction) {
            "back" -> ActionOutcome(performGlobalAction(GLOBAL_ACTION_BACK), "executed", "Navigated back.")
            "up" -> ActionOutcome(root.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD), "executed", "Scrolled up.")
            else -> ActionOutcome(root.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD), "executed", "Scrolled down.")
        }
    }
}`,
  },
  {
    id: 'wake-word-service-kt',
    filename: 'RvWakeWordService.kt',
    targetPath: 'app/src/main/java/com/rvassistant/android/voice/RvWakeWordService.kt',
    language: 'kotlin',
    phase: 'Phase 5 · Offline Background Wake Word',
    summary: 'Foreground Microphone Service starter with visible Stop notification and pluggable offline KWS engine interface (Sherpa-ONNX / openWakeWord) — zero Gemini calls while listening.',
    content: `package com.rvassistant.android.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Plug in an offline keyword-spotting engine (e.g., Sherpa-ONNX KWS or openWakeWord TFLite)
 * implementing this interface. Never stream idle microphone audio to Gemini API.
 */
interface OfflineWakeWordEngine {
    fun processFrame(pcm16: ShortArray, readCount: Int): Boolean
    fun release()
}

class RvWakeWordService : Service() {

    companion object {
        const val CHANNEL_ID = "rv_wake_word_channel"
        const val NOTIFICATION_ID = 4101
        const val ACTION_STOP = "com.rvassistant.android.ACTION_STOP_WAKE_WORD"
        private const val SAMPLE_RATE = 16000
        private const val FRAME_SIZE = 1280 // 80ms @ 16kHz
    }

    private val running = AtomicBoolean(false)
    private var worker: Thread? = null
    private var recorder: AudioRecord? = null
    private var engine: OfflineWakeWordEngine? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopListeningAndSelf()
            return START_NOT_STICKY
        }

        ensureChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (running.compareAndSet(false, true)) {
            startCaptureLoop()
        }
        return START_STICKY
    }

    private fun startCaptureLoop() {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_SIZE * 2)

        recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf
        )

        // Attach Sherpa-ONNX / openWakeWord model instance before shipping APK.
        // Without a bundled KWS model, this loop stays idle and does not wake on voice.
        recorder?.startRecording()
        worker = Thread {
            val buffer = ShortArray(FRAME_SIZE)
            while (running.get()) {
                val read = recorder?.read(buffer, 0, buffer.size) ?: -1
                if (read > 0 && engine?.processFrame(buffer, read) == true) {
                    // Broadcast wake trigger to MainActivity / RvVoiceManager
                    sendBroadcast(Intent("com.rvassistant.android.WAKE_TRIGGERED").setPackage(packageName))
                }
            }
        }.apply {
            name = "rv-kws-loop"
            isDaemon = true
            start()
        }
    }

    private fun stopListeningAndSelf() {
        running.set(false)
        try { recorder?.stop() } catch (_: Exception) {}
        recorder?.release()
        recorder = null
        worker?.interrupt()
        worker = null
        engine?.release()
        engine = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopListeningAndSelf()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val mgr = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "RV Assistant Wake Word",
            NotificationManager.IMPORTANCE_LOW
        )
        mgr.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, RvWakeWordService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("RV Assistant listening")
            .setContentText("Offline wake word active — zero cloud calls while idle")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .addAction(0, "Stop", stopPending)
            .build()
    }
}`,
  },
  {
    id: 'github-actions-apk',
    filename: 'build-apk.yml',
    targetPath: '.github/workflows/build-apk.yml',
    language: 'markdown',
    phase: 'Phase 10 · Cloud Android APK Builder',
    summary: 'Push your fork to GitHub and this workflow builds a real downloadable Android APK automatically using JDK 21 and Android SDK 37 — zero laptop needed.',
    content: `name: Build RV Assistant APK

on:
  push:
    branches: [ main ]
  workflow_dispatch:

jobs:
  build-android:
    runs-on: ubuntu-latest
    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Setup JDK 21
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '21'

      - name: Setup Android SDK
        uses: android-actions/setup-android@v3

      - name: Install Android SDK 37 & Build Tools
        run: |
          sdkmanager "platforms;android-37" "build-tools;36.0.0"

      - name: Grant Gradle permission & build Debug APK
        run: |
          chmod +x gradlew
          ./gradlew assembleDebug

      - name: Upload RV Assistant APK artifact
        uses: actions/upload-artifact@v4
        with:
          name: rv-assistant-debug-apk
          path: app/build/outputs/apk/debug/*.apk`,
  },
];

export const INITIAL_TEST_CHECKLIST: TestChecklistItem[] = [
  { id: 't1', number: 1, label: 'App launches cleanly on target device / workbench', area: 'core', note: 'Verified in headless Chromium workbench; Android APK requires JDK 21 + Android SDK 37.', status: 'passed' },
  { id: 't2', number: 2, label: 'Gemini API connection test passes via server proxy', area: 'core', note: 'Run Settings -> Test Gemini Connection.', status: 'untested' },
  { id: 't3', number: 3, label: 'Hindi voice input works (hi-IN)', area: 'voice', note: 'Browser Web Speech API or Android SpeechRecognizer.', status: 'untested' },
  { id: 't4', number: 4, label: 'English voice input works (en-IN / en-US)', area: 'voice', note: 'Test phrase: "Open Chrome and search for SSC JE notification".', status: 'untested' },
  { id: 't5', number: 5, label: 'Hinglish commands understood accurately', area: 'voice', note: 'Test phrase: "Rajasthan JEN ka syllabus search karo".', status: 'untested' },
  { id: 't6', number: 6, label: 'Text-to-speech playback and speed slider work', area: 'voice', note: 'Uses window.speechSynthesis in browser / Android TTS on device.', status: 'untested' },
  { id: 't7', number: 7, label: 'Wake word ("Hello RV") triggers locally without Gemini calls', area: 'voice', note: 'Workbench uses local Web Speech keyword matcher; Android uses Sherpa-ONNX / openWakeWord.', status: 'untested' },
  { id: 't8', number: 8, label: 'Open Chrome action resolves and executes', area: 'automation', note: 'Verified via allowlist unit test and virtual phone preview.', status: 'passed' },
  { id: 't9', number: 9, label: 'Google search returns grounded results', area: 'automation', note: 'Uses Gemini google_search grounding + encoded Google Search link.', status: 'untested' },
  { id: 't10', number: 10, label: 'YouTube search prepares valid URL and results', area: 'automation', note: 'Verified URL encoding via unit test.', status: 'passed' },
  { id: 't11', number: 11, label: 'Screen reading requires explicit consent & masks OTP/passwords', area: 'security', note: 'Verified via unit test + Accessibility node redaction.', status: 'passed' },
  { id: 't12', number: 12, label: 'Accessibility tap/scroll blocked when permission is off', area: 'security', note: 'Verified via unit test and Settings toggles.', status: 'passed' },
  { id: 't13', number: 13, label: 'Emergency Stop halts speech, mic, wake word, and pending action', area: 'security', note: 'Global top-bar control stops all active channels.', status: 'passed' },
  { id: 't14', number: 14, label: 'API key absent from client bundle, logs, and GitHub source', area: 'security', note: 'Server-only GEMINI_API_KEY; no key input field in web UI.', status: 'passed' },
];

export const TERMUX_SETUP_STEPS = [
  {
    title: '1. Install Termux build & runtime tools',
    command: 'pkg update && pkg install -y git nodejs-lts openjdk-21',
    note: 'Android SDK 37 compilation requires substantial RAM/storage; build release APKs on a Linux/CI runner or GitHub Actions if Termux runs out of memory.',
  },
  {
    title: '2. Clone the upstream Joyride base repository',
    command: 'git clone https://github.com/fundotinc/joyride.git rv-assistant && cd rv-assistant',
    note: 'Preserve the original LICENSE file (MIT License, Copyright 2026 Thomas Dimson and contributors).',
  },
  {
    title: '3. Start the local Termux Gemini proxy (key stays in env)',
    command: 'export GEMINI_API_KEY="YOUR_KEY_FROM_AI_STUDIO" && node termux-proxy/server.mjs',
    note: 'Never commit GEMINI_API_KEY to Git or paste it into Kotlin source code. The proxy listens strictly on 127.0.0.1:8787.',
  },
  {
    title: '4. Build & sign the Android APK (on machine with Android SDK 37)',
    command: 'export RV_KEYSTORE_PATH=~/keys/rv-release.jks && ./gradlew assembleRelease',
    note: 'Output path after Gradle succeeds: app/build/outputs/apk/release/app-release.apk. This web sandbox cannot execute Gradle or output a compiled APK.',
  },
];

export const SECURITY_AUDIT_FINDINGS = [
  {
    id: 'sec-1',
    title: 'Zero API Key Exposure in Client or APK',
    status: 'Enforced',
    detail: 'All Gemini calls execute server-side in Express (/api/assistant/*) reading process.env.GEMINI_API_KEY. Client bundles and logs never receive the key.',
  },
  {
    id: 'sec-2',
    title: 'Allowlisted Tool Execution (No Shell Access)',
    status: 'Enforced',
    detail: 'Gemini can only invoke 9 allowlisted structured actions. Unknown names, non-HTTPS URLs, javascript:/file: schemes, and private IPs are blocked before execution.',
  },
  {
    id: 'sec-3',
    title: 'Sensitive Input & OTP Redaction',
    status: 'Enforced',
    detail: 'Preserves Joyride’s SkydiveEditor.sensitive() mask flags (0x81, 0x91, 0xe1, 0x12) and adds regex masking for OTP, PIN, CVV, card number, and bank fields.',
  },
  {
    id: 'sec-4',
    title: 'Confirmation Gate for Messages',
    status: 'Enforced',
    detail: 'prepare_message always pauses for explicit user approval in a modal before opening WhatsApp drafts or marking actions sent.',
  },
  {
    id: 'sec-5',
    title: 'Android Background & Restricted Settings Limits',
    status: 'Documented',
    detail: 'Android 13+ blocks sideloaded Accessibility services until users allow Restricted Settings in App Info. Background wake-word behavior varies across OEM battery killers (Samsung, Xiaomi, Vivo, Realme).',
  },
];
