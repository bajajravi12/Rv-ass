package com.rvassistant.android.model

enum class VoiceLanguage(val code: String, val label: String, val speechLocale: String) {
    HINGLISH("hinglish", "Hinglish (Mixed Hindi + English)", "en-IN"),
    HINDI("hi-IN", "Hindi (hi-IN · Devanagari)", "hi-IN"),
    ENGLISH_IN("en-IN", "English (India · en-IN)", "en-IN"),
    ENGLISH_US("en-US", "English (US · en-US)", "en-US");

    companion object {
        fun fromCode(code: String): VoiceLanguage =
            entries.firstOrNull { it.code == code } ?: HINGLISH
    }
}

enum class ConnectionMode(val code: String, val label: String) {
    DIRECT_KEY("direct_key", "Direct Gemini API Key (No server needed)"),
    BACKEND_PROXY("backend_proxy", "Backend Proxy (HTTPS or Termux)");

    companion object {
        fun fromCode(code: String): ConnectionMode =
            entries.firstOrNull { it.code == code } ?: DIRECT_KEY
    }
}

enum class GeminiModel(val id: String, val label: String) {
    HELIUM("gemini-helium", "gemini-helium (Recommended · Tools & Search)"),
    FLASH_LITE("gemini-3.5-flash-lite", "gemini-3.5-flash-lite (Fastest response)"),
    FLASH_25("gemini-2.5-flash", "gemini-2.5-flash (Legacy fallback)"),
    FLASH_25_LITE("gemini-2.5-flash-lite", "gemini-2.5-flash-lite (Legacy lite)");

    companion object {
        fun fromId(id: String): GeminiModel =
            entries.firstOrNull { it.id == id } ?: HELIUM
    }
}

enum class OperatingMode(val code: String, val label: String) {
    HYBRID("hybrid", "Hybrid (Offline + Online)"),
    OFFLINE_ONLY("offline_only", "Offline Only (Local Engine)");

    companion object {
        fun fromCode(code: String): OperatingMode =
            entries.firstOrNull { it.code == code } ?: HYBRID
    }
}

enum class AssistantState(val label: String) {
    STANDBY("Standby"),
    WAKE_DETECTED("Wake Detected"),
    LISTENING("Listening"),
    PROCESSING("Processing"),
    SPEAKING("Speaking"),
    ERROR("Error")
}

enum class MainTab(val label: String) {
    ASSISTANT("Assistant"),
    PERMISSIONS("Permissions"),
    SETTINGS("Settings")
}

enum class ActionStatus {
    EXECUTED,
    AWAITING_CONFIRMATION,
    PERMISSION_REQUIRED,
    BLOCKED,
    FAILED,
    CANCELLED
}

data class ToolCall(
    val id: String,
    val name: String,
    val args: Map<String, Any?>
)

data class ActionRecord(
    val id: String,
    val name: String,
    val status: ActionStatus,
    val summary: String,
    val externalUrl: String? = null,
    val realDevice: Boolean = true,
    val timestamp: String
)

data class GroundedSource(
    val title: String,
    val url: String
)

data class ConversationEntry(
    val id: String,
    val role: String, // "user", "assistant", "system"
    val text: String,
    val timestamp: String,
    val actions: List<ActionRecord> = emptyList(),
    val sources: List<GroundedSource> = emptyList(),
    val isError: Boolean = false
)

data class PendingMessageConfirmation(
    val id: String,
    val recipient: String,
    val message: String,
    val prompt: String,
    val targetApp: String = "whatsapp",
    val kind: String = "message" // "message" or "call"
)

data class BackendTestResult(
    val ok: Boolean,
    val model: String,
    val latencyMs: Long? = null,
    val message: String,
    val timestamp: String
)

data class AssistantSettings(
    val backendBaseUrl: String,
    val connectionMode: ConnectionMode = ConnectionMode.DIRECT_KEY,
    val operatingMode: OperatingMode = OperatingMode.HYBRID,
    val model: GeminiModel = GeminiModel.HELIUM,
    val customDirectModelId: String = "",
    val language: VoiceLanguage = VoiceLanguage.HINGLISH,
    val speechRate: Float = 1.0f,
    val wakeWordPhrase: String = "Only Rv",
    val wakeWordSensitivity: Float = 0.7f,
    val wakeWordEnabled: Boolean = false,
    val autoSpeak: Boolean = true,
    val continuousMode: Boolean = false,
    val allowScreenRead: Boolean = false,
    val allowAccessibilityControl: Boolean = true,
    val confirmMessages: Boolean = true
) {
    fun effectiveModelId(): String =
        if (connectionMode == ConnectionMode.DIRECT_KEY && customDirectModelId.isNotBlank()) {
            customDirectModelId.trim()
        } else {
            model.id
        }
}

data class ScreenNodeSnapshot(
    val label: String,
    val className: String,
    val clickable: Boolean,
    val editable: Boolean,
    val sensitive: Boolean,
    val value: String
)

data class DeviceStatus(
    val micPermissionGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val overlayGranted: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val foregroundPackage: String = "",
    val foregroundAppLabel: String = "",
    val batteryUnrestricted: Boolean = false,
    val wakeServiceRunning: Boolean = false,
    val wakeEngineStatus: String = "Mic permission required for wake word",
    val modelStatus: String = "Not checked",
    val assistantState: AssistantState = AssistantState.STANDBY,
    val isOnline: Boolean = true
)

data class ActionOutcome(
    val ok: Boolean,
    val status: ActionStatus,
    val summary: String,
    val speechText: String = summary,
    val externalUrl: String? = null,
    val requiresConfirmation: PendingMessageConfirmation? = null,
    val sources: List<GroundedSource> = emptyList()
)

object AarviPersona {
    const val NAME = "AARVI"
    const val DEFAULT_WAKE_PHRASE = "Only Rv"
    const val WAKE_REPLY = "Haan Boss!"
    const val UNDERSTOOD_REPLY = "Okay Boss!"
    const val DONE_REPLY = "Ho gaya Boss!"
    const val WAITING_REPLY = "Bolo Boss!"
    const val UNCLEAR_REPLY = "Boss, dobara bolo."
    const val OFFLINE_REPLY = "Boss, abhi internet nahi hai. Main offline mode mein hoon."
    const val OFFLINE_ONLY_REPLY = "Boss, main abhi offline mode mein hoon. Local commands hi chala sakti hoon."
}
