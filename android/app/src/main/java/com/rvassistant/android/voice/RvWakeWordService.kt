package com.rvassistant.android.voice

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.SoundPool
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.VibrationEffect
import android.os.Vibrator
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
import com.rvassistant.android.model.AarviPersona
import com.rvassistant.android.model.AssistantState
import com.rvassistant.android.model.ConnectionMode
import com.rvassistant.android.model.OperatingMode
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
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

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
 * Silent always-on Foreground Microphone Service for AARVI's wake phrase "Vini".
 * - Uses AudioRecord + Vosk offline keyword spotting (zero SpeechRecognizer loop, zero idle chime).
 * - Explicit AssistantState machine: STANDBY -> WAKE_DETECTED -> LISTENING -> PROCESSING -> SPEAKING -> STANDBY/ERROR.
 * - Captures commands offline via Vosk open-vocabulary Recognizer when offline or in OFFLINE_ONLY mode.
 * - Suppresses wake triggers during TTS playback + 600ms tail guard to avoid self-activation.
 * - Recovers cleanly from audio-focus interruptions (calls / media).
 */
class RvWakeWordService : Service(), TextToSpeech.OnInitListener {

    companion object {
        const val CHANNEL_ID = "rv_wake_standby_min_v2"
        const val POPUP_CHANNEL_ID = "rv_wake_popup_channel"
        const val NOTIFICATION_ID = 4101
        const val POPUP_NOTIFICATION_ID = 4102

        const val ACTION_STOP = "com.rvassistant.android.ACTION_STOP_WAKE_WORD"
        const val ACTION_PAUSE = "com.rvassistant.android.ACTION_PAUSE_WAKE_WORD"
        const val ACTION_RESUME = "com.rvassistant.android.ACTION_RESUME_WAKE_WORD"
        const val ACTION_SUMMON_POPUP = "com.rvassistant.android.ACTION_SUMMON_POPUP"
        const val ACTION_UPDATE_WAKE_PHRASE = "com.rvassistant.android.ACTION_UPDATE_WAKE_PHRASE"
        const val ACTION_WAKE_TRIGGERED = "com.rvassistant.android.WAKE_TRIGGERED"
        const val EXTRA_WAKE_REMAINDER = "extra_wake_remainder"
        const val EXTRA_WAKE_PHRASE = "extra_wake_phrase"

        private const val SAMPLE_RATE = 16000
        private const val FRAME_SIZE = 320 // 20ms Stage-1 low-latency frame @ 16kHz
        private const val TTS_TAIL_GUARD_MS = 320L

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _engineStatus = MutableStateFlow("Waiting for microphone permission")
        val engineStatus: StateFlow<String> = _engineStatus.asStateFlow()

        private val _modelStatus = MutableStateFlow("Not checked")
        val modelStatus: StateFlow<String> = _modelStatus.asStateFlow()

        private val _assistantState = MutableStateFlow(AssistantState.STANDBY)
        val assistantState: StateFlow<AssistantState> = _assistantState.asStateFlow()

        @Volatile
        var registeredEngine: OfflineWakeWordEngine? = null

        @Volatile
        var wakePhrase: String = AarviPersona.DEFAULT_WAKE_PHRASE

        @Volatile
        var wakeSensitivity: Float = 0.7f
            set(value) {
                field = value.coerceIn(0.4f, 0.95f)
            }

        fun notifyModelStatus(status: String) {
            _modelStatus.value = status
        }
    }

    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private val audioFocusLost = AtomicBoolean(false)
    private val handlingCommand = AtomicBoolean(false)
    private val loadingEngine = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var activeEngine: OfflineWakeWordEngine? = null
    private var ownedEngine = false
    private var worker: Thread? = null
    private var offlineCmdWorker: Thread? = null
    private var recorder: AudioRecord? = null
    private var commandRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var overlay: RvAssistantOverlay? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var commandWakeLock: PowerManager.WakeLock? = null
    private var screenWakeLock: PowerManager.WakeLock? = null
    private var cuePool: SoundPool? = null
    private var wakeCueId: Int = 0
    private var wakeCueReady: Boolean = false
    private var followUpCueId: Int = 0
    private var followUpCueReady: Boolean = false
    private var followUpDepth: Int = 0
    private val commandWatchdog = Runnable {
        if (handlingCommand.get()) {
            cancelActiveCommandAndResume()
        }
    }

    private lateinit var settingsRepo: SettingsRepository
    private lateinit var keyStore: SecureKeyStore
    private lateinit var directClient: DirectGeminiClient
    private lateinit var backendClient: GeminiBackendClient
    private lateinit var actionExecutor: RvActionExecutor

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (!handlingCommand.get()) {
                    audioFocusLost.set(true)
                    stopOfflineAudioLoop()
                    _engineStatus.value = "Paused during call or audio focus loss"
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (audioFocusLost.compareAndSet(true, false) &&
                    running.get() && !paused.get() && !handlingCommand.get()
                ) {
                    ensureEngineAndStartAudioLoop()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        settingsRepo = SettingsRepository(applicationContext)
        keyStore = SecureKeyStore(applicationContext)
        directClient = DirectGeminiClient()
        backendClient = GeminiBackendClient()
        actionExecutor = RvActionExecutor(applicationContext, backendClient, directClient)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        _modelStatus.value = VoskWakeWordEngine.inspectModelStatus(applicationContext)
        tts = TextToSpeech(applicationContext, this)
        initCuePool()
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
            tts?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            tts?.language = Locale.forLanguageTag("en-IN")
            // Warm up TTS engine & pre-synthesize instant wake/follow-up cues (<15ms playback)
            runCatching { tts?.playSilentUtterance(1L, TextToSpeech.QUEUE_ADD, "aarvi_warmup") }
            preSynthesizeVoiceCues()
        }
    }

    private fun initCuePool() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        cuePool = SoundPool.Builder()
            .setMaxStreams(2)
            .setAudioAttributes(attrs)
            .build().apply {
                setOnLoadCompleteListener { _, sampleId, loadStatus ->
                    if (loadStatus == 0) {
                        if (sampleId == wakeCueId) wakeCueReady = true
                        if (sampleId == followUpCueId) followUpCueReady = true
                    }
                }
            }
    }

    private fun preSynthesizeVoiceCues() {
        val engine = tts ?: return
        val wakeFile = File(cacheDir, "aarvi_wake_haan_boss.wav")
        val followFile = File(cacheDir, "aarvi_followup_kya.wav")
        val loadedWake = AtomicBoolean(false)
        val loadedFollow = AtomicBoolean(false)

        fun tryLoadCue(file: File, isWake: Boolean) {
            mainHandler.post {
                val guard = if (isWake) loadedWake else loadedFollow
                if (!guard.compareAndSet(false, true)) return@post
                runCatching {
                    if (file.isFile && file.length() > 512L) {
                        val id = cuePool?.load(file.absolutePath, 1) ?: 0
                        if (isWake) wakeCueId = id else followUpCueId = id
                    }
                }
            }
        }

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                when (utteranceId) {
                    "aarvi_cue_wake" -> tryLoadCue(wakeFile, isWake = true)
                    "aarvi_cue_followup" -> tryLoadCue(followFile, isWake = false)
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {}
        })

        serviceScope.launch(Dispatchers.IO) {
            runCatching {
                engine.synthesizeToFile(AarviPersona.WAKE_REPLY, null, wakeFile, "aarvi_cue_wake")
                engine.synthesizeToFile("Kya karna hai?", null, followFile, "aarvi_cue_followup")
            }
            // Fallback in case an OEM TTS engine skips onDone for synthesizeToFile
            mainHandler.postDelayed({
                tryLoadCue(wakeFile, isWake = true)
                tryLoadCue(followFile, isWake = false)
            }, 2200L)
        }
    }

    private fun playFastWakeCue(): Boolean {
        if (wakeCueReady && wakeCueId != 0) {
            val streamId = cuePool?.play(wakeCueId, 1f, 1f, 1, 0, 1f) ?: 0
            if (streamId != 0) return true
        }
        return false
    }

    private fun playFastFollowUpCue(): Boolean {
        if (followUpCueReady && followUpCueId != 0) {
            val streamId = cuePool?.play(followUpCueId, 1f, 1f, 1, 0, 1f) ?: 0
            if (streamId != 0) return true
        }
        return false
    }

    private fun armCommandWatchdog(timeoutMs: Long = 14_000L) {
        mainHandler.removeCallbacks(commandWatchdog)
        mainHandler.postDelayed(commandWatchdog, timeoutMs)
    }

    private fun clearCommandWatchdog() {
        mainHandler.removeCallbacks(commandWatchdog)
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
                audioFocusLost.set(false)
                if (running.get() && !handlingCommand.get()) {
                    ensureEngineAndStartAudioLoop()
                }
                return START_STICKY
            }
            ACTION_UPDATE_WAKE_PHRASE -> {
                val nextPhrase = intent.getStringExtra(EXTRA_WAKE_PHRASE)?.trim().orEmpty()
                    .ifBlank { AarviPersona.DEFAULT_WAKE_PHRASE }
                wakePhrase = nextPhrase
                val eng = activeEngine
                if (eng is VoskWakeWordEngine) {
                    serviceScope.launch(Dispatchers.IO) {
                        val vocab = eng.updateWakePhrase(nextPhrase, applicationContext)
                        val msg = when (vocab.status) {
                            VoskWakeWordEngine.VocabStatus.MISSING_WORDS ->
                                "\"$nextPhrase\" has word(s) missing offline: ${vocab.missingWords.joinToString(", ")}"
                            else -> "Low-power \"$nextPhrase\" ready"
                        }
                        _engineStatus.value = msg
                        updateForegroundNotification(msg)
                    }
                } else {
                    _engineStatus.value = "Wake phrase set to \"$nextPhrase\""
                }
                return START_STICKY
            }
            ACTION_SUMMON_POPUP -> {
                val micOk = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (!micOk) {
                    _assistantState.value = AssistantState.ERROR
                    _engineStatus.value = "Grant Microphone permission first in RV Assistant"
                    openMainActivity()
                    stopSelf()
                    return START_NOT_STICKY
                }
                ensureChannels()
                val notif = buildForegroundNotification("AARVI popup active")
                startForegroundSafely(notif)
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
            _assistantState.value = AssistantState.ERROR
            _engineStatus.value = "Microphone permission required for \"$wakePhrase\""
            stopSelf()
            return START_NOT_STICKY
        }

        ensureChannels()
        val initialStatus = "Starting low-power \"$wakePhrase\"..."
        _engineStatus.value = initialStatus
        _assistantState.value = AssistantState.STANDBY
        startForegroundSafely(buildForegroundNotification(initialStatus))

        if (running.compareAndSet(false, true)) {
            _isRunning.value = true
            paused.set(false)
            audioFocusLost.set(false)
            ensureEngineAndStartAudioLoop()
        } else if (!paused.get() && !audioFocusLost.get() && !handlingCommand.get() && worker == null) {
            ensureEngineAndStartAudioLoop()
        }
        return START_STICKY
    }

    private fun startForegroundSafely(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun requestCommandAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
            focusRequest = req
            runCatching { am.requestAudioFocus(req) }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                am.requestAudioFocus(
                    focusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
                )
            }
        }
    }

    private fun abandonCommandAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { req -> runCatching { am.abandonAudioFocusRequest(req) } }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(focusChangeListener) }
        }
    }

    private fun ensureEngineAndStartAudioLoop() {
        if (!running.get() || paused.get() || audioFocusLost.get() || handlingCommand.get()) return

        val existing = registeredEngine ?: activeEngine
        if (existing != null) {
            if (existing is VoskWakeWordEngine) {
                existing.sensitivity = wakeSensitivity
            }
            activeEngine = existing
            startOfflineAudioLoop(existing)
            return
        }

        if (!loadingEngine.compareAndSet(false, true)) return
        serviceScope.launch {
            val savedPhrase = runCatching { settingsRepo.settingsFlow.first().wakeWordPhrase }
                .getOrDefault(wakePhrase)
                .ifBlank { AarviPersona.DEFAULT_WAKE_PHRASE }
            wakePhrase = savedPhrase
            val loaded = withContext(Dispatchers.IO) {
                VoskWakeWordEngine.loadOrCreate(applicationContext, savedPhrase) { progress ->
                    _modelStatus.value = progress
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
                voskEngine.sensitivity = wakeSensitivity
                voskEngine.onDebugHearing = { _, heard ->
                    if (running.get() && !paused.get() && !handlingCommand.get() && heard.isNotBlank()) {
                        _engineStatus.value = "Standby · \"$wakePhrase\" ready (heard: \"$heard\")"
                    }
                }
                activeEngine = voskEngine
                ownedEngine = true
                _modelStatus.value = VoskWakeWordEngine.inspectModelStatus(applicationContext)
                _assistantState.value = AssistantState.STANDBY
                val msg = "Low-power \"$wakePhrase\" ready"
                _engineStatus.value = msg
                updateForegroundNotification(msg)
                if (!paused.get() && !audioFocusLost.get() && !handlingCommand.get()) {
                    startOfflineAudioLoop(voskEngine)
                }
            }.onFailure { err ->
                _assistantState.value = AssistantState.ERROR
                val msg = "Offline model error: ${err.message ?: "unknown"}. Retry download in Settings."
                _modelStatus.value = "Error: ${err.message ?: "load failed"}"
                _engineStatus.value = msg
                updateForegroundNotification(msg)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startOfflineAudioLoop(engine: OfflineWakeWordEngine) {
        if (!running.get() || paused.get() || audioFocusLost.get() || handlingCommand.get()) return
        if (worker != null) return

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_SIZE * 6)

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
            _assistantState.value = AssistantState.ERROR
            _engineStatus.value = "Microphone busy — AudioRecord unavailable."
            runCatching { audioRecord?.release() }
            return
        }

        if (engine is VoskWakeWordEngine) {
            engine.sensitivity = wakeSensitivity
            engine.suppressFor(TTS_TAIL_GUARD_MS)
        }

        recorder = audioRecord
        val started = runCatching { audioRecord.startRecording() }.isSuccess
        if (!started) {
            _assistantState.value = AssistantState.ERROR
            _engineStatus.value = "Could not start silent microphone listening."
            runCatching { audioRecord.release() }
            recorder = null
            return
        }

        _assistantState.value = AssistantState.STANDBY
        val readyMsg = "Low-power \"$wakePhrase\" ready"
        _engineStatus.value = readyMsg
        updateForegroundNotification(readyMsg)

        worker = Thread {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_MORE_FAVORABLE) }
            val frame = ShortArray(FRAME_SIZE)
            while (running.get() && !paused.get() && !audioFocusLost.get() && !handlingCommand.get() && !Thread.currentThread().isInterrupted) {
                val read = audioRecord.read(frame, 0, frame.size)
                if (read > 0) {
                    if (engine is VoskWakeWordEngine) {
                        engine.sensitivity = wakeSensitivity
                    }
                    if (engine.processFrame(frame, read)) {
                        val remainder = (engine as? VoskWakeWordEngine)?.lastDetectedRemainder.orEmpty()
                        mainHandler.post { onWakePhraseDetected(remainder) }
                        break
                    }
                } else if (read == AudioRecord.ERROR_DEAD_OBJECT || read == AudioRecord.ERROR_INVALID_OPERATION) {
                    _assistantState.value = AssistantState.ERROR
                    _engineStatus.value = "Microphone interrupted — retrying..."
                    mainHandler.postDelayed({
                        stopOfflineAudioLoop()
                        if (running.get() && !paused.get() && !handlingCommand.get()) {
                            ensureEngineAndStartAudioLoop()
                        }
                    }, 1200L)
                    break
                }
            }
        }.apply {
            name = "aarvi-vosk-kws"
            isDaemon = true
            start()
        }
    }

    private fun stopOfflineAudioLoop(waitBriefly: Boolean = false) {
        val currentThread = worker
        worker = null
        currentThread?.interrupt()
        val cmdThread = offlineCmdWorker
        offlineCmdWorker = null
        cmdThread?.interrupt()
        val rec = recorder
        recorder = null
        if (rec != null) {
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
        if (waitBriefly && currentThread != null && currentThread !== Thread.currentThread()) {
            runCatching { currentThread.join(120L) }
        }
    }

    private fun onWakePhraseDetected(initialRemainder: String = "") {
        if (!handlingCommand.compareAndSet(false, true)) return
        followUpDepth = 0
        armCommandWatchdog(14_000L)
        _assistantState.value = AssistantState.WAKE_DETECTED
        // Instant haptic pulse + zero-lag visual edge border FIRST
        pulseWakeHaptic()
        requestCommandAudioFocus()

        sendBroadcast(
            Intent(ACTION_WAKE_TRIGGERED)
                .setPackage(packageName)
                .putExtra(EXTRA_WAKE_REMAINDER, initialRemainder)
        )

        val isLocked = RvActionExecutor.isDeviceLocked(applicationContext)
        acquireTurnWakeLocks(wakeScreen = isLocked)

        val ov = overlay
        val usingOverlay = !isLocked && ov?.canShow() == true
        if (isLocked) {
            showHeadsUpPopupNotification(AarviPersona.WAKE_REPLY, useFullScreenIntent = true)
            openMainActivity(requestDismissKeyguard = false)
        } else if (usingOverlay) {
            ov?.show(
                title = "Vini",
                message = if (initialRemainder.length >= 3) initialRemainder else AarviPersona.WAKE_REPLY,
                isActiveListening = true
            )
        } else {
            showHeadsUpPopupNotification(AarviPersona.WAKE_REPLY, useFullScreenIntent = false)
        }

        // Release AudioRecord off the UI animation thread before command capture
        serviceScope.launch(Dispatchers.IO) {
            stopOfflineAudioLoop(waitBriefly = true)
            val settings = settingsRepo.settingsFlow.first()
            val online = RvActionExecutor.isOnline(applicationContext)
            val useOfflineCmd = settings.operatingMode == OperatingMode.OFFLINE_ONLY || !online

            mainHandler.post {
                if (!running.get() || !handlingCommand.get()) return@post
                // One-shot command support: "Vini YouTube kholo" executes immediately without asking again
                if (initialRemainder.length >= 3) {
                    executeBackgroundCommand(initialRemainder, usingOverlay)
                    return@post
                }

                // Instant cached "Haan Boss!" playback (<15ms) while immediately starting listener
                if (settings.autoSpeak) {
                    val playedFast = playFastWakeCue()
                    if (!playedFast && ttsReady) {
                        speakAndThen(AarviPersona.WAKE_REPLY, settings.language.speechLocale, settings.speechRate, 1300L) {
                            mainHandler.post {
                                startCommandCapture(settings.language.speechLocale, usingOverlay, useOfflineCmd)
                            }
                        }
                        return@post
                    }
                    // Tiny 260ms beat so "Haan Boss!" clears the mic without feeling sluggish
                    mainHandler.postDelayed({
                        startCommandCapture(settings.language.speechLocale, usingOverlay, useOfflineCmd)
                    }, 260L)
                } else {
                    startCommandCapture(settings.language.speechLocale, usingOverlay, useOfflineCmd)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun pulseWakeHaptic() {
        runCatching {
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(18L, 100))
            } else {
                vib.vibrate(18L)
            }
        }
    }

    private fun startCommandCapture(localeTag: String, usingOverlay: Boolean, useOfflineVosk: Boolean) {
        if (!running.get() || !handlingCommand.get()) return
        _assistantState.value = AssistantState.LISTENING
        if (useOfflineVosk) {
            listenForOfflineCommandWithVosk(usingOverlay)
        } else {
            listenForOnlineCommandWithSR(localeTag, usingOverlay)
        }
    }

    /**
     * Genuine 100% offline command capture using open-vocabulary Vosk Recognizer on the already-loaded
     * local Model. Used automatically in OFFLINE_ONLY mode or whenever internet is unavailable.
     */
    @SuppressLint("MissingPermission")
    private fun listenForOfflineCommandWithVosk(usingOverlay: Boolean) {
        val vosk = activeEngine as? VoskWakeWordEngine
        if (vosk == null) {
            finishPopupTurn(AarviPersona.UNCLEAR_REPLY, usingOverlay, 1600L)
            return
        }

        armCommandWatchdog(14_000L)
        if (usingOverlay) {
            overlay?.show("Vini", AarviPersona.WAITING_REPLY, isActiveListening = true)
        }

        offlineCmdWorker = Thread {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_MORE_FAVORABLE) }
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(FRAME_SIZE * 8)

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
                runCatching { audioRecord?.release() }
                mainHandler.post {
                    finishPopupTurn("Boss, microphone abhi busy hai.", usingOverlay, 1800L)
                }
                return@Thread
            }

            recorder = audioRecord
            if (runCatching { audioRecord.startRecording() }.isFailure) {
                runCatching { audioRecord.release() }
                recorder = null
                mainHandler.post {
                    finishPopupTurn("Boss, microphone start nahi hua.", usingOverlay, 1800L)
                }
                return@Thread
            }

            val command = try {
                vosk.useOfflineCommandRecognizer { cmdRec ->
                    val frame = ShortArray(FRAME_SIZE)
                    val startedAt = System.currentTimeMillis()
                    var lastVoiceAt = startedAt
                    var lastTextChangeAt = startedAt
                    var heardAnything = false
                    var bestText = ""

                    while (running.get() && handlingCommand.get() && !Thread.currentThread().isInterrupted) {
                        val now = System.currentTimeMillis()
                        if (now - startedAt > 10_000L) break
                        if (heardAnything && now - lastVoiceAt > 1600L && now - lastTextChangeAt > 1100L) break
                        if (!heardAnything && now - startedAt > 4800L) break

                        val read = audioRecord.read(frame, 0, frame.size)
                        if (read <= 0) continue

                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val s = frame[i].toDouble() / 32768.0
                            sumSq += s * s
                        }
                        val rmsPct = (sqrt(sumSq / read) * 420.0).toInt().coerceIn(0, 100)
                        if (rmsPct >= 5) {
                            heardAnything = true
                            lastVoiceAt = now
                        }

                        val isFinal = runCatching { cmdRec.acceptWaveForm(frame, read) }.getOrDefault(false)
                        val json = runCatching {
                            if (isFinal) cmdRec.result else cmdRec.partialResult
                        }.getOrDefault("{}")
                        val key = if (isFinal) "text" else "partial"
                        val txt = runCatching { JSONObject(json).optString(key).trim() }.getOrDefault("")
                        if (txt.isNotBlank() && txt != "[unk]") {
                            if (txt != bestText) {
                                bestText = txt
                                lastTextChangeAt = now
                                lastVoiceAt = now
                                if (usingOverlay) {
                                    overlay?.show("Vini", txt, isActiveListening = true)
                                }
                            }
                            heardAnything = true
                        }
                        // Exit crisply once Vosk finalizes AND user paused ~900ms since last new word
                        if (isFinal && bestText.isNotBlank() && now - lastTextChangeAt >= 900L && now - lastVoiceAt >= 750L) break
                    }

                    val finalRaw = runCatching {
                        JSONObject(cmdRec.finalResult).optString("text").trim()
                    }.getOrDefault("")
                    when {
                        finalRaw.isNotBlank() && finalRaw != "[unk]" -> finalRaw
                        else -> bestText
                    }
                }.orEmpty()
            } finally {
                runCatching { audioRecord.stop() }
                runCatching { audioRecord.release() }
                if (recorder === audioRecord) recorder = null
                offlineCmdWorker = null
            }

            mainHandler.post {
                if (!running.get() || !handlingCommand.get()) return@post
                if (command.isBlank()) {
                    finishPopupTurn(AarviPersona.UNCLEAR_REPLY, usingOverlay, 1500L)
                } else {
                    executeBackgroundCommand(command, usingOverlay)
                }
            }
        }.apply {
            name = "aarvi-offline-cmd"
            isDaemon = true
            start()
        }
    }

    private fun listenForOnlineCommandWithSR(localeTag: String, usingOverlay: Boolean) {
        if (!running.get() || !handlingCommand.get()) return
        val sr = commandRecognizer ?: runCatching {
            SpeechRecognizer.createSpeechRecognizer(applicationContext)
        }.getOrNull().also { commandRecognizer = it }

        if (sr == null) {
            listenForOfflineCommandWithVosk(usingOverlay)
            return
        }

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (usingOverlay) {
                    overlay?.show("${AarviPersona.NAME} · Listening", AarviPersona.WAITING_REPLY, isActiveListening = true)
                }
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (partial.isNotBlank() && usingOverlay) {
                    overlay?.show("${AarviPersona.NAME} · Listening", partial, isActiveListening = true)
                }
            }

            override fun onResults(results: Bundle?) {
                val command = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                if (command.isBlank()) {
                    finishPopupTurn(AarviPersona.UNCLEAR_REPLY, usingOverlay, 2000L)
                } else {
                    executeBackgroundCommand(command, usingOverlay)
                }
            }

            override fun onError(error: Int) {
                if (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT) {
                    listenForOfflineCommandWithVosk(usingOverlay)
                } else {
                    finishPopupTurn(AarviPersona.UNCLEAR_REPLY, usingOverlay, 2200L)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        }
        armCommandWatchdog(14_000L)
        runCatching { sr.startListening(intent) }.onFailure {
            listenForOfflineCommandWithVosk(usingOverlay)
        }
    }

    private fun isStopFollowUpCommand(text: String): Boolean {
        val norm = text.trim().lowercase().replace(Regex("[.,!?।]+"), " ").replace(Regex("\\s+"), " ")
        val stopPhrases = setOf(
            "bas", "bus", "band karo", "kuch nahi", "kuch nhi", "stop", "done",
            "no", "nahi", "cancel", "thank you", "thanks", "ok thanks", "shukriya", "nothing"
        )
        return norm in stopPhrases
    }

    private fun shouldContinueFollowUp(actionName: String): Boolean {
        return actionName in setOf(
            "open_app",
            "open_installed_app",
            "open_settings",
            "open_system_panel",
            "youtube_search",
            "web_search",
            "prepare_message",
            "prepare_call"
        )
    }

    private fun executeBackgroundCommand(command: String, usingOverlay: Boolean) {
        if (isStopFollowUpCommand(command)) {
            speakAndFinishPopup("Theek hai Boss.", true, "en-IN", 1.0f, usingOverlay, 1200L)
            return
        }
        armCommandWatchdog(16_000L)
        _assistantState.value = AssistantState.PROCESSING
        if (usingOverlay) {
            overlay?.show("Vini", command, isActiveListening = true)
        }
        serviceScope.launch {
            val activeSettings = settingsRepo.settingsFlow.first()
            val isLocked = RvActionExecutor.isDeviceLocked(applicationContext)

            // 1. Always execute local offline commands FIRST (zero API key, zero internet)
            val localMatch = RvLocalCommandRouter.match(command)
            if (localMatch != null) {
                if (localMatch.localAction == "unlock_phone") {
                    if (isLocked) {
                        openMainActivity(requestDismissKeyguard = true)
                        speakAndFinishPopup(localMatch.reply, activeSettings.autoSpeak, activeSettings.language.speechLocale, activeSettings.speechRate, usingOverlay, 2200L)
                    } else {
                        speakAndFinishPopup("Boss, phone already unlocked hai.", activeSettings.autoSpeak, activeSettings.language.speechLocale, activeSettings.speechRate, usingOverlay, 1800L)
                    }
                    return@launch
                }
                val toolCall = localMatch.toolCall
                if (toolCall == null) {
                    // Instant offline conversational or math reply (never say "internet nahi hai")
                    speakAndFinishPopup(localMatch.reply, activeSettings.autoSpeak, activeSettings.language.speechLocale, activeSettings.speechRate, usingOverlay, 2600L)
                    return@launch
                }
                val outcome = actionExecutor.execute(toolCall, activeSettings, "")
                val reply = outcome.speechText.ifBlank { localMatch.reply }
                if (outcome.requiresConfirmation != null) {
                    openMainActivity(requestDismissKeyguard = isLocked)
                    speakAndFinishPopup(reply, activeSettings.autoSpeak, activeSettings.language.speechLocale, activeSettings.speechRate, usingOverlay, 2400L)
                    return@launch
                }
                val actionName = toolCall.name
                if (isLocked && shouldContinueFollowUp(actionName)) {
                    // Ask Android's official fingerprint/face/PIN prompt so the requested app opens right after unlock
                    openMainActivity(requestDismissKeyguard = true)
                    speakAndFinishPopup(reply, activeSettings.autoSpeak, activeSettings.language.speechLocale, activeSettings.speechRate, usingOverlay, 2200L)
                    return@launch
                }
                if (!isLocked && shouldContinueFollowUp(actionName) && outcome.ok && followUpDepth < 2) {
                    val useOfflineFollowUp = activeSettings.operatingMode == OperatingMode.OFFLINE_ONLY ||
                        !RvActionExecutor.isOnline(applicationContext)
                    promptFollowUpCommand(activeSettings.language.speechLocale, activeSettings.speechRate, activeSettings.autoSpeak, usingOverlay, useOfflineFollowUp)
                    return@launch
                }
                speakAndFinishPopup(reply, activeSettings.autoSpeak, activeSettings.language.speechLocale, activeSettings.speechRate, usingOverlay, 2200L)
                return@launch
            }

            // 2. Check Offline Only mode or actual network connectivity before calling Gemini
            val isOnlineQuestion = RvLocalCommandRouter.isLikelyOnlineQuestion(command)
            if (activeSettings.operatingMode == OperatingMode.OFFLINE_ONLY) {
                val msg = if (isOnlineQuestion) {
                    AarviPersona.OFFLINE_ONLY_REPLY
                } else {
                    "Boss, dobara bolo — app ka naam, tap, type, call, SMS, torch, alarm, timer ya settings bol sakte ho."
                }
                speakAndFinishPopup(msg, activeSettings.autoSpeak, activeSettings.language.speechLocale, activeSettings.speechRate, usingOverlay, 3600L)
                return@launch
            }
            if (!RvActionExecutor.isOnline(applicationContext)) {
                val msg = if (isOnlineQuestion) {
                    AarviPersona.OFFLINE_REPLY
                } else {
                    "Boss, ye command samajh nahi aaya — app kholne, tap, type, call, SMS, torch, alarm, timer ya settings bol sakte ho."
                }
                speakAndFinishPopup(msg, activeSettings.autoSpeak, activeSettings.language.speechLocale, activeSettings.speechRate, usingOverlay, 3600L)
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
                _assistantState.value = AssistantState.ERROR
                finishPopupTurn(turn.error ?: "Boss, Gemini se connect nahi ho paya.", usingOverlay, 4200L)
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
                else -> AarviPersona.DONE_REPLY
            }

            if (needsOpenApp) {
                openMainActivity(requestDismissKeyguard = isLocked)
            }
            speakAndFinishPopup(reply, activeSettings.autoSpeak, activeSettings.language.speechLocale, activeSettings.speechRate, usingOverlay, 3200L)
        }
    }

    private fun promptFollowUpCommand(
        localeTag: String,
        speechRate: Float,
        autoSpeak: Boolean,
        usingOverlay: Boolean,
        useOfflineCmd: Boolean
    ) {
        followUpDepth++
        armCommandWatchdog(14_000L)
        if (usingOverlay) {
            overlay?.show("Vini", "Kya karna hai?", isActiveListening = true)
        }
        // Wait briefly (~650ms) so the launched app settles on screen before asking "Kya karna hai?"
        mainHandler.postDelayed({
            if (!running.get() || !handlingCommand.get()) return@postDelayed
            if (autoSpeak) {
                val playedFast = playFastFollowUpCue()
                if (!playedFast && ttsReady) {
                    speakAndThen("Kya karna hai?", localeTag, speechRate, 1500L) {
                        mainHandler.post {
                            startCommandCapture(localeTag, usingOverlay, useOfflineCmd)
                        }
                    }
                    return@postDelayed
                }
                mainHandler.postDelayed({
                    startCommandCapture(localeTag, usingOverlay, useOfflineCmd)
                }, 480L)
            } else {
                startCommandCapture(localeTag, usingOverlay, useOfflineCmd)
            }
        }, 650L)
    }

    private fun speakAndFinishPopup(
        reply: String,
        autoSpeak: Boolean,
        localeTag: String,
        speechRate: Float,
        usingOverlay: Boolean,
        holdMs: Long
    ) {
        clearCommandWatchdog()
        if (autoSpeak && ttsReady) {
            _assistantState.value = AssistantState.SPEAKING
            if (usingOverlay) {
                overlay?.show("Vini", reply, isActiveListening = false, autoHideMs = holdMs)
            } else {
                showHeadsUpPopupNotification(reply)
            }
            speakAndThen(reply.replace(Regex("https?://\\S+"), ""), localeTag, speechRate, 3800L) {
                mainHandler.post { resumeStandbyAfterDelay(TTS_TAIL_GUARD_MS) }
            }
        } else {
            finishPopupTurn(reply, usingOverlay, holdMs)
        }
    }

    private fun finishPopupTurn(message: String, usingOverlay: Boolean, holdMs: Long) {
        if (usingOverlay) {
            overlay?.show(AarviPersona.NAME, message, isActiveListening = false, autoHideMs = holdMs)
        } else {
            showHeadsUpPopupNotification(message)
        }
        resumeStandbyAfterDelay(holdMs.coerceAtMost(1400L))
    }

    private fun resumeStandbyAfterDelay(delayMs: Long) {
        mainHandler.postDelayed({
            abandonCommandAudioFocus()
            releaseTurnWakeLocks()
            handlingCommand.set(false)
            if (running.get() && !paused.get() && !audioFocusLost.get()) {
                val eng = activeEngine
                if (eng is VoskWakeWordEngine) {
                    eng.suppressFor(TTS_TAIL_GUARD_MS)
                }
                ensureEngineAndStartAudioLoop()
            } else {
                _assistantState.value = AssistantState.STANDBY
            }
        }, delayMs)
    }

    private fun speakAndThen(
        text: String,
        localeTag: String,
        rate: Float,
        timeoutMs: Long = 3800L,
        after: () -> Unit
    ) {
        val engine = tts ?: run {
            after()
            return
        }
        val cleaned = text.trim()
        if (cleaned.isEmpty()) {
            after()
            return
        }
        _assistantState.value = AssistantState.SPEAKING
        val uttId = "aarvi_wake_${System.currentTimeMillis()}"
        val completed = AtomicBoolean(false)
        engine.language = Locale.forLanguageTag(localeTag)
        engine.setSpeechRate(rate)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                if (utteranceId == uttId && completed.compareAndSet(false, true)) after()
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == uttId && completed.compareAndSet(false, true)) after()
            }
        })
        engine.speak(cleaned, TextToSpeech.QUEUE_FLUSH, null, uttId)
        mainHandler.postDelayed({
            if (completed.compareAndSet(false, true)) after()
        }, timeoutMs)
    }

    private fun cancelActiveCommandAndResume() {
        clearCommandWatchdog()
        followUpDepth = 0
        runCatching { commandRecognizer?.cancel() }
        runCatching { tts?.stop() }
        stopOfflineAudioLoop(waitBriefly = false)
        abandonCommandAudioFocus()
        releaseTurnWakeLocks()
        handlingCommand.set(false)
        _assistantState.value = AssistantState.STANDBY
        if (running.get() && !paused.get() && !audioFocusLost.get()) {
            ensureEngineAndStartAudioLoop()
        }
    }

    private fun openMainActivity(requestDismissKeyguard: Boolean = false) {
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (requestDismissKeyguard) {
                putExtra(MainActivity.EXTRA_REQUEST_DISMISS_KEYGUARD, true)
            }
        }
        runCatching { startActivity(launch) }
    }

    private fun stopServiceAndCleanup() {
        clearCommandWatchdog()
        running.set(false)
        paused.set(false)
        audioFocusLost.set(false)
        handlingCommand.set(false)
        _isRunning.value = false
        _assistantState.value = AssistantState.STANDBY
        _engineStatus.value = "Wake word stopped"
        abandonCommandAudioFocus()
        releaseTurnWakeLocks()
        stopOfflineAudioLoop(waitBriefly = false)
        overlay?.hide()
        runCatching { cuePool?.release() }
        cuePool = null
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

    private fun acquireTurnWakeLocks(wakeScreen: Boolean) {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        runCatching {
            if (commandWakeLock == null) {
                commandWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RVAssistant:CmdCpuLock").apply {
                    setReferenceCounted(false)
                }
            }
            commandWakeLock?.acquire(15_000L)
        }
        if (wakeScreen) {
            runCatching {
                @Suppress("DEPRECATION")
                if (screenWakeLock == null) {
                    screenWakeLock = pm.newWakeLock(
                        PowerManager.SCREEN_DIM_WAKE_LOCK or
                            PowerManager.ACQUIRE_CAUSES_WAKEUP or
                            PowerManager.ON_AFTER_RELEASE,
                        "RVAssistant:WakeScreenLock"
                    ).apply {
                        setReferenceCounted(false)
                    }
                }
                screenWakeLock?.acquire(10_000L)
            }
        }
    }

    private fun releaseTurnWakeLocks() {
        runCatching {
            if (commandWakeLock?.isHeld == true) commandWakeLock?.release()
        }
        runCatching {
            if (screenWakeLock?.isHeld == true) screenWakeLock?.release()
        }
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
            "Vini Hotword (Quiet Standby)",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val popupChannel = NotificationChannel(
            POPUP_CHANNEL_ID,
            "RV Assistant (AARVI) Wake Popup",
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
            .setContentTitle("AARVI · Vini")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSilent(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .setOngoing(true)
            .addAction(0, "Stop", stopPending)
            .build()
    }

    private fun showHeadsUpPopupNotification(text: String, useFullScreenIntent: Boolean = false) {
        val mgr = getSystemService(NotificationManager::class.java)
        val openPending = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, POPUP_CHANNEL_ID)
            .setContentTitle("RV Assistant · AARVI")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openPending)
        if (useFullScreenIntent) {
            builder.setFullScreenIntent(openPending, true)
        }
        runCatching { mgr.notify(POPUP_NOTIFICATION_ID, builder.build()) }
    }
}
