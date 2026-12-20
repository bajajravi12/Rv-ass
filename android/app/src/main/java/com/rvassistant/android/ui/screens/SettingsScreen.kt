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
import com.rvassistant.android.model.AarviPersona
import com.rvassistant.android.model.AssistantSettings
import com.rvassistant.android.model.BackendTestResult
import com.rvassistant.android.model.ConnectionMode
import com.rvassistant.android.model.DeviceStatus
import com.rvassistant.android.model.GeminiModel
import com.rvassistant.android.model.OperatingMode
import com.rvassistant.android.model.VoiceLanguage
import com.rvassistant.android.ui.theme.RvColors

@Composable
fun SettingsScreen(
    settings: AssistantSettings,
    status: DeviceStatus,
    apiKeySaved: Boolean,
    keySlotsSaved: List<Boolean>,
    backendTest: BackendTestResult?,
    testingBackend: Boolean,
    discoveredModels: List<String>,
    discoveringModels: Boolean,
    downloadingModel: Boolean,
    wakeWordFeedback: String?,
    onUpdate: ((AssistantSettings) -> AssistantSettings) -> Unit,
    onSaveWakePhrase: (String) -> Unit,
    onSaveApiKeyAt: (Int, String) -> Boolean,
    onClearApiKeyAt: (Int) -> Unit,
    onDiscoverModels: () -> Unit,
    onTestBackend: () -> Unit,
    onDownloadModel: () -> Unit,
    onClearHistory: () -> Unit
) {
    var keyDraft1 by remember { mutableStateOf("") }
    var keyDraft2 by remember { mutableStateOf("") }
    var keyDraft3 by remember { mutableStateOf("") }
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
                Text("Settings, Hybrid Mode & AI Key", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = RvColors.TextPrimary)
                Text(
                    "No API key is bundled in the APK or GitHub. Each user enters their own Gemini key (encrypted locally on-device) or uses Offline Mode for local phone controls.",
                    fontSize = 13.sp,
                    color = RvColors.TextSecondary
                )
            }
        }

        // AARVI Hybrid / Offline Mode & Status Card
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = RvColors.Surface),
                border = BorderStroke(1.dp, RvColors.BorderHairline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("AARVI Operating Mode & Status", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RvColors.TextPrimary)

                    OperatingMode.entries.forEach { opMode ->
                        val selected = settings.operatingMode == opMode
                        OutlinedButton(
                            onClick = { onUpdate { it.copy(operatingMode = opMode) } },
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (selected) RvColors.AccentPrimary else RvColors.BorderHairline),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (selected) RvColors.AccentSoft else RvColors.Surface
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(opMode.label, fontSize = 12.sp, color = if (selected) RvColors.AccentPrimary else RvColors.TextPrimary)
                        }
                    }

                    HorizontalDivider(color = RvColors.BorderHairline)

                    Text(
                        "Background listening: ${if (status.wakeServiceRunning) "Active (${status.assistantState.label})" else "Stopped"}",
                        fontSize = 12.sp,
                        color = RvColors.TextPrimary
                    )
                    Text(
                        "Network: ${if (status.isOnline) "Online" else "Offline (local commands active)"} · Gemini: ${
                            when {
                                backendTest?.ok == true -> "Connected (${backendTest.model})"
                                apiKeySaved -> "Key saved (${settings.effectiveModelId()})"
                                else -> "No key saved"
                            }
                        }",
                        fontSize = 12.sp,
                        color = RvColors.TextSecondary
                    )
                    Text(
                        "Offline Vosk model: ${status.modelStatus}",
                        fontSize = 12.sp,
                        color = RvColors.TextSecondary
                    )
                    OutlinedButton(
                        onClick = onDownloadModel,
                        enabled = !downloadingModel,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (downloadingModel) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = RvColors.AccentPrimary)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(if (downloadingModel) "Preparing Offline Model..." else "Download / Verify Offline Model", fontSize = 12.sp)
                    }
                    Text(
                        "Acoustic note: Vosk en-IN approximates \"Rv\" via phonetic grammar. Because \"Rv\" is short, lower sensitivity if you notice false triggers. See android/README.md for custom Sherpa-ONNX / openWakeWord models.",
                        fontSize = 11.sp,
                        color = RvColors.TextMuted
                    )
                }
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
                        val savedCount = keySlotsSaved.count { it }
                        val slotDrafts = listOf(keyDraft1, keyDraft2, keyDraft3)
                        val slotLabels = listOf("Primary Key #1", "Backup Key #2 (Optional)", "Backup Key #3 (Optional)")
                        val updateDraft: (Int, String) -> Unit = { idx, value ->
                            when (idx) {
                                0 -> keyDraft1 = value
                                1 -> keyDraft2 = value
                                else -> keyDraft3 = value
                            }
                        }

                        Text("Your Gemini API Keys (Auto-Failover)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = RvColors.TextPrimary)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (savedCount > 0) RvColors.SuccessSoft else RvColors.Canvas
                        ) {
                            Text(
                                text = if (savedCount > 0) {
                                    "$savedCount / 3 keys saved encrypted locally (Android Keystore). Auto-switches on 429/503 high demand."
                                } else {
                                    "No API key saved yet. Basic phone commands (open app, lock, YouTube search, data/Wi-Fi panel) still work WITHOUT a key!"
                                },
                                fontSize = 11.sp,
                                color = if (savedCount > 0) RvColors.SuccessPrimary else RvColors.TextSecondary,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }

                        for (slot in 0 until 3) {
                            val isSaved = keySlotsSaved.getOrNull(slot) == true
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = slotDrafts[slot],
                                    onValueChange = { v -> updateDraft(slot, v) },
                                    label = { Text(if (isSaved) "${slotLabels[slot]} · Saved" else slotLabels[slot]) },
                                    placeholder = { Text("AIza...") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            val cleaned = slotDrafts[slot].trim()
                                            if (cleaned.isEmpty()) {
                                                apiKeyNotice = "Paste a valid key in ${slotLabels[slot]} first."
                                            } else {
                                                val ok = onSaveApiKeyAt(slot, cleaned)
                                                updateDraft(slot, "")
                                                apiKeyNotice = if (ok) {
                                                    "Key #${slot + 1} saved encrypted on device."
                                                } else {
                                                    "Could not save Key #${slot + 1} in Android Keystore."
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(if (isSaved) "Update #${slot + 1}" else "Save #${slot + 1}", fontSize = 12.sp)
                                    }
                                    if (isSaved) {
                                        OutlinedButton(
                                            onClick = {
                                                onClearApiKeyAt(slot)
                                                updateDraft(slot, "")
                                                apiKeyNotice = "Key #${slot + 1} removed."
                                            },
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, RvColors.DangerBorder),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                containerColor = RvColors.DangerSoft,
                                                contentColor = RvColors.DangerPrimary
                                            )
                                        ) {
                                            Text("Remove", fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }

                        Button(
                            onClick = {
                                for (slot in 0 until 3) {
                                    val cleaned = slotDrafts[slot].trim()
                                    if (cleaned.isNotEmpty()) {
                                        onSaveApiKeyAt(slot, cleaned)
                                        updateDraft(slot, "")
                                    }
                                }
                                apiKeyNotice = null
                                onTestBackend()
                            },
                            enabled = !testingBackend,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = RvColors.AccentPrimary,
                                contentColor = RvColors.AccentOnPrimary
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (testingBackend) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = RvColors.AccentOnPrimary)
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(if (testingBackend) "Testing Keys & Models..." else "Test Saved Keys (Auto-Fallback)", fontSize = 12.sp)
                        }

                        if (apiKeyNotice != null) {
                            Text(apiKeyNotice.orEmpty(), fontSize = 11.sp, color = RvColors.TextSecondary)
                        }
                        Text(
                            "Note: Saving a key works offline even when Gemini has 503 high demand. Keys stay strictly inside Android Keystore on this phone.",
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
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = RvColors.AccentPrimary,
                                    contentColor = RvColors.AccentOnPrimary
                                )
                            ) {
                                if (testingBackend) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = RvColors.AccentOnPrimary)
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

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Wake Word Sensitivity", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("${(settings.wakeWordSensitivity * 100).toInt()}%", fontSize = 12.sp, color = RvColors.TextSecondary)
                    }
                    Slider(
                        value = settings.wakeWordSensitivity,
                        onValueChange = { s -> onUpdate { it.copy(wakeWordSensitivity = s) } },
                        valueRange = 0.4f..0.95f,
                        colors = SliderDefaults.colors(thumbColor = RvColors.AccentPrimary, activeTrackColor = RvColors.AccentPrimary)
                    )

                    OutlinedTextField(
                        value = wakeDraft,
                        onValueChange = { wakeDraft = it },
                        label = { Text("Custom Wake Phrase (Default: Vini)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = { onSaveWakePhrase(wakeDraft) },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Save Wake Phrase", fontSize = 12.sp)
                    }
                    if (!wakeWordFeedback.isNullOrBlank()) {
                        val isWarning = wakeWordFeedback.contains("NOT in the offline", ignoreCase = true)
                        Text(
                            wakeWordFeedback,
                            fontSize = 11.sp,
                            color = if (isWarning) RvColors.DangerPrimary else RvColors.AccentPrimary
                        )
                    }
                    Text(
                        "Offline tip: common English/Indian-English words (like Vini, Buddy, Computer, Jarvis, Hello) work best in the local en-IN model. Unusual spellings may not exist in the offline dictionary.",
                        fontSize = 11.sp,
                        color = RvColors.TextSecondary
                    )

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
                        title = "Ask before opening call/message drafts",
                        desc = "Off by default so commands open WhatsApp drafts and dialer directly. Turn on to approve first.",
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
                        border = BorderStroke(1.dp, RvColors.DangerBorder),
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
