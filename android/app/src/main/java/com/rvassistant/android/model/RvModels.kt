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

enum class GeminiModel(val id: String, val label: String) {
    HELIUM("gemini-helium", "gemini-helium (Fast reasoning & tools)"),
    FLASH_LITE("gemini-3.5-flash-lite", "gemini-3.5-flash-lite (Lowest latency)");

    companion object {
        fun fromId(id: String): GeminiModel =
            entries.firstOrNull { it.id == id } ?: HELIUM
    }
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
    val targetApp: String = "whatsapp"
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
    val model: GeminiModel = GeminiModel.HELIUM,
    val language: VoiceLanguage = VoiceLanguage.HINGLISH,
    val speechRate: Float = 1.0f,
    val wakeWordPhrase: String = "Hello RV",
    val wakeWordSensitivity: Float = 0.7f,
    val wakeWordEnabled: Boolean = false,
    val autoSpeak: Boolean = true,
    val continuousMode: Boolean = false,
    val allowScreenRead: Boolean = false,
    val allowAccessibilityControl: Boolean = true,
    val confirmMessages: Boolean = true
)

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
    val accessibilityConnected: Boolean = false,
    val foregroundPackage: String = "",
    val foregroundAppLabel: String = "",
    val batteryUnrestricted: Boolean = false,
    val wakeServiceRunning: Boolean = false,
    val wakeEngineStatus: String = "Offline KWS model not bundled"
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
