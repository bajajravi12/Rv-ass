package com.rvassistant.android.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rvassistant.android.model.ActionStatus
import com.rvassistant.android.model.AssistantSettings
import com.rvassistant.android.model.ConversationEntry
import com.rvassistant.android.model.DeviceStatus
import com.rvassistant.android.model.PendingMessageConfirmation
import com.rvassistant.android.model.AssistantState
import com.rvassistant.android.model.OperatingMode
import com.rvassistant.android.ui.components.VoiceBarsVisualizer
import com.rvassistant.android.ui.theme.RvColors

private val QUICK_PROMPTS = listOf(
    "Torch ON" to "flashlight on",
    "Battery?" to "battery kitni hai",
    "Time?" to "abhi kitne baje hain",
    "YouTube kholo" to "YouTube kholo",
    "Volume up" to "volume up",
    "Back jao" to "Back jao"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantScreen(
    messages: List<ConversationEntry>,
    settings: AssistantSettings,
    status: DeviceStatus,
    isListening: Boolean,
    isSpeaking: Boolean,
    isThinking: Boolean,
    rmsLevel: Float,
    liveTranscript: String,
    voiceError: String?,
    pendingConfirmation: PendingMessageConfirmation?,
    onSendCommand: (String) -> Unit,
    onToggleMic: () -> Unit,
    onStopSpeaking: () -> Unit,
    onToggleWakeWord: () -> Unit,
    onClearError: () -> Unit,
    onApproveMessage: () -> Unit,
    onCancelMessage: () -> Unit,
    onOpenPermissions: () -> Unit
) {
    val context = LocalContext.current
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, isThinking) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    val visualMode = when {
        isListening -> "listening"
        isSpeaking -> "speaking"
        isThinking -> "thinking"
        status.wakeServiceRunning -> "wake_standby"
        else -> "idle"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(RvColors.Canvas)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(Modifier.height(4.dp)) }

            // Real Voice Control Anchor Card
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = RvColors.Surface),
                    border = BorderStroke(1.dp, RvColors.BorderHairline)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "AARVI · RV Assistant",
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = RvColors.TextPrimary
                                )
                                Text(
                                    "Wake: \"${settings.wakeWordPhrase}\" · ${if (settings.operatingMode == OperatingMode.OFFLINE_ONLY) "Offline Only" else if (status.isOnline) "Hybrid Online" else "Hybrid Offline"}",
                                    fontSize = 12.sp,
                                    color = RvColors.TextSecondary
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = onToggleWakeWord,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (status.wakeServiceRunning) RvColors.AccentPrimary else RvColors.BorderHairline
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (status.wakeServiceRunning) RvColors.AccentSoft else RvColors.Surface,
                                    contentColor = if (status.wakeServiceRunning) RvColors.AccentPrimary else RvColors.TextSecondary
                                )
                            ) {
                                Icon(Icons.Default.Radio, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (status.wakeServiceRunning) "Wake On" else "Wake Off", fontSize = 12.sp)
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(RvColors.Canvas)
                                .padding(vertical = 18.dp, horizontal = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(if (isListening) RvColors.DangerPrimary else RvColors.AccentPrimary)
                                    .clickable { onToggleMic() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isListening) Icons.Default.MicOff else Icons.Default.Mic,
                                    contentDescription = if (isListening) "Stop listening" else "Start voice command",
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp)
                                )
                            }

                            Spacer(Modifier.height(10.dp))
                            VoiceBarsVisualizer(mode = visualMode, rmsLevel = rmsLevel)
                            Spacer(Modifier.height(6.dp))

                            Text(
                                text = when {
                                    isListening -> liveTranscript.ifBlank { "Listening for Hindi, English, or Hinglish..." }
                                    isSpeaking -> "Speaking reply — tap Stop to interrupt"
                                    isThinking -> "Processing command with Gemini..."
                                    status.wakeServiceRunning -> status.wakeEngineStatus
                                    else -> "Tap microphone to speak or type below"
                                },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = RvColors.TextPrimary,
                                textAlign = TextAlign.Center
                            )

                            Spacer(Modifier.height(6.dp))
                            val effectiveStateLabel = when {
                                isListening -> AssistantState.LISTENING.label
                                isThinking -> AssistantState.PROCESSING.label
                                isSpeaking -> AssistantState.SPEAKING.label
                                else -> status.assistantState.label
                            }
                            Text(
                                "$effectiveStateLabel · ${settings.effectiveModelId()} · ${settings.language.code} · ${"%.2f".format(settings.speechRate)}x",
                                fontSize = 11.sp,
                                color = RvColors.TextMuted
                            )

                            if (isSpeaking) {
                                TextButton(onClick = onStopSpeaking) {
                                    Icon(Icons.Default.Stop, null, modifier = Modifier.size(14.dp), tint = RvColors.DangerPrimary)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Stop Speaking", color = RvColors.DangerPrimary, fontSize = 12.sp)
                                }
                            }

                            if (voiceError != null) {
                                Surface(
                                    modifier = Modifier.padding(top = 8.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    color = RvColors.WarningSoft,
                                    border = BorderStroke(1.dp, Color(0xFFFCD34D))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(voiceError, fontSize = 11.sp, color = RvColors.WarningPrimary, modifier = Modifier.weight(1f))
                                        TextButton(onClick = onClearError) { Text("OK", fontSize = 11.sp) }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            QUICK_PROMPTS.forEach { (label, prompt) ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = RvColors.Surface,
                                    border = BorderStroke(1.dp, RvColors.BorderHairline),
                                    modifier = Modifier.clickable(enabled = !isThinking) { onSendCommand(prompt) }
                                ) {
                                    Text(
                                        label,
                                        fontSize = 12.sp,
                                        color = RvColors.TextSecondary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Live Native Android Status Strip (Replaces Fake Virtual Phone Simulator!)
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = RvColors.Surface),
                    border = BorderStroke(1.dp, RvColors.BorderHairline),
                    modifier = Modifier.clickable { onOpenPermissions() }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                Icons.Default.Shield,
                                contentDescription = null,
                                tint = if (status.accessibilityConnected && status.micPermissionGranted) RvColors.SuccessPrimary else RvColors.WarningPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = if (status.accessibilityConnected) {
                                        "On-Device Controls Active"
                                    } else {
                                        "Accessibility Setup Needed"
                                    },
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = RvColors.TextPrimary
                                )
                                Text(
                                    text = if (status.foregroundAppLabel.isNotBlank()) {
                                        "Foreground: ${status.foregroundAppLabel}"
                                    } else {
                                        "Mic: ${if (status.micPermissionGranted) "OK" else "Missing"} · Tap to review permissions"
                                    },
                                    fontSize = 11.sp,
                                    color = RvColors.TextSecondary
                                )
                            }
                        }
                        Text("Manage", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = RvColors.AccentPrimary)
                    }
                }
            }

            // Conversation & Real Action Trace
            items(messages, key = { it.id }) { msg ->
                val isUser = msg.role == "user"
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                ) {
                    Text(
                        "${if (isUser) "You" else if (msg.role == "system") "System" else "RV Assistant"} · ${msg.timestamp}",
                        fontSize = 11.sp,
                        color = RvColors.TextMuted,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = when {
                            isUser -> RvColors.AccentPrimary
                            msg.isError -> RvColors.DangerSoft
                            else -> RvColors.Surface
                        },
                        border = if (isUser) null else BorderStroke(
                            1.dp,
                            if (msg.isError) Color(0xFFFCA5A5) else RvColors.BorderHairline
                        ),
                        modifier = Modifier.fillMaxWidth(0.92f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                msg.text,
                                fontSize = 14.sp,
                                color = when {
                                    isUser -> Color.White
                                    msg.isError -> RvColors.DangerPrimary
                                    else -> RvColors.TextPrimary
                                }
                            )

                            if (msg.actions.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                HorizontalDivider(color = RvColors.BorderHairline)
                                Spacer(Modifier.height(6.dp))
                                msg.actions.forEach { act ->
                                    val iconColor = when (act.status) {
                                        ActionStatus.EXECUTED -> RvColors.SuccessPrimary
                                        ActionStatus.AWAITING_CONFIRMATION, ActionStatus.PERMISSION_REQUIRED -> RvColors.WarningPrimary
                                        else -> RvColors.DangerPrimary
                                    }
                                    Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(vertical = 2.dp)) {
                                        Icon(
                                            imageVector = if (act.status == ActionStatus.EXECUTED) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                            contentDescription = null,
                                            tint = iconColor,
                                            modifier = Modifier.size(14.dp).padding(top = 2.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Column {
                                            Text(
                                                "${act.name} · ${act.status.name.lowercase().replace('_', ' ')}",
                                                fontSize = 11.sp,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Medium,
                                                color = RvColors.TextPrimary
                                            )
                                            Text(act.summary, fontSize = 11.sp, color = RvColors.TextSecondary)
                                            if (!act.externalUrl.isNullOrBlank()) {
                                                Text(
                                                    "Open link ↗",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = RvColors.AccentPrimary,
                                                    modifier = Modifier
                                                        .padding(top = 2.dp)
                                                        .clickable {
                                                            runCatching {
                                                                context.startActivity(
                                                                    Intent(Intent.ACTION_VIEW, Uri.parse(act.externalUrl))
                                                                )
                                                            }
                                                        }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (msg.sources.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Text("Grounded sources", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = RvColors.TextSecondary)
                                msg.sources.take(4).forEach { src ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .padding(top = 3.dp)
                                            .clickable {
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(src.url)))
                                                }
                                            }
                                    ) {
                                        Text(src.title, fontSize = 11.sp, color = RvColors.AccentPrimary, modifier = Modifier.weight(1f, fill = false))
                                        Spacer(Modifier.width(4.dp))
                                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(12.dp), tint = RvColors.AccentPrimary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isThinking) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = RvColors.AccentPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text("Executing with Gemini & Android tools...", fontSize = 12.sp, color = RvColors.TextMuted)
                    }
                }
            }

            item { Spacer(Modifier.height(8.dp)) }
        }

        // Command Input Bar
        Surface(
            color = RvColors.Surface,
            border = BorderStroke(1.dp, RvColors.BorderHairline)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text("Command in Hindi / English...", fontSize = 13.sp, color = RvColors.TextMuted) },
                    singleLine = true,
                    enabled = !isThinking,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = RvColors.AccentPrimary,
                        unfocusedBorderColor = RvColors.BorderHairline,
                        focusedContainerColor = RvColors.Surface,
                        unfocusedContainerColor = RvColors.Canvas
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        val cleaned = inputText.trim()
                        if (cleaned.isNotEmpty()) {
                            inputText = ""
                            onSendCommand(cleaned)
                        }
                    },
                    enabled = !isThinking && inputText.isNotBlank(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = RvColors.AccentPrimary)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onStopSpeaking) {
                    Icon(Icons.AutoMirrored.Filled.VolumeOff, contentDescription = "Stop speaking", tint = RvColors.TextSecondary)
                }
            }
        }
    }

    if (pendingConfirmation != null) {
        val isCall = pendingConfirmation.kind == "call"
        AlertDialog(
            onDismissRequest = onCancelMessage,
            title = {
                Text(
                    if (isCall) "Confirm Call Dialer" else "Confirm WhatsApp Draft",
                    fontWeight = FontWeight.Bold,
                    color = RvColors.TextPrimary
                )
            },
            text = { Text(pendingConfirmation.prompt, fontSize = 14.sp, color = RvColors.TextSecondary) },
            confirmButton = {
                Button(
                    onClick = onApproveMessage,
                    colors = ButtonDefaults.buttonColors(containerColor = RvColors.AccentPrimary)
                ) {
                    Text(if (isCall) "Open Dialer" else "Open Draft")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = onCancelMessage) {
                    Text("Cancel")
                }
            }
        )
    }
}
