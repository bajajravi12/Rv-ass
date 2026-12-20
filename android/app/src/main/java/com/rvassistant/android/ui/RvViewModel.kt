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
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rvassistant.android.automation.RvAccessibilityService
import com.rvassistant.android.automation.RvActionExecutor
import com.rvassistant.android.automation.RvLocalCommandRouter
import com.rvassistant.android.data.DirectGeminiClient
import com.rvassistant.android.data.GeminiBackendClient
import com.rvassistant.android.data.SecureKeyStore
import com.rvassistant.android.data.SettingsRepository
import com.rvassistant.android.model.ActionRecord
import com.rvassistant.android.model.ActionStatus
import com.rvassistant.android.model.AarviPersona
import com.rvassistant.android.model.AssistantSettings
import com.rvassistant.android.model.AssistantState
import com.rvassistant.android.model.BackendTestResult
import com.rvassistant.android.model.ConnectionMode
import com.rvassistant.android.model.ConversationEntry
import com.rvassistant.android.model.DeviceStatus
import com.rvassistant.android.model.GroundedSource
import com.rvassistant.android.model.OperatingMode
import com.rvassistant.android.model.PendingMessageConfirmation
import com.rvassistant.android.voice.RvVoiceController
import com.rvassistant.android.voice.RvWakeWordService
import com.rvassistant.android.voice.VoskWakeWordEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

    private val _keySlotsSaved = MutableStateFlow(keyStore.getKeySlotsStatus())
    val keySlotsSaved: StateFlow<List<Boolean>> = _keySlotsSaved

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
                text = "Haan Boss! Main AARVI hoon. \"Vini\" bolo ya mic tap karke Hindi, Hinglish ya English mein command do.",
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

    private val _discoveredModels = MutableStateFlow<List<String>>(emptyList())
    val discoveredModels: StateFlow<List<String>> = _discoveredModels

    private val _discoveringModels = MutableStateFlow(false)
    val discoveringModels: StateFlow<Boolean> = _discoveringModels

    private val _downloadingModel = MutableStateFlow(false)
    val downloadingModel: StateFlow<Boolean> = _downloadingModel

    private val _wakeWordFeedback = MutableStateFlow<String?>(null)
    val wakeWordFeedback: StateFlow<String?> = _wakeWordFeedback

    private val _permRefreshTick = MutableStateFlow(0)

    val deviceStatus: StateFlow<DeviceStatus> = combine(
        RvAccessibilityService.isConnected,
        RvAccessibilityService.foregroundPackage,
        RvWakeWordService.isRunning,
        RvWakeWordService.engineStatus,
        combine(
            RvWakeWordService.modelStatus,
            RvWakeWordService.assistantState,
            _permRefreshTick
        ) { mStatus, aState, tick -> Triple(mStatus, aState, tick) }
    ) { axConnected, fgPkg, wakeRunning, wakeStatus, extra ->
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
        val overlayOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(appContext)
        } else {
            true
        }
        val fgLabel = RvAccessibilityService.instance?.getForegroundAppLabel()?.second.orEmpty()
            .ifBlank { fgPkg }

        DeviceStatus(
            micPermissionGranted = micGranted,
            notificationsGranted = notifGranted,
            overlayGranted = overlayOk,
            accessibilityConnected = axConnected,
            foregroundPackage = fgPkg,
            foregroundAppLabel = fgLabel,
            batteryUnrestricted = batteryOk,
            wakeServiceRunning = wakeRunning,
            wakeEngineStatus = wakeStatus,
            modelStatus = extra.first.ifBlank { VoskWakeWordEngine.inspectModelStatus(appContext) },
            assistantState = extra.second,
            isOnline = RvActionExecutor.isOnline(appContext)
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
        onListeningChanged = { active ->
            _isListening.value = active
            if (!active && RvWakeWordService.isRunning.value && !emergencyStopped) {
                sendWakeServiceAction(RvWakeWordService.ACTION_RESUME)
            }
        },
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
                val remainder = intent.getStringExtra(RvWakeWordService.EXTRA_WAKE_REMAINDER).orEmpty()
                appendMessage(
                    role = "assistant",
                    text = if (remainder.isNotBlank()) "Heard wake command: \"$remainder\"" else AarviPersona.WAKE_REPLY
                )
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

        RvWakeWordService.notifyModelStatus(VoskWakeWordEngine.inspectModelStatus(appContext))

        viewModelScope.launch {
            settings.collect { s ->
                voiceController.configure(s.language.speechLocale, s.speechRate)
                RvWakeWordService.wakePhrase = s.wakeWordPhrase
                RvWakeWordService.wakeSensitivity = s.wakeWordSensitivity
            }
        }

        // Keep wake word service active in background automatically once Mic permission is granted
        val micGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (micGranted && !RvWakeWordService.isRunning.value) {
            viewModelScope.launch {
                val saved = settingsRepo.settingsFlow.first()
                if (saved.wakeWordEnabled) {
                    startWakeWordServiceInternal()
                }
            }
        }
    }

    fun onMicPermissionGranted() {
        refreshPermissions()
        emergencyStopped = false
        if (!RvWakeWordService.isRunning.value) {
            startWakeWordServiceInternal()
        }
    }

    private fun startWakeWordServiceInternal() {
        RvWakeWordService.wakePhrase = settings.value.wakeWordPhrase
        val startIntent = Intent(appContext, RvWakeWordService::class.java)
        runCatching { ContextCompat.startForegroundService(appContext, startIntent) }
        updateSettings { it.copy(wakeWordEnabled = true) }
    }

    private fun sendWakeServiceAction(action: String) {
        if (!RvWakeWordService.isRunning.value) return
        val intent = Intent(appContext, RvWakeWordService::class.java).apply { this.action = action }
        runCatching { appContext.startService(intent) }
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
        sendWakeServiceAction(RvWakeWordService.ACTION_PAUSE)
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

                // Try instant offline local command router first (works with ZERO API key & ZERO 429/503!)
                val localMatch = RvLocalCommandRouter.match(text)
                if (localMatch != null) {
                    if (localMatch.localAction == "unlock_phone") {
                        val locked = RvActionExecutor.isDeviceLocked(appContext)
                        if (locked) {
                            appContext.startActivity(
                                Intent(appContext, com.rvassistant.android.MainActivity::class.java).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                    putExtra(com.rvassistant.android.MainActivity.EXTRA_REQUEST_DISMISS_KEYGUARD, true)
                                }
                            )
                        }
                        val msg = if (locked) localMatch.reply else "Boss, phone already unlocked hai."
                        appendMessage(role = "assistant", text = msg)
                        if (activeSettings.autoSpeak) voiceController.speak(msg)
                        return@launch
                    }
                    val toolCall = localMatch.toolCall
                    if (toolCall == null) {
                        appendMessage(role = "assistant", text = localMatch.reply)
                        if (activeSettings.autoSpeak) voiceController.speak(localMatch.reply)
                        return@launch
                    }
                    val outcome = actionExecutor.execute(toolCall, activeSettings, "")
                    val reply = outcome.speechText.ifBlank { localMatch.reply }
                    if (outcome.requiresConfirmation != null) {
                        _pendingConfirmation.value = outcome.requiresConfirmation
                    }
                    appendMessage(
                        role = "assistant",
                        text = reply,
                        actions = listOf(
                            ActionRecord(
                                id = toolCall.id,
                                name = toolCall.name,
                                status = outcome.status,
                                summary = outcome.summary,
                                externalUrl = outcome.externalUrl,
                                realDevice = true,
                                timestamp = nowLabel()
                            )
                        ),
                        sources = outcome.sources,
                        isError = !outcome.ok
                    )
                    if (activeSettings.autoSpeak) {
                        voiceController.speak(reply)
                    }
                    return@launch
                }

                // Respect Offline Only mode and live connectivity before calling Gemini
                val isOnlineQuestion = RvLocalCommandRouter.isLikelyOnlineQuestion(text)
                if (activeSettings.operatingMode == OperatingMode.OFFLINE_ONLY) {
                    val msg = if (isOnlineQuestion) {
                        AarviPersona.OFFLINE_ONLY_REPLY
                    } else {
                        "Boss, ye command samajh nahi aaya — koi bhi app kholne, tap, type, call, SMS, torch, alarm, timer ya settings bolo."
                    }
                    appendMessage(role = "assistant", text = msg)
                    if (activeSettings.autoSpeak) {
                        voiceController.speak(msg)
                    }
                    return@launch
                }
                if (!RvActionExecutor.isOnline(appContext)) {
                    val msg = if (isOnlineQuestion) {
                        AarviPersona.OFFLINE_REPLY
                    } else {
                        "Boss, ye command samajh nahi aaya — koi bhi app kholne, tap, type, call, SMS, torch, alarm, timer ya settings bolo."
                    }
                    appendMessage(role = "assistant", text = msg, isError = isOnlineQuestion)
                    if (activeSettings.autoSpeak) {
                        voiceController.speak(msg)
                    }
                    return@launch
                }

                val activeModelId = activeSettings.effectiveModelId()
                val directApiKeys = if (activeSettings.connectionMode == ConnectionMode.DIRECT_KEY) {
                    keyStore.getAllApiKeys()
                } else {
                    emptyList()
                }
                val directApiKey = directApiKeys.firstOrNull().orEmpty()
                val screenContext = buildRealScreenContext(activeSettings)
                val turn = if (activeSettings.connectionMode == ConnectionMode.DIRECT_KEY) {
                    directClient.sendTurnWithKeys(
                        apiKeys = directApiKeys,
                        message = text,
                        modelId = activeModelId,
                        languageCode = activeSettings.language.code,
                        screenContext = screenContext,
                        history = _messages.value.takeLast(6)
                    )
                } else {
                    backendClient.sendTurn(
                        baseUrl = activeSettings.backendBaseUrl,
                        message = text,
                        modelId = activeModelId,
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

                if (!turn.resolvedModel.isNullOrBlank() &&
                    activeSettings.connectionMode == ConnectionMode.DIRECT_KEY &&
                    turn.resolvedModel != activeSettings.customDirectModelId
                ) {
                    settingsRepo.update { it.copy(customDirectModelId = turn.resolvedModel) }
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
        val actionName = if (pending.kind == "call") "prepare_call" else "prepare_message"
        appendMessage(
            role = "assistant",
            text = outcome.summary,
            actions = listOf(
                ActionRecord(
                    id = "confirm_${System.currentTimeMillis()}",
                    name = actionName,
                    status = outcome.status,
                    summary = outcome.summary,
                    externalUrl = outcome.externalUrl,
                    realDevice = true,
                    timestamp = nowLabel()
                )
            ),
            isError = !outcome.ok
        )
        if (settings.value.autoSpeak && outcome.speechText.isNotBlank()) {
            voiceController.speak(outcome.speechText)
        }
    }

    fun cancelPendingMessage() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        val kindLabel = if (pending.kind == "call") "call" else "message draft"
        appendMessage(
            role = "system",
            text = "Cancelled $kindLabel to ${pending.recipient}. Nothing was opened or sent."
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

    fun saveApiKey(rawKey: String): Boolean = saveApiKeyAt(0, rawKey)

    fun saveApiKeyAt(slot: Int, rawKey: String): Boolean {
        val saved = keyStore.saveApiKeyAt(slot, rawKey)
        _apiKeySaved.value = keyStore.hasApiKey()
        _keySlotsSaved.value = keyStore.getKeySlotsStatus()
        _backendTest.value = null
        return saved
    }

    fun clearApiKey() = clearApiKeyAt(0)

    fun clearApiKeyAt(slot: Int) {
        keyStore.clearApiKeyAt(slot)
        _apiKeySaved.value = keyStore.hasApiKey()
        _keySlotsSaved.value = keyStore.getKeySlotsStatus()
        _backendTest.value = null
    }

    fun discoverAvailableModels() {
        viewModelScope.launch {
            _discoveringModels.value = true
            try {
                val keys = keyStore.getAllApiKeys()
                var models: List<String> = emptyList()
                for (k in keys) {
                    models = directClient.discoverGenerateContentModels(k)
                    if (models.isNotEmpty()) break
                }
                _discoveredModels.value = models
                if (models.isNotEmpty()) {
                    val best = models.first()
                    settingsRepo.update { it.copy(customDirectModelId = best) }
                }
            } finally {
                _discoveringModels.value = false
            }
        }
    }

    fun testBackendConnection() {
        viewModelScope.launch {
            _testingBackend.value = true
            try {
                val s = settingsRepo.settingsFlow.first()
                val result = if (s.connectionMode == ConnectionMode.DIRECT_KEY) {
                    val keys = keyStore.getAllApiKeys()
                    val res = directClient.testConnectionWithKeys(keys, s.effectiveModelId())
                    if (res.ok && res.model.isNotBlank()) {
                        settingsRepo.update { it.copy(customDirectModelId = res.model) }
                    }
                    if ((!res.ok || _discoveredModels.value.isEmpty()) && keys.isNotEmpty()) {
                        _discoveredModels.value = directClient.discoverGenerateContentModels(keys.first())
                    }
                    res
                } else {
                    backendClient.testConnection(s.backendBaseUrl, s.model.id)
                }
                _backendTest.value = result
            } finally {
                _testingBackend.value = false
            }
        }
    }

    fun downloadOfflineModel() {
        if (_downloadingModel.value) return
        viewModelScope.launch {
            _downloadingModel.value = true
            try {
                val res = withContext(Dispatchers.IO) {
                    VoskWakeWordEngine.ensureModelReady(appContext, forceRedownload = false) { progress ->
                        RvWakeWordService.notifyModelStatus(progress)
                    }
                }
                res.onSuccess {
                    RvWakeWordService.notifyModelStatus(VoskWakeWordEngine.inspectModelStatus(appContext))
                }.onFailure { err ->
                    RvWakeWordService.notifyModelStatus("Error: ${err.message ?: "download failed"}")
                }
                refreshPermissions()
            } finally {
                _downloadingModel.value = false
            }
        }
    }

    fun saveWakeWordPhrase(rawPhrase: String) {
        val clean = rawPhrase.trim().ifBlank { AarviPersona.DEFAULT_WAKE_PHRASE }
        viewModelScope.launch {
            settingsRepo.update { it.copy(wakeWordPhrase = clean) }
            RvWakeWordService.wakePhrase = clean
            if (RvWakeWordService.isRunning.value) {
                val intent = Intent(appContext, RvWakeWordService::class.java).apply {
                    action = RvWakeWordService.ACTION_UPDATE_WAKE_PHRASE
                    putExtra(RvWakeWordService.EXTRA_WAKE_PHRASE, clean)
                }
                runCatching { appContext.startService(intent) }
            }
            val vocab = withContext(Dispatchers.IO) {
                VoskWakeWordEngine.checkWakeWordVocabulary(appContext, clean)
            }
            _wakeWordFeedback.value = when (vocab.status) {
                VoskWakeWordEngine.VocabStatus.READY ->
                    if (RvWakeWordService.isRunning.value) {
                        "Active! Say \"$clean\" to wake AARVI."
                    } else {
                        "Saved \"$clean\". Start wake word listening to activate."
                    }
                VoskWakeWordEngine.VocabStatus.MISSING_WORDS ->
                    "Saved \"$clean\", but ${vocab.missingWords.joinToString(", ")} is NOT in the offline en-IN dictionary — try a common word like Jarvis, Buddy, Computer, Vini, or Hello."
                VoskWakeWordEngine.VocabStatus.MODEL_NOT_READY ->
                    "Saved \"$clean\". Download/start the offline model to test & activate it."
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
                text = "History cleared Boss. Bolo, kya karna hai?",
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
