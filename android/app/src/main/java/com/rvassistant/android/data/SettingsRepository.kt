package com.rvassistant.android.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.rvassistant.android.BuildConfig
import com.rvassistant.android.model.AssistantSettings
import com.rvassistant.android.model.ConnectionMode
import com.rvassistant.android.model.GeminiModel
import com.rvassistant.android.model.VoiceLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.rvDataStore: DataStore<Preferences> by preferencesDataStore(name = "rv_assistant_prefs")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val BACKEND_URL = stringPreferencesKey("backend_base_url")
        val CONNECTION_MODE = stringPreferencesKey("connection_mode")
        val MODEL = stringPreferencesKey("model_id")
        val CUSTOM_DIRECT_MODEL = stringPreferencesKey("custom_direct_model_id")
        val LANGUAGE = stringPreferencesKey("voice_language")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val WAKE_PHRASE = stringPreferencesKey("wake_phrase")
        val WAKE_SENSITIVITY = floatPreferencesKey("wake_sensitivity")
        val WAKE_ENABLED = booleanPreferencesKey("wake_enabled")
        val AUTO_SPEAK = booleanPreferencesKey("auto_speak")
        val CONTINUOUS_MODE = booleanPreferencesKey("continuous_mode")
        val ALLOW_SCREEN_READ = booleanPreferencesKey("allow_screen_read")
        val ALLOW_ACCESSIBILITY = booleanPreferencesKey("allow_accessibility")
        val CONFIRM_MESSAGES = booleanPreferencesKey("confirm_messages")
    }

    val settingsFlow: Flow<AssistantSettings> = context.rvDataStore.data.map { prefs ->
        AssistantSettings(
            backendBaseUrl = prefs[Keys.BACKEND_URL]?.takeIf { it.isNotBlank() }
                ?: BuildConfig.DEFAULT_BACKEND_URL,
            connectionMode = ConnectionMode.fromCode(prefs[Keys.CONNECTION_MODE] ?: ConnectionMode.DIRECT_KEY.code),
            model = GeminiModel.fromId(prefs[Keys.MODEL] ?: GeminiModel.HELIUM.id),
            customDirectModelId = prefs[Keys.CUSTOM_DIRECT_MODEL].orEmpty(),
            language = VoiceLanguage.fromCode(prefs[Keys.LANGUAGE] ?: VoiceLanguage.HINGLISH.code),
            speechRate = (prefs[Keys.SPEECH_RATE] ?: 1.0f).coerceIn(0.7f, 1.5f),
            wakeWordPhrase = prefs[Keys.WAKE_PHRASE]?.takeIf { it.isNotBlank() } ?: "Hello RV",
            wakeWordSensitivity = (prefs[Keys.WAKE_SENSITIVITY] ?: 0.7f).coerceIn(0.4f, 0.95f),
            wakeWordEnabled = prefs[Keys.WAKE_ENABLED] ?: false,
            autoSpeak = prefs[Keys.AUTO_SPEAK] ?: true,
            continuousMode = prefs[Keys.CONTINUOUS_MODE] ?: false,
            allowScreenRead = prefs[Keys.ALLOW_SCREEN_READ] ?: false,
            allowAccessibilityControl = prefs[Keys.ALLOW_ACCESSIBILITY] ?: true,
            confirmMessages = prefs[Keys.CONFIRM_MESSAGES] ?: true
        )
    }

    suspend fun update(transform: (AssistantSettings) -> AssistantSettings) {
        context.rvDataStore.edit { prefs ->
            val current = AssistantSettings(
                backendBaseUrl = prefs[Keys.BACKEND_URL]?.takeIf { it.isNotBlank() }
                    ?: BuildConfig.DEFAULT_BACKEND_URL,
                connectionMode = ConnectionMode.fromCode(prefs[Keys.CONNECTION_MODE] ?: ConnectionMode.DIRECT_KEY.code),
                model = GeminiModel.fromId(prefs[Keys.MODEL] ?: GeminiModel.HELIUM.id),
                customDirectModelId = prefs[Keys.CUSTOM_DIRECT_MODEL].orEmpty(),
                language = VoiceLanguage.fromCode(prefs[Keys.LANGUAGE] ?: VoiceLanguage.HINGLISH.code),
                speechRate = (prefs[Keys.SPEECH_RATE] ?: 1.0f).coerceIn(0.7f, 1.5f),
                wakeWordPhrase = prefs[Keys.WAKE_PHRASE]?.takeIf { it.isNotBlank() } ?: "Hello RV",
                wakeWordSensitivity = (prefs[Keys.WAKE_SENSITIVITY] ?: 0.7f).coerceIn(0.4f, 0.95f),
                wakeWordEnabled = prefs[Keys.WAKE_ENABLED] ?: false,
                autoSpeak = prefs[Keys.AUTO_SPEAK] ?: true,
                continuousMode = prefs[Keys.CONTINUOUS_MODE] ?: false,
                allowScreenRead = prefs[Keys.ALLOW_SCREEN_READ] ?: false,
                allowAccessibilityControl = prefs[Keys.ALLOW_ACCESSIBILITY] ?: true,
                confirmMessages = prefs[Keys.CONFIRM_MESSAGES] ?: true
            )
            val next = transform(current)
            prefs[Keys.BACKEND_URL] = next.backendBaseUrl.trim().trimEnd('/')
            prefs[Keys.CONNECTION_MODE] = next.connectionMode.code
            prefs[Keys.MODEL] = next.model.id
            prefs[Keys.CUSTOM_DIRECT_MODEL] = next.customDirectModelId.trim()
            prefs[Keys.LANGUAGE] = next.language.code
            prefs[Keys.SPEECH_RATE] = next.speechRate.coerceIn(0.7f, 1.5f)
            prefs[Keys.WAKE_PHRASE] = next.wakeWordPhrase.trim().ifBlank { "Hello RV" }
            prefs[Keys.WAKE_SENSITIVITY] = next.wakeWordSensitivity.coerceIn(0.4f, 0.95f)
            prefs[Keys.WAKE_ENABLED] = next.wakeWordEnabled
            prefs[Keys.AUTO_SPEAK] = next.autoSpeak
            prefs[Keys.CONTINUOUS_MODE] = next.continuousMode
            prefs[Keys.ALLOW_SCREEN_READ] = next.allowScreenRead
            prefs[Keys.ALLOW_ACCESSIBILITY] = next.allowAccessibilityControl
            prefs[Keys.CONFIRM_MESSAGES] = next.confirmMessages
        }
    }
}
