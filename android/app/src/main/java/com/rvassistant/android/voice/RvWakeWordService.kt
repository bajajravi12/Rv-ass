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
import com.rvassistant.android.automation.RvLocalCommandRouter
import com.rvassistant.android.data.DirectGeminiClient
import com.rvassistant.android.data.GeminiBackendClient
import com.rvassistant.android.data.SecureKeyStore
import com.rvassistant.android.data.SettingsRepository
import com.rvassistant.android.model.ConnectionMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Contract for plugging in an offline keyword-spotting engine (e.g., Vosk, Sherpa-ONNX,
 * or openWakeWord). Idle microphone audio stays 100% on-device and never triggers system beeps.
 */
interface OfflineWakeWordEngine {
    val name: String
    fun processFrame(pcm16: ShortArray, readCount: Int): Boolean
    fun release()
}

/**
 * Silent always-on Foreground Microphone Service for "Hello RV" / "Hey RV" / "RV" wake detection.
 * Uses AudioRecord + Vosk offline keyword spotting (ZERO SpeechRecognizer loop, ZERO mic on/off chime).
 * Only opens SpeechRecognizer ONCE after the wake word fires to capture the user's command.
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
        const val ACTION_SUMMON_POPUP = "com.rvassistant.android.ACTION_SUMMON_POPUP"
        const val ACTION_WAKE_TRIGGERED = "com.rvassistant.android.WAKE_TRIGGERED"
        const val EXTRA_WAKE_REMAINDER = "extra_wake_remainder"

        private const val SAMPLE_RATE = 16000
        private const val FRAME_SIZE = 1600 // 100ms frame @ 16kHz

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
    private val loadingEngine = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var activeEngine: OfflineWakeWordEngine? = null
    private var ownedEngine = false
    private var worker: Thread? = null
    private var recorder: AudioRecord? = null
    private var commandRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var overlay: RvAssistantOverlay? = null

    private lateinit var settingsRepo: SettingsRepository
    private lateinit var keyStore: SecureKeyStore
    private lateinit var directClient: DirectGeminiClient
    private lateinit var backendClient: GeminiBackendClient
    private lateinit var actionExecutor: RvActionExecutor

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
                stopOfflineAudioLoop()
                if (running.get()) {
                    _engineStatus.value = "Paused while microphone is active"
                }
                return START_STICKY
            }
            ACTION_RESUME -> {
                paused.set(false)
                if (running.get() && !handlingCommand.get()) {
                    ensureEngineAndStartAudioLoop()
                }
                return START_STICKY
            }
            ACTION_SUMMON_POPUP -> {
                ensureChannels()
                val notif = buildForegroundNotification("RV Assistant popup active")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notif,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notif)
                }
                running.set(true)
                _isRunning.value = true
                mainHandler.post { onWakePhraseDetected() }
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
        val initialStatus = "Starting silent offline wake engine..."
        _engineStatus.value = initialStatus
        val notification = buildForegroundNotification(initialStatus)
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
            ensureEngineAndStartAudioLoop()
        } else if (!paused.get() && !handlingCommand.get() && worker == null) {
            ensureEngineAndStartAudioLoop()
        }
        return START_STICKY
    }

    private fun ensureEngineAndStartAudioLoop() {
        if (!running.get() || paused.get() || handlingCommand.get()) return

        val existing = registeredEngine ?: activeEngine
        if (existing != null) {
            activeEngine = existing
            startOfflineAudioLoop(existing)
            return
        }

        if (!loadingEngine.compareAndSet(false, true)) return
        serviceScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                VoskWakeWordEngine.loadOrCreate(applicationContext) { progress ->
                    _engineStatus.value = progress
                    updateForegroundNotification(progress)
                }
            }
            loadingEngine.set(false)

            if (!running.get()) {
                loaded.getOrNull()?.release()
                return@launch
            }

            loaded.onSuccess { voskEngine ->
                voskEngine.onDebugHearing = { rmsPct, heard ->
                    if (running.get() && !paused.get() && !handlingCommand.get()) {
                        val heardLabel = if (heard.isNotBlank()) " · Heard: \"$heard\"" else ""
                        _engineStatus.value = "Mic OK (${rmsPct}%)$heardLabel"
                    }
                }
                activeEngine = voskEngine
                ownedEngine = true
                val msg = "Silent wake active — say \"Hello RV\" or \"Hey RV\""
                _engineStatus.value = msg
                updateForegroundNotification(msg)
                if (!paused.get() && !handlingCommand.get()) {
                    startOfflineAudioLoop(voskEngine)
                }
            }.onFailure { err ->
                val msg = "Wake engine failed to load: ${err.message ?: "unknown error"}. Check internet once or rebuild APK."
                _engineStatus.value = msg
                updateForegroundNotification(msg)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startOfflineAudioLoop(engine: OfflineWakeWordEngine) {
        if (!running.get() || paused.get() || handlingCommand.get()) return
        if (worker != null) return

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_SIZE * 4)

        val audioRecord = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf
            )
        }.getOrNull()

        if (audioRecord == null || audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            _engineStatus.value = "AudioRecord unavailable (microphone busy by another app)."
            runCatching { audioRecord?.release() }
            return
        }

        if (engine is VoskWakeWordEngine) {
            engine.resetState()
        }

        recorder = audioRecord
        val started = runCatching { audioRecord.startRecording() }.isSuccess
        if (!started) {
            _engineStatus.value = "Could not start silent microphone listening."
            runCatching { audioRecord.release() }
            recorder = null
            return
        }

        val readyMsg = "Silent wake active — say \"Hello RV\" or \"Hey RV\""
        _engineStatus.value = readyMsg
        updateForegroundNotification(readyMsg)

        worker = Thread {
            val frame = ShortArray(FRAME_SIZE)
            while (running.get() && !paused.get() && !handlingCommand.get() && !Thread.currentThread().isInterrupted) {
                val read = audioRecord.read(frame, 0, frame.size)
                if (read > 0 && engine.processFrame(frame, read)) {
                    mainHandler.post { onWakePhraseDetected() }
                    break
                }
            }
        }.apply {
            name = "rv-vosk-kws"
            isDaemon = true
            start()
        }
    }

    private fun stopOfflineAudioLoop() {
        val currentThread = worker
        worker = null
        currentThread?.interrupt()
        val rec = recorder
        recorder = null
        if (rec != null) {
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
    }

    private fun onWakePhraseDetected() {
        if (!handlingCommand.compareAndSet(false, true)) return
        // Release AudioRecord BEFORE opening SpeechRecognizer so mic never collides
        stopOfflineAudioLoop()

        sendBroadcast(
            Intent(ACTION_WAKE_TRIGGERED)
                .setPackage(packageName)
                .putExtra(EXTRA_WAKE_REMAINDER, "")
        )

        val ov = overlay
        val usingOverlay = ov?.canShow() == true
        if (usingOverlay) {
            ov?.show(
                title = "RV Assistant · Listening",
                message = "Haan, bolo kya karna hai?",
                isActiveListening = true
            )
        } else {
            showHeadsUpPopupNotification("Haan, bolo kya karna hai?")
        }

        serviceScope.launch {
            val settings = settingsRepo.settingsFlow.first()
            if (settings.autoSpeak && ttsReady) {
                speakAndThen("Haan, bolo?", settings.language.speechLocale, settings.speechRate) {
                    mainHandler.post { listenForPopupCommand(settings.language.speechLocale, usingOverlay) }
                }
            } else {
                listenForPopupCommand(settings.language.speechLocale, usingOverlay)
            }
        }
    }

    private fun listenForPopupCommand(localeTag: String, usingOverlay: Boolean) {
        if (!running.get() || !handlingCommand.get()) return
        val sr = commandRecognizer ?: runCatching {
            SpeechRecognizer.createSpeechRecognizer(applicationContext)
        }.getOrNull().also { commandRecognizer = it }

        if (sr == null) {
            finishPopupTurn("Speech recognizer unavailable.", usingOverlay, 2500L)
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
                    finishPopupTurn("Kuch sunai nahi diya.", usingOverlay, 2000L)
                } else {
                    executeBackgroundCommand(command, usingOverlay)
                }
            }

            override fun onError(error: Int) {
                finishPopupTurn("Sun nahi paya — phir se 'Hello RV' bolo.", usingOverlay, 2200L)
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
            finishPopupTurn("Could not start microphone.", usingOverlay, 2200L)
        }
    }

    private fun executeBackgroundCommand(command: String, usingOverlay: Boolean) {
        if (usingOverlay) {
            overlay?.show("RV Assistant · Thinking", command, isActiveListening = true)
        }
        serviceScope.launch {
            val activeSettings = settingsRepo.settingsFlow.first()
            val localMatch = RvLocalCommandRouter.match(command)
            if (localMatch != null) {
                val outcome = actionExecutor.execute(localMatch.toolCall, activeSettings, "")
                val reply = outcome.speechText.ifBlank { localMatch.reply }
                if (activeSettings.autoSpeak && ttsReady) {
                    tts?.language = Locale.forLanguageTag(activeSettings.language.speechLocale)
                    tts?.setSpeechRate(activeSettings.speechRate)
                    tts?.speak(reply.replace(Regex("https?://\\S+"), ""), TextToSpeech.QUEUE_FLUSH, null, "rv_bg_local_${System.currentTimeMillis()}")
                }
                finishPopupTurn(reply, usingOverlay, 3800L)
                return@launch
            }

            val modelId = activeSettings.effectiveModelId()
            val apiKeys = if (activeSettings.connectionMode == ConnectionMode.DIRECT_KEY) {
                keyStore.getAllApiKeys()
            } else {
                emptyList()
            }
            val apiKey = apiKeys.firstOrNull().orEmpty()
            val screenCtx = RvAccessibilityService.instance?.let { ax ->
                val (pkg, label) = ax.getForegroundAppLabel()
                "Foreground app: $label ($pkg)."
            } ?: "AccessibilityService not connected."

            val turn = if (activeSettings.connectionMode == ConnectionMode.DIRECT_KEY) {
                directClient.sendTurnWithKeys(
                    apiKeys = apiKeys,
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
                finishPopupTurn(turn.error ?: "Could not reach Gemini.", usingOverlay, 4500L)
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
                tts?.speak(
                    reply.replace(Regex("https?://\\S+"), ""),
                    TextToSpeech.QUEUE_FLUSH,
                    null,
                    "rv_bg_${System.currentTimeMillis()}"
                )
            }

            if (needsOpenApp) {
                openMainActivity()
            }
            finishPopupTurn(reply, usingOverlay, 4500L)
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
            if (running.get() && !paused.get()) {
                ensureEngineAndStartAudioLoop()
            }
        }, holdMs.coerceAtMost(2800L))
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
        if (running.get() && !paused.get()) {
            ensureEngineAndStartAudioLoop()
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
        stopOfflineAudioLoop()
        overlay?.hide()
        mainHandler.post {
            runCatching { commandRecognizer?.destroy() }
            commandRecognizer = null
        }
        if (ownedEngine) {
            activeEngine?.release()
            ownedEngine = false
        }
        activeEngine = null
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

    private fun updateForegroundNotification(text: String) {
        if (!running.get()) return
        val mgr = getSystemService(NotificationManager::class.java)
        runCatching { mgr.notify(NOTIFICATION_ID, buildForegroundNotification(text)) }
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
