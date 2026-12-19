package com.rvassistant.android.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rvassistant.android.model.DeviceStatus
import com.rvassistant.android.ui.theme.RvColors

@Composable
fun PermissionsGuideScreen(
    status: DeviceStatus,
    onRequestMic: () -> Unit,
    onRequestNotifications: () -> Unit
) {
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(RvColors.Canvas),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text(
                    "Android Permissions & Setup",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = RvColors.TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Real device control requires explicit Android permissions. Passwords, OTPs, PINs, and card fields are always redacted.",
                    fontSize = 13.sp,
                    color = RvColors.TextSecondary
                )
            }
        }

        item {
            PermissionCard(
                title = "Microphone (Speech & Voice)",
                detail = "Required for Hindi, English, and Hinglish SpeechRecognizer commands and wake-word standby.",
                granted = status.micPermissionGranted,
                buttonLabel = if (status.micPermissionGranted) "Granted" else "Grant Mic",
                onClick = onRequestMic
            )
        }

        item {
            PermissionCard(
                title = "Accessibility Service (RV Assistant Controls)",
                detail = "Allows reading non-sensitive screen text, tapping buttons, entering text, scrolling, and detecting the foreground app. On Android 13+ sideloaded APKs: open App Info -> 3 dots -> Allow restricted settings first.",
                granted = status.accessibilityConnected,
                buttonLabel = "Open Accessibility",
                onClick = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            )
        }

        item {
            PermissionCard(
                title = "Notifications (Quiet Standby)",
                detail = "Android requires a minimal silent notification for background hotword listening — kept quiet and collapsed with a Stop button (never pops up while idle).",
                granted = status.notificationsGranted,
                buttonLabel = if (status.notificationsGranted) "Granted" else "Allow Alerts",
                onClick = onRequestNotifications
            )
        }

        item {
            PermissionCard(
                title = "Floating Popup (Display over other apps)",
                detail = "Shows the Siri-style AARVI popup card on screen when you say \"Vini\". On the lock screen, AARVI lights up and answers locally (private apps still require unlock).",
                granted = status.overlayGranted,
                buttonLabel = if (status.overlayGranted) "Granted" else "Allow Popup",
                onClick = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    runCatching { context.startActivity(intent) }
                }
            )
        }

        item {
            PermissionCard(
                title = "Battery Optimization (Unrestricted)",
                detail = "Helps reduce OS termination of RV Assistant during standby. Samsung, Xiaomi, Vivo, and Realme may still apply vendor battery restrictions.",
                granted = status.batteryUnrestricted,
                buttonLabel = "Open App Info",
                onClick = {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                    context.startActivity(intent)
                }
            )
        }

        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = RvColors.WarningSoft),
                border = BorderStroke(1.dp, RvColors.WarningPrimary.copy(alpha = 0.35f))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        "Background Wake-Word Status",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RvColors.WarningPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Current state: ${status.wakeEngineStatus}. Model: ${status.modelStatus}. Watch for 'Mic OK (XX%)' above to confirm AudioRecord hears your voice. Note: Android OEM battery savers, force-stop, or device reboot can stop background listening until reopened.",
                        fontSize = 12.sp,
                        color = RvColors.TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(
    title: String,
    detail: String,
    granted: Boolean,
    buttonLabel: String,
    onClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = RvColors.Surface),
        border = BorderStroke(1.dp, RvColors.BorderHairline)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = if (granted) RvColors.SuccessPrimary else RvColors.WarningPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = RvColors.TextPrimary)
            }
            Spacer(Modifier.height(6.dp))
            Text(detail, fontSize = 12.sp, color = RvColors.TextSecondary)
            Spacer(Modifier.height(10.dp))
            if (granted) {
                OutlinedButton(onClick = onClick, shape = RoundedCornerShape(8.dp)) {
                    Text(buttonLabel, fontSize = 12.sp)
                }
            } else {
                Button(
                    onClick = onClick,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = RvColors.AccentPrimary)
                ) {
                    Text(buttonLabel, fontSize = 12.sp)
                }
            }
        }
    }
}
