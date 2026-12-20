package com.rvassistant.android

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dangerous
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rvassistant.android.model.MainTab
import com.rvassistant.android.ui.RvViewModel
import com.rvassistant.android.ui.screens.AssistantScreen
import com.rvassistant.android.ui.screens.PermissionsGuideScreen
import com.rvassistant.android.ui.screens.SettingsScreen
import com.rvassistant.android.ui.theme.RvAssistantTheme
import com.rvassistant.android.ui.theme.RvColors

class MainActivity : ComponentActivity() {

    private val viewModel: RvViewModel by viewModels()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        maybeRequestKeyguardDismiss(intent)
    }

    private fun maybeRequestKeyguardDismiss(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_REQUEST_DISMISS_KEYGUARD, false) != true) return
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && km.isKeyguardLocked) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {})
        }
    }

    companion object {
        const val EXTRA_REQUEST_DISMISS_KEYGUARD = "extra_request_dismiss_keyguard"
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissions()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        maybeRequestKeyguardDismiss(intent)

        setContent {
            RvAssistantTheme {
                var activeTab by remember { mutableStateOf(MainTab.ASSISTANT) }
                val messages by viewModel.messages.collectAsState()
                val settings by viewModel.settings.collectAsState()
                val status by viewModel.deviceStatus.collectAsState()
                val isListening by viewModel.isListening.collectAsState()
                val isSpeaking by viewModel.isSpeaking.collectAsState()
                val isThinking by viewModel.isThinking.collectAsState()
                val rmsLevel by viewModel.rmsLevel.collectAsState()
                val liveTranscript by viewModel.liveTranscript.collectAsState()
                val voiceError by viewModel.voiceError.collectAsState()
                val pendingConfirmation by viewModel.pendingConfirmation.collectAsState()
                val backendTest by viewModel.backendTest.collectAsState()
                val testingBackend by viewModel.testingBackend.collectAsState()
                val apiKeySaved by viewModel.apiKeySaved.collectAsState()
                val keySlotsSaved by viewModel.keySlotsSaved.collectAsState()
                val discoveredModels by viewModel.discoveredModels.collectAsState()
                val discoveringModels by viewModel.discoveringModels.collectAsState()
                val downloadingModel by viewModel.downloadingModel.collectAsState()
                val wakeWordFeedback by viewModel.wakeWordFeedback.collectAsState()

                val micLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted) {
                        viewModel.onMicPermissionGranted()
                    } else {
                        viewModel.refreshPermissions()
                    }
                }

                val notifLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { viewModel.refreshPermissions() }

                val isSessionActive = isListening || isSpeaking || status.wakeServiceRunning || pendingConfirmation != null

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(RvColors.Canvas)
                ) {
                    // Preserved Sticky Header ("RV Assistant" + "Emergency Stop")
                    Surface(color = RvColors.Surface) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(58.dp)
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "RV Assistant",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = RvColors.TextPrimary
                                )
                                Button(
                                    onClick = { viewModel.emergencyStop() },
                                    shape = RoundedCornerShape(8.dp),
                                    border = if (isSessionActive) null else BorderStroke(1.dp, RvColors.DangerBorder),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isSessionActive) RvColors.DangerPrimary else RvColors.DangerSoft,
                                        contentColor = if (isSessionActive) RvColors.AccentOnPrimary else RvColors.DangerPrimary
                                    )
                                ) {
                                    Icon(Icons.Default.Dangerous, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Emergency Stop", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }

                            HorizontalDivider(color = RvColors.BorderHairline)

                            TabRow(
                                selectedTabIndex = activeTab.ordinal,
                                containerColor = RvColors.Surface,
                                contentColor = RvColors.AccentPrimary,
                                indicator = { tabPositions ->
                                    TabRowDefaults.SecondaryIndicator(
                                        modifier = Modifier.tabIndicatorOffset(tabPositions[activeTab.ordinal]),
                                        color = RvColors.AccentPrimary
                                    )
                                }
                            ) {
                                MainTab.entries.forEach { tab ->
                                    Tab(
                                        selected = activeTab == tab,
                                        onClick = { activeTab = tab },
                                        text = {
                                            Text(
                                                tab.label,
                                                fontSize = 13.sp,
                                                fontWeight = if (activeTab == tab) FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (activeTab == tab) RvColors.AccentPrimary else RvColors.TextSecondary
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }

                    when (activeTab) {
                        MainTab.ASSISTANT -> AssistantScreen(
                            messages = messages,
                            settings = settings,
                            status = status,
                            isListening = isListening,
                            isSpeaking = isSpeaking,
                            isThinking = isThinking,
                            rmsLevel = rmsLevel,
                            liveTranscript = liveTranscript,
                            voiceError = voiceError,
                            pendingConfirmation = pendingConfirmation,
                            onSendCommand = { viewModel.sendCommand(it) },
                            onToggleMic = { viewModel.toggleMic() },
                            onStopSpeaking = { viewModel.stopSpeaking() },
                            onToggleWakeWord = { viewModel.toggleWakeWordService() },
                            onClearError = { viewModel.clearVoiceError() },
                            onApproveMessage = { viewModel.approvePendingMessage() },
                            onCancelMessage = { viewModel.cancelPendingMessage() },
                            onOpenPermissions = { activeTab = MainTab.PERMISSIONS }
                        )

                        MainTab.PERMISSIONS -> PermissionsGuideScreen(
                            status = status,
                            onRequestMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            onRequestNotifications = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                        )

                        MainTab.SETTINGS -> SettingsScreen(
                            settings = settings,
                            status = status,
                            apiKeySaved = apiKeySaved,
                            keySlotsSaved = keySlotsSaved,
                            backendTest = backendTest,
                            testingBackend = testingBackend,
                            discoveredModels = discoveredModels,
                            discoveringModels = discoveringModels,
                            downloadingModel = downloadingModel,
                            wakeWordFeedback = wakeWordFeedback,
                            onUpdate = { transform -> viewModel.updateSettings(transform) },
                            onSaveWakePhrase = { phrase -> viewModel.saveWakeWordPhrase(phrase) },
                            onSaveApiKeyAt = { slot, rawKey -> viewModel.saveApiKeyAt(slot, rawKey) },
                            onClearApiKeyAt = { slot -> viewModel.clearApiKeyAt(slot) },
                            onDiscoverModels = { viewModel.discoverAvailableModels() },
                            onTestBackend = { viewModel.testBackendConnection() },
                            onDownloadModel = { viewModel.downloadOfflineModel() },
                            onClearHistory = { viewModel.clearHistory() }
                        )
                    }
                }
            }
        }
    }
}
