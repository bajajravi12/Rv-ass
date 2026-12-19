package com.rvassistant.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rvassistant.android.model.AssistantSettings
import com.rvassistant.android.model.BackendTestResult
import com.rvassistant.android.model.ConnectionMode
import com.rvassistant.android.model.GeminiModel
import com.rvassistant.android.model.VoiceLanguage
import com.rvassistant.android.ui.theme.RvColors

@Composable
fun SettingsScreen(
    settings: AssistantSettings,
    apiKeySaved: Boolean,
    backendTest: BackendTestResult?,
    testingBackend: Boolean,
    discoveredModels: List<String>,
    discoveringModels: Boolean,
    onUpdate: ((AssistantSettings) -> AssistantSettings) -> Unit,
    onSaveApiKey: (String) -> Boolean,
    onClearApiKey: () -> Unit,
    onDiscoverModels: () -> Unit,
    onTestBackend: () -> Unit,
    onClearHistory: () -> Unit
) {
    var apiKeyDraft by remember { mutableStateOf("") }
    var apiKeyNotice by remember { mutableStateOf<String?>(null) }
    var urlDraft by remember(settings.backendBaseUrl) { mutableStateOf(settings.backendBaseUrl) }
    var wakeDraft by remember(settings.wakeWordPhrase) { mutableStateOf(settings.wakeWordPhrase) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(RvColors.Canvas),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text("Settings, Privacy & AI Key", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = RvColors.TextPrimary)
                Text(
                    "No API key is bundled in the APK or GitHub. Each user enters their own Gemini key (encrypted locally on-device) or connects a backend proxy.",
                    fontSize = 13.sp,
                    color = RvColors.TextSecondary
                )
            }
        }

        // Connection Mode & Gemini Config Section
        item {
            val activeDirectModel = settings.effectiveModelId()
            val modeModels = if (settings.connectionMode == ConnectionMode.DIRECT_KEY) {
                listOf(GeminiModel.HELIUM, GeminiModel.FLASH_LITE, GeminiModel.FLASH_25, GeminiModel.FLASH_25_LITE)
            } else {
                listOf(GeminiModel.HELIUM, GeminiModel.FLASH_LITE)
            }

            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = RvColors.Surface),
                border = BorderStroke(1.dp, RvColors.BorderHairline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Connection Mode", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RvColors.TextPrimary)

                    ConnectionMode.entries.forEach { mode ->
                        OutlinedButton(
                            onClick = {
                                val defaultModel = GeminiModel.HELIUM
                                onUpdate { current ->
                                    current.copy(
                                        connectionMode = mode,
                                        model = defaultModel
                                    )
                                }
                            },
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(
                                1.dp,
                                if (settings.connectionMode == mode) RvColors.AccentPrimary else RvColors.BorderHairline
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (settings.connectionMode == mode) RvColors.AccentSoft else RvColors.Surface
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                mode.label,
                                fontSize = 12.sp,
                                color = if (settings.connectionMode == mode) RvColors.AccentPrimary else RvColors.TextPrimary
                            )
                        }
                    }

                    HorizontalDivider(color = RvColors.BorderHairline)

                    if (settings.connectionMode == ConnectionMode.DIRECT_KEY) {
                        Text("Your Personal Gemini API Key", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = RvColors.TextPrimary)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (apiKeySaved) RvColors.SuccessSoft else RvColors.Canvas
                        ) {
                            Text(
                                text = if (apiKeySaved) {
                                    "Key saved encrypted on device (Android Keystore AES-256-GCM)"
                                } else {
                                    "No API key saved yet. Create a free key in Google AI Studio and paste it below."
                                },
                                fontSize = 11.sp,
                                color = if (apiKeySaved) RvColors.SuccessPrimary else RvColors.TextSecondary,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                        OutlinedTextField(
                            value = apiKeyDraft,
                            onValueChange = { apiKeyDraft = it },
                            label = { Text("Paste Gemini API Key") },
                            placeholder = { Text("AIza...") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val cleaned = apiKeyDraft.trim()
                                    if (cleaned.isEmpty()) {
                                        apiKeyNotice = "Paste a valid Gemini API key first."
                                    } else {
                                        val ok = onSaveApiKey(cleaned)
                                        apiKeyDraft = ""
                                        apiKeyNotice = if (ok) "API key encrypted and saved locally." else "Could not encrypt API key on this device."
                                    }
                                },
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Save Key", fontSize = 12.sp)
                            }
                            if (apiKeySaved) {
                                OutlinedButton(
                                    onClick = {
                                        onClearApiKey()
                                        apiKeyDraft = ""
                                        apiKeyNotice = "API key removed from this device."
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, Color(0xFFFCA5A5)),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = RvColors.DangerSoft,
                                        contentColor = RvColors.DangerPrimary
                                    )
                                ) {
                                    Text("Remove", fontSize = 12.sp)
                                }
                            }
                            Button(
                                onClick = {
                                    val cleaned = apiKeyDraft.trim()
                                    if (cleaned.isNotEmpty()) {
                                        onSaveApiKey(cleaned)
                                        apiKeyDraft = ""
                                    }
                                    apiKeyNotice = null
                                    onTestBackend()
                                },
                                enabled = !testingBackend,
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = RvColors.AccentPrimary)
                            ) {
                                if (testingBackend) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.White)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(if (testingBackend) "Testing..." else "Test", fontSize = 12.sp)
                            }
                        }
                        if (apiKeyNotice != null) {
                            Text(apiKeyNotice.orEmpty(), fontSize = 11.sp, color = RvColors.TextSecondary)
                        }
                        Text(
                            "Stored strictly inside Android Keystore on this phone. Never sent to GitHub or any RV server.",
                            fontSize = 11.sp,
                            color = RvColors.TextSecondary
                        )
                    } else {
                        Text("Gemini Backend Proxy", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = RvColors.TextPrimary)
                        OutlinedTextField(
                            value = urlDraft,
                            onValueChange = { urlDraft = it },
                            label = { Text("Backend Base URL (HTTPS or 127.0.0.1)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onUpdate { it.copy(backendBaseUrl = urlDraft.trim().trimEnd('/')) } },
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Save URL", fontSize = 12.sp)
                            }
                            Button(
                                onClick = {
                                    onUpdate { it.copy(backendBaseUrl = urlDraft.trim().trimEnd('/')) }
                                    onTestBackend()
                                },
                                enabled = !testingBackend,
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = RvColors.AccentPrimary)
                            ) {
                                if (testingBackend) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.White)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(if (testingBackend) "Testing..." else "Test Connection", fontSize = 12.sp)
                            }
                        }
                    }

                    if (backendTest != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (backendTest.ok) RvColors.SuccessSoft else RvColors.DangerSoft
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                Text(
                                    "${if (backendTest.ok) "Connected" else "Failed"} · ${backendTest.model}" +
                                        (backendTest.latencyMs?.let { " · ${it}ms" } ?: ""),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (backendTest.ok) RvColors.SuccessPrimary else RvColors.DangerPrimary
                                )
                                Text(backendTest.message, fontSize = 11.sp, color = RvColors.TextSecondary)
                            }
                        }
                    }

                    HorizontalDivider(color = RvColors.BorderHairline)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Gemini Model", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = RvColors.TextSecondary)
                            Text("Active: $activeDirectModel", fontSize = 11.sp, color = RvColors.AccentPrimary)
                        }
                        if (settings.connectionMode == ConnectionMode.DIRECT_KEY && apiKeySaved) {
                            OutlinedButton(
                                onClick = onDiscoverModels,
                                enabled = !discoveringModels,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(if (discoveringModels) "Checking..." else "Auto-detect", fontSize = 11.sp)
                            }
                        }
                    }

                    if (settings.connectionMode == ConnectionMode.DIRECT_KEY && discoveredModels.isNotEmpty()) {
                        Text(
                            "Models enabled on your API key:",
                            fontSize = 11.sp,
                            color = RvColors.SuccessPrimary
                        )
                        discoveredModels.take(6).forEach { modelId ->
                            val selected = activeDirectModel == modelId
                            OutlinedButton(
                                onClick = { onUpdate { it.copy(customDirectModelId = modelId) } },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (selected) RvColors.AccentPrimary else RvColors.BorderHairline),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (selected) RvColors.AccentSoft else RvColors.Surface
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(modelId, fontSize = 12.sp, color = if (selected) RvColors.AccentPrimary else RvColors.TextPrimary)
                            }
                        }
                    } else {
                        modeModels.forEach { m ->
                            val selected = activeDirectModel == m.id
                            OutlinedButton(
                                onClick = {
                                    onUpdate { it.copy(model = m, customDirectModelId = m.id) }
                                },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (selected) RvColors.AccentPrimary else RvColors.BorderHairline),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (selected) RvColors.AccentSoft else RvColors.Surface
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(m.label, fontSize = 12.sp, color = if (selected) RvColors.AccentPrimary else RvColors.TextPrimary)
                            }
                        }
                    }
                }
            }
        }

        // Voice & Language Section
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = RvColors.Surface),
                border = BorderStroke(1.dp, RvColors.BorderHairline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Voice & Language", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RvColors.TextPrimary)
                    VoiceLanguage.entries.forEach { lang ->
                        OutlinedButton(
                            onClick = { onUpdate { it.copy(language = lang) } },
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (settings.language == lang) RvColors.AccentPrimary else RvColors.BorderHairline),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (settings.language == lang) RvColors.AccentSoft else RvColors.Surface
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(lang.label, fontSize = 12.sp, color = if (settings.language == lang) RvColors.AccentPrimary else RvColors.TextPrimary)
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Speech Speed", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("${"%.2f".format(settings.speechRate)}x", fontSize = 12.sp, color = RvColors.TextSecondary)
                    }
                    Slider(
                        value = settings.speechRate,
                        onValueChange = { r -> onUpdate { it.copy(speechRate = r) } },
                        valueRange = 0.7f..1.5f,
                        colors = SliderDefaults.colors(thumbColor = RvColors.AccentPrimary, activeTrackColor = RvColors.AccentPrimary)
                    )

                    OutlinedTextField(
                        value = wakeDraft,
                        onValueChange = { wakeDraft = it },
                        label = { Text("Wake Phrase (Default: Hello RV)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = { onUpdate { it.copy(wakeWordPhrase = wakeDraft.trim().ifBlank { "Hello RV" }) } },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Save Wake Phrase", fontSize = 12.sp)
                    }

                    ToggleSetting(
                        title = "Speak replies aloud (TTS)",
                        desc = "Natural Android TextToSpeech with instant interrupt support.",
                        checked = settings.autoSpeak,
                        onChange = { v -> onUpdate { it.copy(autoSpeak = v) } }
                    )
                    ToggleSetting(
                        title = "Continuous active session",
                        desc = "Re-open mic briefly after reply while session is active.",
                        checked = settings.continuousMode,
                        onChange = { v -> onUpdate { it.copy(continuousMode = v) } }
                    )
                }
            }
        }

        // Privacy & Consent Section
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = RvColors.Surface),
                border = BorderStroke(1.dp, RvColors.BorderHairline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Automation Consent & Privacy", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RvColors.TextPrimary)
                    ToggleSetting(
                        title = "Allow screen text reading",
                        desc = "Off by default. When enabled, non-sensitive visible text can be shared on demand; OTPs & passwords remain redacted.",
                        checked = settings.allowScreenRead,
                        onChange = { v -> onUpdate { it.copy(allowScreenRead = v) } }
                    )
                    ToggleSetting(
                        title = "Allow Accessibility tap/type/scroll",
                        desc = "Disabling blocks click_element, enter_text, and scroll_screen tool calls.",
                        checked = settings.allowAccessibilityControl,
                        onChange = { v -> onUpdate { it.copy(allowAccessibilityControl = v) } }
                    )
                    ToggleSetting(
                        title = "Require confirmation for messages",
                        desc = "Always show final draft before opening WhatsApp or Share sheet.",
                        checked = settings.confirmMessages,
                        onChange = { v -> onUpdate { it.copy(confirmMessages = v) } }
                    )
                }
            }
        }

        // Attribution & Clear History
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = RvColors.Surface),
                border = BorderStroke(1.dp, RvColors.BorderHairline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "MIT License Attribution: Adapted from fundotinc/joyride (Copyright © 2026 Thomas Dimson and contributors). Independent RV Assistant build; not affiliated with OpenAI.",
                        fontSize = 11.sp,
                        color = RvColors.TextSecondary
                    )
                    OutlinedButton(
                        onClick = onClearHistory,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Color(0xFFFCA5A5)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = RvColors.DangerSoft,
                            contentColor = RvColors.DangerPrimary
                        )
                    ) {
                        Text("Clear Conversation History", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleSetting(
    title: String,
    desc: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = RvColors.TextPrimary)
            Text(desc, fontSize = 11.sp, color = RvColors.TextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = RvColors.AccentPrimary)
        )
    }
}
