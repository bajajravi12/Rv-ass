package com.rvassistant.android.ui

import android.Manifest
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rvassistant.android.automation.RvAccessibilityService
import com.rvassistant.android.automation.RvActionExecutor
import com.rvassistant.android.data.DirectGeminiClient
import com.rvassistant.android.data.GeminiBackendClient
import com.rvassistant.android.data.SecureKeyStore
import com.rvassistant.android.data.SettingsRepository
import com.rvassistant.android.model.ActionRecord
import com.rvassistant.android.model.ActionStatus
import com.rvassistant.android.model.AssistantSettings
import com.rvassistant.android.model.BackendTestResult
import com.rvassistant.android.model.ConnectionMode
import com.rvassistant.android.model.ConversationEntry
import com.rvassistant.android.model.DeviceStatus
import com.rvassistant.android.model.GroundedSource
import com.rvassistant.android.model.PendingMessageConfirmation
import com.rvassistant.android.voice.RvVoiceController
import com.rvassistant.android.voice.RvWakeWordService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class RvViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val settingsRepo = SettingsRepository(appContext)
    private val keyStore = SecureKeyStore(appContext)
    private val backendClient = GeminiBackendClient()
    private val directClient = DirectGeminiClient()
    private val actionExecutor = RvActionExecutor(appContext, backendClient, directClient)

    private val _apiKeySaved = MutableStateFlow(keyStore.hasApiKey())
    val apiKeySaved: StateFlow<Boolean> = _apiKeySaved

    val settings: StateFlow<AssistantSettings> = settingsRepo.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AssistantSettings(backendBaseUrl = com.rvassistant.android.BuildConfig.DEFAULT_BACKEND_URL)
    )

    private val _messages = MutableStateFlow(
        listOf(
            ConversationEntry(
                id = "welcome-1",
                role = "assistant",
                text = "Haan, batao kya karna hai? Tap the microphone or type a command in Hindi, English, or Hinglish.",
                timestamp = nowLabel()
            )
        )
    )
    val messages: StateFlow<List<ConversationEntry>> = _messages

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel

    private val _liveTranscript = MutableStateFlow("")
    val liveTranscript: StateFlow<String> = _liveTranscript

    private val _voiceError = MutableStateFlow<String?>(null)
    val voiceError: StateFlow<String?> = _voiceError

    private val _pendingConfirmation = MutableStateFlow<PendingMessageConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingMessageConfirmation?> = _pendingConfirmation

    private val _backendTest = MutableStateFlow<BackendTestResult?>(null)
    val backendTest: StateFlow<BackendTestResult?> = _backendTest

    private val _testingBackend = MutableStateFlow(false)
    val testingBackend: StateFlow<Boolean> = _testingBackend

    private val _permRefreshTick = MutableStateFlow(0)

    val deviceStatus: StateFlow<DeviceStatus> = combine(
        RvAccessibilityService.isConnected,
        RvAccessibilityService.foregroundPackage,
        RvWakeWordService.isRunning,
        RvWakeWordService.engineStatus,
        _permRefreshTick
    ) { axConnected, fgPkg, wakeRunning, wakeStatus, _ ->
        val micGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val powerMgr = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryOk = powerMgr?.isIgnoringBatteryOptimizations(appContext.packageName) ?: false
        val fgLabel = RvAccessibilityService.instance?.getForegroundAppLabel()?.second.orEmpty()
            .ifBlank { fgPkg }

        DeviceStatus(
            micPermissionGranted = micGranted,
            notificationsGranted = notifGranted,
            accessibilityConnected = axConnected,
            foregroundPackage = fgPkg,
            foregroundAppLabel = fgLabel,
            batteryUnrestricted = batteryOk,
            wakeServiceRunning = wakeRunning,
            wakeEngineStatus = wakeStatus
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DeviceStatus())

    private val voiceController = RvVoiceController(
        context = appContext,
        onTranscript = { text ->
            _liveTranscript.value = ""
            sendCommand(text)
        },
        onPartial = { partial -> _liveTranscript.value = partial },
        onRmsLevel = { rms -> _rmsLevel.value = rms },
        onListeningChanged = { active -> _isListening.value = active },
        onSpeakingChanged = { active -> _isSpeaking.value = active },
        onSpeechFinished = {
            if (settings.value.continuousMode && !emergencyStopped) {
                startListening()
            }
        },
        onError = { msg -> _voiceError.value = msg }
    )

    private var emergencyStopped = false

    private val wakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == RvWakeWordService.ACTION_WAKE_TRIGGERED && !emergencyStopped) {
                appendMessage(role = "assistant", text = "Haan, batao kya karna hai?")
                if (settings.value.autoSpeak) voiceController.speak("Haan, batao kya karna hai?")
                startListening()
            }
        }
    }

    init {
        val filter = IntentFilter(RvWakeWordService.ACTION_WAKE_TRIGGERED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(wakeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            appContext.registerReceiver(wakeReceiver, filter)
        }

        viewModelScope.launch {
            settings.collect { s ->
                voiceController.configure(s.language.speechLocale, s.speechRate)
            }
        }
    }

    fun refreshPermissions() {
        _permRefreshTick.value += 1
    }

    fun clearVoiceError() {
        _voiceError.value = null
    }

    fun toggleMic() {
        if (_isListening.value) {
            voiceController.stopListening()
        } else {
            startListening()
        }
    }

    fun startListening() {
        val micGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!micGranted) {
            _voiceError.value = "Grant Microphone permission first in Permissions tab."
            return
        }
        emergencyStopped = false
        _voiceError.value = null
        voiceController.configure(settings.value.language.speechLocale, settings.value.speechRate)
        voiceController.startListening()
    }

    fun stopSpeaking() {
        voiceController.stopSpeaking()
    }

    fun toggleWakeWordService() {
        val running = RvWakeWordService.isRunning.value
        if (running) {
            val stopIntent = Intent(appContext, RvWakeWordService::class.java).apply {
                action = RvWakeWordService.ACTION_STOP
            }
            appContext.startService(stopIntent)
            updateSettings { it.copy(wakeWordEnabled = false) }
        } else {
            val micGranted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!micGranted) {
                _voiceError.value = "Grant Microphone permission before enabling Wake Word service."
                return
            }
            val startIntent = Intent(appContext, RvWakeWordService::class.java)
            ContextCompat.startForegroundService(appContext, startIntent)
            updateSettings { it.copy(wakeWordEnabled = true) }
        }
    }

    fun sendCommand(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || _isThinking.value) return
        emergencyStopped = false
        voiceController.stopSpeaking()
        _voiceError.value = null
        appendMessage(role = "user", text = text)
        _isThinking.value = true

        viewModelScope.launch {
            try {
                val activeSettings = settingsRepo.settingsFlow.first()
                val directApiKey = if (activeSettings.connectionMode == ConnectionMode.DIRECT_KEY) {
                    keyStore.getApiKey()
                } else {
                    ""
                }
                val screenContext = buildRealScreenContext(activeSettings)
                val turn = if (activeSettings.connectionMode == ConnectionMode.DIRECT_KEY) {
                    directClient.sendTurn(
                        apiKey = directApiKey,
                        message = text,
                        modelId = activeSettings.model.id,
                        languageCode = activeSettings.language.code,
                        screenContext = screenContext,
                        history = _messages.value.takeLast(6)
                    )
                } else {
                    backendClient.sendTurn(
                        baseUrl = activeSettings.backendBaseUrl,
                        message = text,
                        modelId = activeSettings.model.id,
                        languageCode = activeSettings.language.code,
                        screenContext = screenContext,
                        history = _messages.value.takeLast(6)
                    )
                }

                if (emergencyStopped) return@launch

                if (!turn.ok) {
                    appendMessage(
                        role = "assistant",
                        text = turn.error ?: "Request failed.",
                        isError = true
                    )
                    return@launch
                }

                val actionRecords = mutableListOf<ActionRecord>()
                val sources = mutableListOf<GroundedSource>()
                val spokenParts = mutableListOf<String>()

                for (call in turn.toolCalls) {
                    val outcome = actionExecutor.execute(call, activeSettings, directApiKey)
                    actionRecords.add(
                        ActionRecord(
                            id = call.id,
                            name = call.name,
                            status = outcome.status,
                            summary = outcome.summary,
                            externalUrl = outcome.externalUrl,
                            realDevice = true,
                            timestamp = nowLabel()
                        )
                    )
                    sources.addAll(outcome.sources)
                    if (outcome.speechText.isNotBlank()) spokenParts.add(outcome.speechText)
                    if (outcome.requiresConfirmation != null) {
                        _pendingConfirmation.value = outcome.requiresConfirmation
                    }
                }

                val finalReply = when {
                    turn.reply.isNotBlank() -> turn.reply
                    spokenParts.isNotEmpty() -> spokenParts.joinToString(" ")
                    else -> "Command processed."
                }

                appendMessage(
                    role = "assistant",
                    text = finalReply,
                    actions = actionRecords,
                    sources = sources
                )
                if (activeSettings.autoSpeak) {
                    voiceController.speak(finalReply)
                }
            } finally {
                _isThinking.value = false
            }
        }
    }

    fun approvePendingMessage() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        val outcome = actionExecutor.launchApprovedMessageDraft(pending)
        appendMessage(
            role = "assistant",
            text = outcome.summary,
            actions = listOf(
                ActionRecord(
                    id = "confirm_${System.currentTimeMillis()}",
                    name = "prepare_message",
                    status = outcome.status,
                    summary = outcome.summary,
                    externalUrl = outcome.externalUrl,
                    realDevice = true,
                    timestamp = nowLabel()
                )
            ),
            isError = !outcome.ok
        )
    }

    fun cancelPendingMessage() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        appendMessage(
            role = "system",
            text = "Cancelled message draft to ${pending.recipient}. Nothing was opened or sent."
        )
    }

    fun emergencyStop() {
        emergencyStopped = true
        voiceController.emergencyStop()
        _pendingConfirmation.value = null
        if (RvWakeWordService.isRunning.value) {
            appContext.startService(
                Intent(appContext, RvWakeWordService::class.java).apply {
                    action = RvWakeWordService.ACTION_STOP
                }
            )
        }
        updateSettings { it.copy(wakeWordEnabled = false) }
        appendMessage(
            role = "system",
            text = "Emergency Stop activated — microphone, speech playback, wake service, and pending approvals stopped immediately."
        )
    }

    fun saveApiKey(rawKey: String): Boolean {
        val saved = keyStore.saveApiKey(rawKey)
        _apiKeySaved.value = keyStore.hasApiKey()
        _backendTest.value = null
        return saved
    }

    fun clearApiKey() {
        keyStore.clearApiKey()
        _apiKeySaved.value = false
        _backendTest.value = null
    }

    fun testBackendConnection() {
        viewModelScope.launch {
            _testingBackend.value = true
            try {
                val s = settingsRepo.settingsFlow.first()
                _backendTest.value = if (s.connectionMode == ConnectionMode.DIRECT_KEY) {
                    directClient.testConnection(keyStore.getApiKey(), s.model.id)
                } else {
                    backendClient.testConnection(s.backendBaseUrl, s.model.id)
                }
            } finally {
                _testingBackend.value = false
            }
        }
    }

    fun updateSettings(transform: (AssistantSettings) -> AssistantSettings) {
        viewModelScope.launch {
            settingsRepo.update(transform)
        }
    }

    fun clearHistory() {
        _messages.value = listOf(
            ConversationEntry(
                id = "welcome_${System.currentTimeMillis()}",
                role = "assistant",
                text = "History cleared. Bolo, kya karna hai?",
                timestamp = nowLabel()
            )
        )
    }

    private fun buildRealScreenContext(activeSettings: AssistantSettings): String {
        val ax = RvAccessibilityService.instance
            ?: return "Android AccessibilityService not connected."
        val (pkg, label) = ax.getForegroundAppLabel()
        if (!activeSettings.allowScreenRead) {
            return "Foreground app: $label ($pkg). Screen text reading disabled by user consent."
        }
        val nodes = ax.collectVisibleNodes(15).joinToString(", ") { n ->
            if (n.sensitive) "[REDACTED]" else n.label
        }
        return "Foreground app: $label ($pkg). Visible non-sensitive nodes: $nodes"
    }

    private fun appendMessage(
        role: String,
        text: String,
        actions: List<ActionRecord> = emptyList(),
        sources: List<GroundedSource> = emptyList(),
        isError: Boolean = false
    ) {
        val entry = ConversationEntry(
            id = UUID.randomUUID().toString(),
            role = role,
            text = text,
            timestamp = nowLabel(),
            actions = actions,
            sources = sources,
            isError = isError
        )
        _messages.value = (_messages.value + entry).takeLast(60)
    }

    private fun nowLabel(): String =
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())

    override fun onCleared() {
        runCatching { appContext.unregisterReceiver(wakeReceiver) }
        voiceController.release()
        super.onCleared()
    }
}
