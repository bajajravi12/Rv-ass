package com.rvassistant.android.voice

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.rvassistant.android.MainActivity
import com.rvassistant.android.automation.RvAccessibilityService
import com.rvassistant.android.automation.RvActionExecutor
import com.rvassistant.android.data.DirectGeminiClient
import com.rvassistant.android.data.GeminiBackendClient
import com.rvassistant.android.data.SecureKeyStore
import com.rvassistant.android.data.SettingsRepository
import com.rvassistant.android.model.ConnectionMode
import com.rvassistant.android.security.RvSecurityPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Contract for plugging in an offline keyword-spotting engine (e.g., Sherpa-ONNX KWS
 * or openWakeWord TFLite). Idle microphone audio is never sent to Gemini.
 */
interface OfflineWakeWordEngine {
    val name: String
    fun processFrame(pcm16: ShortArray, readCount: Int): Boolean
    fun release()
}

/**
 * Background Foreground Microphone Service for "Hello RV" / "Hey RV" / "RV" wake detection.
 * - Uses OfflineWakeWordEngine (AudioRecord) when registered.
 * - Otherwise runs a native Android SpeechRecognizer wake-word loop (paused automatically
 *   whenever the foreground app mic is active) and displays a Hey-Google-style floating
 *   popup overlay when triggered (or a high-priority heads-up notification if overlay
 *   permission is not yet granted).
 */
class RvWakeWordService : Service(), TextToSpeech.OnInitListener {

    companion object {
        const val CHANNEL_ID = "rv_wake_word_channel"
        const val POPUP_CHANNEL_ID = "rv_wake_popup_channel"
        const val NOTIFICATION_ID = 4101
        const val POPUP_NOTIFICATION_ID = 4102

        const val ACTION_STOP = "com.rvassistant.android.ACTION_STOP_WAKE_WORD"
        const val ACTION_PAUSE = "com.rvassistant.android.ACTION_PAUSE_WAKE_WORD"
        const val ACTION_RESUME = "com.rvassistant.android.ACTION_RESUME_WAKE_WORD"
        const val ACTION_WAKE_TRIGGERED = "com.rvassistant.android.WAKE_TRIGGERED"
        const val EXTRA_WAKE_REMAINDER = "extra_wake_remainder"

        private const val SAMPLE_RATE = 16000
        private const val FRAME_SIZE = 1280 // 80ms frame @ 16kHz

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _engineStatus = MutableStateFlow("Waiting for microphone permission")
        val engineStatus: StateFlow<String> = _engineStatus.asStateFlow()

        @Volatile
        var registeredEngine: OfflineWakeWordEngine? = null

        @Volatile
        var wakePhrase: String = "Hello RV"

        @Volatile
        var wakeSensitivity: Float = 0.7f
    }

    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private val handlingCommand = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var worker: Thread? = null
    private var recorder: AudioRecord? = null
    private var wakeRecognizer: SpeechRecognizer? = null
    private var commandRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var overlay: RvAssistantOverlay? = null

    private lateinit var settingsRepo: SettingsRepository
    private lateinit var keyStore: SecureKeyStore
    private lateinit var directClient: DirectGeminiClient
    private lateinit var backendClient: GeminiBackendClient
    private lateinit var actionExecutor: RvActionExecutor

    private var restartRunnable: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        settingsRepo = SettingsRepository(applicationContext)
        keyStore = SecureKeyStore(applicationContext)
        directClient = DirectGeminiClient()
        backendClient = GeminiBackendClient()
        actionExecutor = RvActionExecutor(applicationContext, backendClient, directClient)
        tts = TextToSpeech(applicationContext, this)
        overlay = RvAssistantOverlay(
            context = applicationContext,
            onOpenApp = { openMainActivity() },
            onDismiss = { cancelActiveCommandAndResume() }
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            tts?.language = Locale.forLanguageTag("en-IN")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopServiceAndCleanup()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                paused.set(true)
                cancelPendingRestart()
                mainHandler.post { runCatching { wakeRecognizer?.cancel() } }
                if (running.get()) {
                    _engineStatus.value = "Paused while microphone is active"
                }
                return START_STICKY
            }
            ACTION_RESUME -> {
                paused.set(false)
                if (running.get() && !handlingCommand.get() && registeredEngine == null) {
                    _engineStatus.value = "Listening in background for \"$wakePhrase\" / \"RV\""
                    scheduleWakeRestart(400L)
                }
                return START_STICKY
            }
        }

        val micGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!micGranted) {
            _engineStatus.value = "Microphone permission required for wake word"
            stopSelf()
            return START_NOT_STICKY
        }

        ensureChannels()
        val engine = registeredEngine
        val statusText = when {
            engine != null -> "Offline engine active: ${engine.name}"
            SpeechRecognizer.isRecognitionAvailable(this) ->
                "Active in background — say \"$wakePhrase\" or \"RV\""
            else -> "SpeechRecognizer unavailable on this device"
        }
        _engineStatus.value = statusText

        val notification = buildForegroundNotification(statusText)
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
            _isRunning.value = true
            paused.set(false)
            if (engine != null) {
                startOfflineAudioLoop(engine)
            } else if (SpeechRecognizer.isRecognitionAvailable(this)) {
                scheduleWakeRestart(250L)
            }
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startOfflineAudioLoop(engine: OfflineWakeWordEngine) {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_SIZE * 2)

        val audioRecord = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf
        )
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            _engineStatus.value = "AudioRecord failed to initialize (microphone busy)."
            audioRecord.release()
            stopServiceAndCleanup()
            return
        }

        recorder = audioRecord
        audioRecord.startRecording()
        worker = Thread {
            val frame = ShortArray(FRAME_SIZE)
            while (running.get() && !Thread.currentThread().isInterrupted) {
                val read = audioRecord.read(frame, 0, frame.size)
                if (read > 0 && !paused.get() && !handlingCommand.get() && engine.processFrame(frame, read)) {
                    mainHandler.post { onWakePhraseDetected("") }
                }
            }
        }.apply {
            name = "rv-offline-kws"
            isDaemon = true
            start()
        }
    }

    private fun scheduleWakeRestart(delayMs: Long) {
        cancelPendingRestart()
        if (!running.get() || paused.get() || handlingCommand.get() || registeredEngine != null) return
        val r = Runnable { startSpeechWakeCycle() }
        restartRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun cancelPendingRestart() {
        restartRunnable?.let { mainHandler.removeCallbacks(it) }
        restartRunnable = null
    }

    private fun startSpeechWakeCycle() {
        if (!running.get() || paused.get() || handlingCommand.get() || registeredEngine != null) return

        val sr = wakeRecognizer ?: runCatching {
            SpeechRecognizer.createSpeechRecognizer(applicationContext)
        }.getOrNull().also { wakeRecognizer = it }

        if (sr == null) {
            _engineStatus.value = "SpeechRecognizer unavailable on this device"
            return
        }

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _engineStatus.value = "Listening in background for \"$wakePhrase\" / \"RV\""
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (!running.get() || paused.get() || handlingCommand.get()) return
                val backoffMs = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 400L
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1500L
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 2500L
                    SpeechRecognizer.ERROR_AUDIO -> 1800L
                    else -> 1200L
                }
                scheduleWakeRestart(backoffMs)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (text.isEmpty() || handlingCommand.get()) return
                val match = RvSecurityPolicy.matchWakeWord(text, wakePhrase, wakeSensitivity)
                if (match.matched && match.remainder.length < 3) {
                    // Wait slightly for final results so same-breath commands are captured
                }
            }

            override fun onResults(results: Bundle?) {
                if (!running.get() || paused.get() || handlingCommand.get()) return
                val candidates = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                for (phrase in candidates) {
                    val match = RvSecurityPolicy.matchWakeWord(phrase, wakePhrase, wakeSensitivity)
                    if (match.matched) {
                        onWakePhraseDetected(match.remainder)
                        return
                    }
                }
                scheduleWakeRestart(450L)
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }

        runCatching { sr.startListening(intent) }.onFailure {
            scheduleWakeRestart(1800L)
        }
    }

    private fun onWakePhraseDetected(remainderCommand: String) {
        if (!handlingCommand.compareAndSet(false, true)) return
        cancelPendingRestart()
        runCatching { wakeRecognizer?.cancel() }

        // Notify foreground UI if open
        sendBroadcast(
            Intent(ACTION_WAKE_TRIGGERED)
                .setPackage(packageName)
                .putExtra(EXTRA_WAKE_REMAINDER, remainderCommand)
        )

        val ov = overlay
        val usingOverlay = ov?.canShow() == true
        if (usingOverlay) {
            val msg = if (remainderCommand.isNotBlank()) {
                "\"$remainderCommand\""
            } else {
                "Haan, batao kya karna hai?"
            }
            ov?.show(title = "RV Assistant · Listening", message = msg, isActiveListening = true)
        } else {
            showHeadsUpPopupNotification(
                if (remainderCommand.isNotBlank()) "Running: $remainderCommand" else "Haan, batao kya karna hai?"
            )
        }

        if (remainderCommand.isNotBlank()) {
            executeBackgroundCommand(remainderCommand, usingOverlay)
        } else {
            serviceScope.launch {
                val settings = settingsRepo.settingsFlow.first()
                if (settings.autoSpeak && ttsReady) {
                    speakAndThen("Haan, batao kya karna hai?", settings.language.speechLocale, settings.speechRate) {
                        mainHandler.post { listenForPopupCommand(settings.language.speechLocale, usingOverlay) }
                    }
                } else {
                    listenForPopupCommand(settings.language.speechLocale, usingOverlay)
                }
            }
        }
    }

    private fun listenForPopupCommand(localeTag: String, usingOverlay: Boolean) {
        if (!running.get() || !handlingCommand.get()) return
        val sr = commandRecognizer ?: runCatching {
            SpeechRecognizer.createSpeechRecognizer(applicationContext)
        }.getOrNull().also { commandRecognizer = it }

        if (sr == null) {
            finishPopupTurn("Speech recognizer unavailable.", usingOverlay, 2800L)
            return
        }

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (usingOverlay) {
                    overlay?.show("RV Assistant · Listening", "Speak your command...", isActiveListening = true)
                }
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (partial.isNotBlank() && usingOverlay) {
                    overlay?.show("RV Assistant · Listening", partial, isActiveListening = true)
                }
            }

            override fun onResults(results: Bundle?) {
                val command = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                if (command.isBlank()) {
                    finishPopupTurn("Kuch sunai nahi diya.", usingOverlay, 2200L)
                } else {
                    executeBackgroundCommand(command, usingOverlay)
                }
            }

            override fun onError(error: Int) {
                finishPopupTurn("Sun nahi paya — phir se bolo.", usingOverlay, 2200L)
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
        }
        runCatching { sr.startListening(intent) }.onFailure {
            finishPopupTurn("Could not start microphone.", usingOverlay, 2500L)
        }
    }

    private fun executeBackgroundCommand(command: String, usingOverlay: Boolean) {
        if (usingOverlay) {
            overlay?.show("RV Assistant · Thinking", command, isActiveListening = true)
        }
        serviceScope.launch {
            val activeSettings = settingsRepo.settingsFlow.first()
            val modelId = activeSettings.effectiveModelId()
            val apiKey = if (activeSettings.connectionMode == ConnectionMode.DIRECT_KEY) {
                keyStore.getApiKey()
            } else {
                ""
            }
            val screenCtx = RvAccessibilityService.instance?.let { ax ->
                val (pkg, label) = ax.getForegroundAppLabel()
                "Foreground app: $label ($pkg)."
            } ?: "AccessibilityService not connected."

            val turn = if (activeSettings.connectionMode == ConnectionMode.DIRECT_KEY) {
                directClient.sendTurn(
                    apiKey = apiKey,
                    message = command,
                    modelId = modelId,
                    languageCode = activeSettings.language.code,
                    screenContext = screenCtx,
                    history = emptyList()
                )
            } else {
                backendClient.sendTurn(
                    baseUrl = activeSettings.backendBaseUrl,
                    message = command,
                    modelId = modelId,
                    languageCode = activeSettings.language.code,
                    screenContext = screenCtx,
                    history = emptyList()
                )
            }

            if (!turn.ok) {
                val errMsg = turn.error ?: "Could not reach Gemini."
                finishPopupTurn(errMsg, usingOverlay, 4500L)
                return@launch
            }

            if (!turn.resolvedModel.isNullOrBlank() &&
                activeSettings.connectionMode == ConnectionMode.DIRECT_KEY &&
                turn.resolvedModel != activeSettings.customDirectModelId
            ) {
                settingsRepo.update { it.copy(customDirectModelId = turn.resolvedModel) }
            }

            val spokenParts = mutableListOf<String>()
            var needsOpenApp = false
            for (call in turn.toolCalls) {
                val outcome = actionExecutor.execute(call, activeSettings, apiKey)
                if (outcome.speechText.isNotBlank()) spokenParts.add(outcome.speechText)
                if (outcome.requiresConfirmation != null) needsOpenApp = true
            }

            val reply = when {
                turn.reply.isNotBlank() -> turn.reply
                spokenParts.isNotEmpty() -> spokenParts.joinToString(" ")
                else -> "Done."
            }

            if (activeSettings.autoSpeak && ttsReady) {
                tts?.language = Locale.forLanguageTag(activeSettings.language.speechLocale)
                tts?.setSpeechRate(activeSettings.speechRate)
                tts?.speak(reply.replace(Regex("https?://\\S+"), ""), TextToSpeech.QUEUE_FLUSH, null, "rv_bg_${System.currentTimeMillis()}")
            }

            if (needsOpenApp) {
                openMainActivity()
            }
            finishPopupTurn(reply, usingOverlay, 4800L)
        }
    }

    private fun finishPopupTurn(message: String, usingOverlay: Boolean, holdMs: Long) {
        if (usingOverlay) {
            overlay?.show("RV Assistant", message, isActiveListening = false, autoHideMs = holdMs)
        } else {
            showHeadsUpPopupNotification(message)
        }
        mainHandler.postDelayed({
            handlingCommand.set(false)
            if (running.get() && !paused.get() && registeredEngine == null) {
                scheduleWakeRestart(600L)
            }
        }, holdMs.coerceAtMost(2500L))
    }

    private fun speakAndThen(text: String, localeTag: String, rate: Float, after: () -> Unit) {
        val engine = tts ?: run {
            after()
            return
        }
        val uttId = "rv_wake_${System.currentTimeMillis()}"
        engine.language = Locale.forLanguageTag(localeTag)
        engine.setSpeechRate(rate)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                if (utteranceId == uttId) after()
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == uttId) after()
            }
        })
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, uttId)
    }

    private fun cancelActiveCommandAndResume() {
        runCatching { commandRecognizer?.cancel() }
        runCatching { tts?.stop() }
        handlingCommand.set(false)
        if (running.get() && !paused.get() && registeredEngine == null) {
            scheduleWakeRestart(600L)
        }
    }

    private fun openMainActivity() {
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { startActivity(launch) }
    }

    private fun stopServiceAndCleanup() {
        running.set(false)
        paused.set(false)
        handlingCommand.set(false)
        _isRunning.value = false
        _engineStatus.value = "Wake word stopped"
        cancelPendingRestart()
        overlay?.hide()
        mainHandler.post {
            runCatching { wakeRecognizer?.destroy() }
            runCatching { commandRecognizer?.destroy() }
            wakeRecognizer = null
            commandRecognizer = null
        }
        runCatching { recorder?.stop() }
        recorder?.release()
        recorder = null
        worker?.interrupt()
        worker = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopServiceAndCleanup()
        runCatching { tts?.shutdown() }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureChannels() {
        val mgr = getSystemService(NotificationManager::class.java)
        val fgChannel = NotificationChannel(
            CHANNEL_ID,
            "RV Assistant Background Standby",
            NotificationManager.IMPORTANCE_LOW
        )
        val popupChannel = NotificationChannel(
            POPUP_CHANNEL_ID,
            "RV Assistant Wake Popup",
            NotificationManager.IMPORTANCE_HIGH
        )
        mgr.createNotificationChannel(fgChannel)
        mgr.createNotificationChannel(popupChannel)
    }

    private fun buildForegroundNotification(text: String): Notification {
        val stopIntent = Intent(this, RvWakeWordService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openPending = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("RV Assistant")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openPending)
            .setOngoing(true)
            .addAction(0, "Stop", stopPending)
            .build()
    }

    private fun showHeadsUpPopupNotification(text: String) {
        val mgr = getSystemService(NotificationManager::class.java)
        val openPending = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, POPUP_CHANNEL_ID)
            .setContentTitle("RV Assistant")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .build()
        runCatching { mgr.notify(POPUP_NOTIFICATION_ID, notif) }
    }
}
