package com.rvassistant.android.automation

import android.app.DownloadManager
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import com.rvassistant.android.data.DirectGeminiClient
import com.rvassistant.android.data.GeminiBackendClient
import com.rvassistant.android.data.SearchResponse
import com.rvassistant.android.model.ActionOutcome
import com.rvassistant.android.model.ActionStatus
import com.rvassistant.android.model.AssistantSettings
import com.rvassistant.android.model.ConnectionMode
import com.rvassistant.android.model.OperatingMode
import com.rvassistant.android.model.PendingMessageConfirmation
import com.rvassistant.android.model.ToolCall
import com.rvassistant.android.security.RvSecurityPolicy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Executes validated Gemini tool calls directly on the real Android device.
 * Never simulates success — every failure or missing permission is reported honestly.
 */
class RvActionExecutor(
    private val context: Context,
    private val backendClient: GeminiBackendClient,
    private val directClient: DirectGeminiClient
) {

    @Volatile
    private var torchEnabled: Boolean = false

    companion object {
        fun isOnline(context: Context): Boolean {
            return runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    ?: return@runCatching false
                val network = cm.activeNetwork ?: return@runCatching false
                val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }.getOrDefault(false)
        }

        fun isDeviceLocked(context: Context): Boolean {
            return runCatching {
                val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                km?.isKeyguardLocked == true
            }.getOrDefault(false)
        }
    }

    suspend fun execute(
        call: ToolCall,
        settings: AssistantSettings,
        directApiKey: String = ""
    ): ActionOutcome {
        val check = RvSecurityPolicy.validateToolCall(
            rawName = call.name,
            args = call.args,
            screenReadAllowed = settings.allowScreenRead,
            accessibilityAllowed = settings.allowAccessibilityControl
        )
        if (!check.valid || check.action == null) {
            val status = if (check.requiresPermission != null) {
                ActionStatus.PERMISSION_REQUIRED
            } else {
                ActionStatus.BLOCKED
            }
            return ActionOutcome(false, status, check.reason ?: "Action blocked by RV security policy.")
        }

        return when (check.action) {
            "open_app" -> openRealApp((call.args["app"] ?: call.args["app_name"])?.toString().orEmpty())

            "open_installed_app" -> openInstalledApp((call.args["app"] ?: call.args["app_name"])?.toString().orEmpty())

            "web_search" -> {
                val query = call.args["query"]?.toString()?.trim().orEmpty()
                val searchUrl = RvSecurityPolicy.buildGoogleSearchUrl(query)
                val opened = openExternalUrl(searchUrl, preferChrome = true)
                val searchResp = runSearchOrSummarize(
                    settings = settings,
                    directApiKey = directApiKey,
                    query = query
                )
                val summary = if (searchResp.ok && searchResp.summary.isNotBlank()) {
                    searchResp.summary
                } else {
                    "Opened Google search for \"$query\"."
                }
                ActionOutcome(
                    ok = opened,
                    status = if (opened) ActionStatus.EXECUTED else ActionStatus.FAILED,
                    summary = if (opened) summary else "No browser app found to open Google search.",
                    speechText = summary,
                    externalUrl = searchUrl,
                    sources = searchResp.sources
                )
            }

            "youtube_search" -> {
                val query = call.args["query"]?.toString()?.trim().orEmpty()
                val ytUrl = RvSecurityPolicy.buildYouTubeSearchUrl(query)
                val ok = openYouTubeSearch(query, ytUrl)
                ActionOutcome(
                    ok = ok,
                    status = if (ok) ActionStatus.EXECUTED else ActionStatus.FAILED,
                    summary = if (ok) "Opened YouTube search for \"$query\"." else "Could not open YouTube.",
                    speechText = if (ok) "YouTube par $query search kar diya hai." else "YouTube open nahi ho paya.",
                    externalUrl = ytUrl
                )
            }

            "open_url" -> {
                val url = call.args["url"]?.toString()?.trim().orEmpty()
                val ok = openExternalUrl(url, preferChrome = true)
                ActionOutcome(
                    ok = ok,
                    status = if (ok) ActionStatus.EXECUTED else ActionStatus.FAILED,
                    summary = if (ok) "Opened $url" else "No browser installed to open $url.",
                    externalUrl = url
                )
            }

            "read_screen" -> {
                val ax = RvAccessibilityService.instance
                    ?: return ActionOutcome(
                        false,
                        ActionStatus.PERMISSION_REQUIRED,
                        "Enable RV Assistant Controls in Android Accessibility Settings to read the screen."
                    )
                ax.readVisibleScreenRedacted()
            }

            "click_element" -> {
                val ax = RvAccessibilityService.instance
                    ?: return ActionOutcome(
                        false,
                        ActionStatus.PERMISSION_REQUIRED,
                        "Enable RV Assistant Controls in Android Accessibility Settings to tap buttons."
                    )
                val label = (call.args["label"] ?: call.args["element_label"])?.toString().orEmpty()
                ax.clickElementByLabel(label)
            }

            "enter_text" -> {
                val ax = RvAccessibilityService.instance
                    ?: return ActionOutcome(
                        false,
                        ActionStatus.PERMISSION_REQUIRED,
                        "Enable RV Assistant Controls in Android Accessibility Settings to type text."
                    )
                val text = call.args["text"]?.toString().orEmpty()
                val field = call.args["field_label"]?.toString()
                ax.enterText(field, text)
            }

            "scroll_screen" -> {
                val ax = RvAccessibilityService.instance
                    ?: return ActionOutcome(
                        false,
                        ActionStatus.PERMISSION_REQUIRED,
                        "Enable RV Assistant Controls in Android Accessibility Settings to scroll or navigate back."
                    )
                val direction = call.args["direction"]?.toString() ?: "down"
                ax.scroll(direction)
            }

            "get_foreground_app" -> {
                val ax = RvAccessibilityService.instance
                    ?: return ActionOutcome(
                        false,
                        ActionStatus.PERMISSION_REQUIRED,
                        "Enable Accessibility Settings to detect the foreground app."
                    )
                val (pkg, label) = ax.getForegroundAppLabel()
                ActionOutcome(
                    ok = pkg.isNotBlank(),
                    status = if (pkg.isNotBlank()) ActionStatus.EXECUTED else ActionStatus.FAILED,
                    summary = if (pkg.isNotBlank()) "Foreground app: $label ($pkg)." else "Could not determine foreground app.",
                    speechText = if (pkg.isNotBlank()) "Abhi $label khula hua hai." else "Current app detect nahi ho paya."
                )
            }

            "lock_screen" -> {
                val ax = RvAccessibilityService.instance
                    ?: return ActionOutcome(
                        false,
                        ActionStatus.PERMISSION_REQUIRED,
                        "Enable RV Assistant Controls in Android Accessibility Settings to lock the phone screen."
                    )
                ax.lockScreen()
            }

            "open_system_panel" -> {
                val panel = call.args["panel"]?.toString()?.lowercase()?.trim().orEmpty()
                openSystemPanel(panel)
            }

            "summarize_page" -> {
                val url = call.args["url"]?.toString()?.trim().orEmpty()
                if (url.isNotBlank()) {
                    val resp = runSearchOrSummarize(
                        settings = settings,
                        directApiKey = directApiKey,
                        url = url
                    )
                    ActionOutcome(
                        ok = resp.ok,
                        status = if (resp.ok) ActionStatus.EXECUTED else ActionStatus.FAILED,
                        summary = if (resp.ok) resp.summary else resp.error ?: "Could not summarize URL.",
                        externalUrl = url,
                        sources = resp.sources
                    )
                } else {
                    val ax = RvAccessibilityService.instance
                        ?: return ActionOutcome(
                            false,
                            ActionStatus.PERMISSION_REQUIRED,
                            "Enable Accessibility Settings to summarize the active screen."
                        )
                    ax.readVisibleScreenRedacted()
                }
            }

            "prepare_message" -> {
                val recipient = call.args["recipient"]?.toString()?.trim().orEmpty()
                val message = call.args["message"]?.toString()?.trim().orEmpty()
                val platform = call.args["platform"]?.toString()?.lowercase()?.trim().orEmpty().ifBlank { "whatsapp" }
                val confirmation = PendingMessageConfirmation(
                    id = call.id,
                    recipient = recipient,
                    message = message,
                    prompt = if (platform == "sms") {
                        "Open SMS draft to $recipient with message:\n\"$message\"?\n\nYou will still tap Send."
                    } else {
                        "Open WhatsApp draft to $recipient with message:\n\"$message\"?\n\nYou will still tap Send inside WhatsApp."
                    },
                    targetApp = platform,
                    kind = if (platform == "sms") "sms" else "message"
                )
                if (!settings.confirmMessages) {
                    launchApprovedMessageDraft(confirmation)
                } else {
                    ActionOutcome(
                        ok = true,
                        status = ActionStatus.AWAITING_CONFIRMATION,
                        summary = "Draft prepared for $recipient. Waiting for explicit approval.",
                        speechText = "Boss, $recipient ke liye message ready hai. Approve karne par draft khul jayega.",
                        requiresConfirmation = confirmation
                    )
                }
            }

            "prepare_call" -> {
                val recipient = call.args["recipient"]?.toString()?.trim().orEmpty()
                val phone = call.args["phone"]?.toString()?.filter { it.isDigit() || it == '+' }.orEmpty()
                val label = recipient.ifBlank { phone }
                val confirmation = PendingMessageConfirmation(
                    id = call.id,
                    recipient = label,
                    message = phone,
                    prompt = if (phone.isNotBlank()) {
                        "Open Phone dialer for $label ($phone)?\n\nYou will tap the Call button yourself."
                    } else {
                        "Open Phone dialer to search and call $label?"
                    },
                    targetApp = "phone",
                    kind = "call"
                )
                if (!settings.confirmMessages) {
                    launchApprovedMessageDraft(confirmation)
                } else {
                    ActionOutcome(
                        ok = true,
                        status = ActionStatus.AWAITING_CONFIRMATION,
                        summary = "Call dialer draft prepared for $label. Waiting for Boss confirmation.",
                        speechText = "Boss, $label ko call lagane ke liye dialer kholne ki permission do.",
                        requiresConfirmation = confirmation
                    )
                }
            }

            "toggle_flashlight" -> {
                val state = call.args["state"]?.toString()?.lowercase()?.trim().orEmpty().ifBlank { "toggle" }
                controlFlashlight(state)
            }

            "set_alarm" -> {
                val hour = (call.args["hour"] as? Number)?.toInt() ?: call.args["hour"]?.toString()?.toIntOrNull() ?: 7
                val minute = (call.args["minute"] as? Number)?.toInt() ?: call.args["minute"]?.toString()?.toIntOrNull() ?: 0
                val label = call.args["label"]?.toString()?.trim().orEmpty().ifBlank { "AARVI Alarm" }
                setAlarm(hour, minute, label)
            }

            "set_timer" -> {
                val seconds = (call.args["seconds"] as? Number)?.toInt() ?: call.args["seconds"]?.toString()?.toIntOrNull() ?: 60
                val label = call.args["label"]?.toString()?.trim().orEmpty().ifBlank { "AARVI Timer" }
                setTimer(seconds, label)
            }

            "adjust_volume" -> {
                val action = call.args["action"]?.toString()?.lowercase()?.trim().orEmpty().ifBlank { "panel" }
                adjustVolume(action)
            }

            "get_battery_status" -> readBatteryStatus()

            "get_datetime" -> readDateTime()

            "media_control" -> {
                val action = call.args["action"]?.toString()?.lowercase()?.trim().orEmpty().ifBlank { "play_pause" }
                dispatchMediaControl(action)
            }

            "open_settings" -> {
                val page = call.args["page"]?.toString()?.lowercase()?.trim().orEmpty().ifBlank { "main" }
                openSettingsPage(page)
            }

            else -> ActionOutcome(false, ActionStatus.BLOCKED, "Action not supported.")
        }
    }

    /**
     * Opens a pre-filled WhatsApp/Share draft OR Phone dialer directly (or after approval if
     * settings.confirmMessages is enabled). Never silently sends a message or places a call.
     */
    fun launchApprovedMessageDraft(confirmation: PendingMessageConfirmation): ActionOutcome {
        val locked = isDeviceLocked(context)
        if (confirmation.kind == "call") {
            val uri = if (confirmation.message.isNotBlank()) {
                Uri.parse("tel:${confirmation.message}")
            } else {
                null
            }
            val dialIntent = if (uri != null) {
                Intent(Intent.ACTION_DIAL, uri)
            } else {
                Intent(Intent.ACTION_DIAL)
            }.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return runCatching {
                context.startActivity(dialIntent)
                ActionOutcome(
                    ok = true,
                    status = ActionStatus.EXECUTED,
                    summary = if (locked) {
                        "Dialer queued for ${confirmation.recipient} — unlock phone to dial."
                    } else {
                        "Opened Phone dialer for ${confirmation.recipient}. Tap Call to dial."
                    },
                    speechText = if (locked) {
                        "Boss, screen locked hai. Dialer kholne ke liye phone unlock karo."
                    } else {
                        "Ho gaya Boss! Dialer khol diya hai."
                    }
                )
            }.getOrElse {
                ActionOutcome(false, ActionStatus.FAILED, "Could not open Phone dialer.")
            }
        }

        if (confirmation.kind == "sms") {
            val digits = confirmation.recipient.filter { it.isDigit() || it == '+' }
            val smsUri = if (digits.length >= 6) Uri.parse("smsto:$digits") else Uri.parse("smsto:")
            val smsIntent = Intent(Intent.ACTION_SENDTO, smsUri).apply {
                putExtra("sms_body", confirmation.message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return runCatching {
                context.startActivity(smsIntent)
                ActionOutcome(
                    ok = true,
                    status = ActionStatus.EXECUTED,
                    summary = "Opened SMS draft for ${confirmation.recipient}. Tap Send to deliver.",
                    speechText = if (locked) {
                        "Boss, screen locked hai. SMS draft ke liye phone unlock karo."
                    } else {
                        "Ho gaya Boss! SMS draft khol diya hai."
                    }
                )
            }.getOrElse {
                ActionOutcome(false, ActionStatus.FAILED, "Could not open SMS app.", speechText = "Boss, SMS app nahi khul paya.")
            }
        }

        val waUrl = RvSecurityPolicy.buildWhatsAppDraftUrl(confirmation.message)
        val waIntent = Intent(Intent.ACTION_VIEW, Uri.parse(waUrl)).apply {
            setPackage("com.whatsapp")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(waIntent)
            ActionOutcome(
                ok = true,
                status = ActionStatus.EXECUTED,
                summary = if (locked) {
                    "WhatsApp draft queued for ${confirmation.recipient} — unlock phone to send."
                } else {
                    "Opened draft in WhatsApp for ${confirmation.recipient}. Tap Send inside WhatsApp to deliver."
                },
                speechText = if (locked) {
                    "Boss, screen locked hai. WhatsApp draft ke liye phone unlock karo."
                } else {
                    "Ho gaya Boss! WhatsApp draft khol diya hai."
                },
                externalUrl = waUrl
            )
        } catch (_: ActivityNotFoundException) {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, confirmation.message)
            }
            val chooser = Intent.createChooser(shareIntent, "Share draft to ${confirmation.recipient}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                context.startActivity(chooser)
                ActionOutcome(
                    ok = true,
                    status = ActionStatus.EXECUTED,
                    summary = "WhatsApp not installed — opened Android Share sheet with your draft for ${confirmation.recipient}."
                )
            }.getOrElse {
                ActionOutcome(false, ActionStatus.FAILED, "Could not launch messaging draft.")
            }
        }
    }

    private fun openRealApp(rawName: String): ActionOutcome {
        if (rawName.equals("home", ignoreCase = true)) {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return runCatching {
                context.startActivity(homeIntent)
                ActionOutcome(true, ActionStatus.EXECUTED, "Opened Android Home screen.")
            }.getOrElse {
                ActionOutcome(false, ActionStatus.FAILED, "Could not open Home screen.")
            }
        }

        val entry = RvSecurityPolicy.resolveApp(rawName)
            ?: return ActionOutcome(false, ActionStatus.BLOCKED, "Unsupported app \"$rawName\".")

        val candidates = buildList<Intent> {
            when (entry.id) {
                "settings" -> add(Intent(Settings.ACTION_SETTINGS))
                "phone" -> add(Intent(Intent.ACTION_DIAL))
                "camera" -> {
                    context.packageManager.getLaunchIntentForPackage(entry.packageName)?.let(::add)
                    add(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
                }
                "clock" -> {
                    context.packageManager.getLaunchIntentForPackage(entry.packageName)?.let(::add)
                    add(Intent(AlarmClock.ACTION_SHOW_ALARMS))
                }
                "calculator" -> {
                    context.packageManager.getLaunchIntentForPackage(entry.packageName)?.let(::add)
                    add(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR))
                }
                "gallery" -> {
                    context.packageManager.getLaunchIntentForPackage(entry.packageName)?.let(::add)
                    add(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY))
                    add(Intent(Intent.ACTION_VIEW).apply { type = "image/*" })
                }
                "chrome" -> {
                    context.packageManager.getLaunchIntentForPackage(entry.packageName)?.let(::add)
                    add(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER))
                }
                "gmail" -> {
                    context.packageManager.getLaunchIntentForPackage(entry.packageName)?.let(::add)
                    add(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL))
                }
                "spotify" -> {
                    context.packageManager.getLaunchIntentForPackage(entry.packageName)?.let(::add)
                    add(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC))
                }
                "files" -> {
                    context.packageManager.getLaunchIntentForPackage(entry.packageName)?.let(::add)
                    add(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
                }
                "maps" -> {
                    context.packageManager.getLaunchIntentForPackage(entry.packageName)?.let(::add)
                    add(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")))
                }
                else -> context.packageManager.getLaunchIntentForPackage(entry.packageName)?.let(::add)
            }
        }

        if (candidates.isEmpty()) {
            return ActionOutcome(
                ok = false,
                status = ActionStatus.FAILED,
                summary = "${entry.label} (${entry.packageName}) is not installed on this device.",
                speechText = "Boss, ${entry.label} phone mein nahi mila."
            )
        }

        val locked = isDeviceLocked(context)
        var lastError: String? = null
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                return ActionOutcome(
                    ok = true,
                    status = ActionStatus.EXECUTED,
                    summary = if (locked) {
                        "Requested ${entry.label} — unlock phone to open it."
                    } else {
                        "Launched ${entry.label} on this device."
                    },
                    speechText = if (locked) {
                        "Boss, screen locked hai. ${entry.label} kholne ke liye phone unlock karo."
                    } else {
                        "${entry.label} khol diya hai."
                    }
                )
            } catch (e: Exception) {
                lastError = e.message
            }
        }
        return ActionOutcome(
            ok = false,
            status = ActionStatus.FAILED,
            summary = "Android blocked launching ${entry.label}: ${lastError ?: "app not found"}",
            speechText = "Boss, ${entry.label} open nahi ho paya."
        )
    }

    private fun openInstalledApp(rawQuery: String): ActionOutcome {
        // First try allowlisted/OEM fallback apps if query matches them closely
        if (RvSecurityPolicy.resolveApp(rawQuery) != null) {
            return openRealApp(rawQuery)
        }
        val cleaned = rawQuery.trim()
        val normQuery = cleaned.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\\u0900-\\u097f]"), "")
        if (normQuery.length < 2) {
            return ActionOutcome(false, ActionStatus.FAILED, "App name too short.", speechText = "Boss, app ka naam dobara bolo.")
        }

        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val pm = context.packageManager
        val resolvedApps = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, 0)
            }
        }.getOrDefault(emptyList())

        val candidates = resolvedApps.map { info ->
            val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
            val normLabel = label.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\\u0900-\\u097f]"), "")
            val pkg = info.activityInfo.packageName
            Triple(label, normLabel, pkg)
        }.filter { it.second.isNotEmpty() }

        val match = candidates.firstOrNull { it.second == normQuery }
            ?: candidates.firstOrNull { it.second.startsWith(normQuery) }
            ?: candidates.firstOrNull { it.second.contains(normQuery) || (normQuery.length >= 4 && normQuery.contains(it.second) && it.second.length >= 3) }

        if (match == null) {
            return ActionOutcome(
                ok = false,
                status = ActionStatus.FAILED,
                summary = "App \"$cleaned\" not found among installed apps.",
                speechText = "Boss, $cleaned phone mein installed nahi mila."
            )
        }

        val launch = pm.getLaunchIntentForPackage(match.third)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return ActionOutcome(
            ok = false,
            status = ActionStatus.FAILED,
            summary = "Could not create launch intent for ${match.first}.",
            speechText = "Boss, ${match.first} open nahi ho paya."
        )

        val locked = isDeviceLocked(context)
        return runCatching {
            context.startActivity(launch)
            ActionOutcome(
                ok = true,
                status = ActionStatus.EXECUTED,
                summary = if (locked) "Requested ${match.first} — unlock phone to open it." else "Launched ${match.first} on this device.",
                speechText = if (locked) {
                    "Boss, screen locked hai. ${match.first} kholne ke liye phone unlock karo."
                } else {
                    "${match.first} khol diya hai."
                }
            )
        }.getOrElse { e ->
            ActionOutcome(
                ok = false,
                status = ActionStatus.FAILED,
                summary = "Android blocked launching ${match.first}: ${e.message}",
                speechText = "Boss, ${match.first} open nahi ho paya."
            )
        }
    }

    private fun openYouTubeSearch(query: String, fallbackUrl: String): Boolean {
        val appIntent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage("com.google.android.youtube")
            putExtra("query", query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(appIntent)
            true
        }.getOrElse {
            openExternalUrl(fallbackUrl, preferChrome = false)
        }
    }

    private fun openExternalUrl(url: String, preferChrome: Boolean): Boolean {
        if (preferChrome) {
            val chromeIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                setPackage("com.android.chrome")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(chromeIntent) }.isSuccess) return true
        }
        val generic = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(generic)
            true
        }.isSuccess
    }

    private suspend fun runSearchOrSummarize(
        settings: AssistantSettings,
        directApiKey: String,
        query: String? = null,
        url: String? = null
    ): SearchResponse {
        if (settings.operatingMode == OperatingMode.OFFLINE_ONLY || !isOnline(context)) {
            return SearchResponse(ok = false, error = "Offline mode — skipping online search.")
        }
        val modelId = settings.effectiveModelId()
        return if (settings.connectionMode == ConnectionMode.DIRECT_KEY) {
            directClient.searchOrSummarize(
                apiKey = directApiKey,
                modelId = modelId,
                languageCode = settings.language.code,
                query = query,
                url = url
            )
        } else {
            backendClient.searchOrSummarize(
                baseUrl = settings.backendBaseUrl,
                modelId = modelId,
                languageCode = settings.language.code,
                query = query,
                url = url
            )
        }
    }

    private fun openSystemPanel(panel: String): ActionOutcome {
        return when (panel) {
            "quick_settings" -> {
                val ax = RvAccessibilityService.instance
                    ?: return ActionOutcome(
                        false,
                        ActionStatus.PERMISSION_REQUIRED,
                        "Enable Accessibility Settings to open Quick Settings."
                    )
                ax.openQuickSettings()
            }

            "notifications" -> {
                val ax = RvAccessibilityService.instance
                    ?: return ActionOutcome(
                        false,
                        ActionStatus.PERMISSION_REQUIRED,
                        "Enable Accessibility Settings to open Notifications."
                    )
                ax.openNotifications()
            }

            "recents" -> {
                val ax = RvAccessibilityService.instance
                    ?: return ActionOutcome(
                        false,
                        ActionStatus.PERMISSION_REQUIRED,
                        "Enable Accessibility Settings to open Recent apps."
                    )
                ax.openRecents()
            }

            "screenshot" -> {
                val ax = RvAccessibilityService.instance
                    ?: return ActionOutcome(
                        false,
                        ActionStatus.PERMISSION_REQUIRED,
                        "Enable Accessibility Settings to take a screenshot."
                    )
                ax.takeScreenshot()
            }

            "power_menu" -> {
                val ax = RvAccessibilityService.instance
                    ?: return ActionOutcome(
                        false,
                        ActionStatus.PERMISSION_REQUIRED,
                        "Enable Accessibility Settings to open the Power menu."
                    )
                ax.openPowerMenu()
            }

            "internet" -> {
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                } else {
                    Intent(Settings.ACTION_WIRELESS_SETTINGS)
                }
                launchSettingsIntent(
                    intent = intent,
                    fallback = Intent(Settings.ACTION_WIRELESS_SETTINGS),
                    summary = "Opened Internet panel — tap Mobile Data or Wi-Fi to toggle (Android blocks silent background toggling).",
                    speech = "Internet panel khol diya hai. Yahan se Data ya Wi-Fi ON/OFF kar sakte ho."
                )
            }

            "wifi" -> {
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_WIFI)
                } else {
                    Intent(Settings.ACTION_WIFI_SETTINGS)
                }
                launchSettingsIntent(
                    intent = intent,
                    fallback = Intent(Settings.ACTION_WIFI_SETTINGS),
                    summary = "Opened Wi-Fi panel — tap toggle to switch ON/OFF.",
                    speech = "Wi-Fi panel khol diya hai."
                )
            }

            "mobile_data" -> {
                val primary = Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
                val fallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                } else {
                    Intent(Settings.ACTION_WIRELESS_SETTINGS)
                }
                launchSettingsIntent(
                    intent = primary,
                    fallback = fallback,
                    summary = "Opened Mobile Data settings — tap toggle directly (Android blocks silent background data toggling).",
                    speech = "Mobile Data settings khol di hain. Android direct toggle block karta hai, yahan se ON ya OFF kar lo."
                )
            }

            "bluetooth" -> launchSettingsIntent(
                intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
                fallback = Intent(Settings.ACTION_SETTINGS),
                summary = "Opened Bluetooth settings.",
                speech = "Bluetooth settings khol di hain."
            )

            "volume" -> {
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_VOLUME)
                } else {
                    Intent(Settings.ACTION_SOUND_SETTINGS)
                }
                launchSettingsIntent(
                    intent = intent,
                    fallback = Intent(Settings.ACTION_SOUND_SETTINGS),
                    summary = "Opened Volume controls panel.",
                    speech = "Volume panel khol diya hai."
                )
            }

            else -> ActionOutcome(false, ActionStatus.BLOCKED, "Unsupported system panel \"$panel\".")
        }
    }

    private fun launchSettingsIntent(
        intent: Intent,
        fallback: Intent,
        summary: String,
        speech: String
    ): ActionOutcome {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val primaryOk = runCatching { context.startActivity(intent) }.isSuccess
        if (primaryOk) {
            return ActionOutcome(true, ActionStatus.EXECUTED, summary, speechText = speech)
        }
        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val fallbackOk = runCatching { context.startActivity(fallback) }.isSuccess
        return if (fallbackOk) {
            ActionOutcome(true, ActionStatus.EXECUTED, summary, speechText = speech)
        } else {
            ActionOutcome(false, ActionStatus.FAILED, "Could not open Android system panel.")
        }
    }

    private fun controlFlashlight(state: String): ActionOutcome {
        val hasFlash = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
        if (!hasFlash) {
            return ActionOutcome(
                ok = false,
                status = ActionStatus.FAILED,
                summary = "Flashlight hardware not available on this device.",
                speechText = "Boss, is phone mein flashlight available nahi hai."
            )
        }
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return ActionOutcome(false, ActionStatus.FAILED, "CameraManager unavailable.")
        val cameraId = runCatching {
            cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val flashAvailable = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val lensFacing = chars.get(CameraCharacteristics.LENS_FACING)
                flashAvailable && lensFacing == CameraCharacteristics.LENS_FACING_BACK
            } ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()

        if (cameraId == null) {
            return ActionOutcome(
                ok = false,
                status = ActionStatus.FAILED,
                summary = "No camera flash unit found.",
                speechText = "Boss, torch access nahi mil paya."
            )
        }

        val target = when (state) {
            "on" -> true
            "off" -> false
            else -> !torchEnabled
        }

        return try {
            cameraManager.setTorchMode(cameraId, target)
            torchEnabled = target
            val label = if (target) "ON" else "OFF"
            ActionOutcome(
                ok = true,
                status = ActionStatus.EXECUTED,
                summary = "Flashlight turned $label.",
                speechText = if (target) "Ho gaya Boss, torch on hai!" else "Ho gaya Boss, torch off hai!"
            )
        } catch (e: Exception) {
            ActionOutcome(
                ok = false,
                status = ActionStatus.FAILED,
                summary = "Android refused flashlight toggle: ${e.message ?: "camera busy"}",
                speechText = "Boss, torch toggle nahi ho paya. Camera kisi aur app mein open ho sakta hai."
            )
        }
    }

    private fun setAlarm(hour: Int, minute: Int, label: String): ActionOutcome {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val formatted = String.format(Locale.getDefault(), "%02d:%02d", hour, minute)
        return runCatching {
            context.startActivity(intent)
            ActionOutcome(
                ok = true,
                status = ActionStatus.EXECUTED,
                summary = "Opened Clock to set alarm for $formatted ($label).",
                speechText = "Ho gaya Boss! $formatted ka alarm set kar diya hai."
            )
        }.getOrElse {
            ActionOutcome(
                ok = false,
                status = ActionStatus.FAILED,
                summary = "No compatible Clock app available to set alarm.",
                speechText = "Boss, alarm app open nahi ho paya."
            )
        }
    }

    private fun setTimer(seconds: Int, label: String): ActionOutcome {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val friendly = if (seconds >= 60 && seconds % 60 == 0) "${seconds / 60} minute" else "$seconds second"
        return runCatching {
            context.startActivity(intent)
            ActionOutcome(
                ok = true,
                status = ActionStatus.EXECUTED,
                summary = "Opened Clock to start $friendly timer.",
                speechText = "Ho gaya Boss! $friendly ka timer laga diya hai."
            )
        }.getOrElse {
            ActionOutcome(
                ok = false,
                status = ActionStatus.FAILED,
                summary = "No compatible Clock app available to start timer.",
                speechText = "Boss, timer app open nahi ho paya."
            )
        }
    }

    private fun adjustVolume(action: String): ActionOutcome {
        if (action == "panel") return openSystemPanel("volume")
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return ActionOutcome(false, ActionStatus.FAILED, "AudioManager unavailable.")
        return try {
            val stream = AudioManager.STREAM_MUSIC
            when (action) {
                "up" -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    ActionOutcome(true, ActionStatus.EXECUTED, "Media volume increased.", "Ho gaya Boss, volume badha diya.")
                }
                "down" -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    ActionOutcome(true, ActionStatus.EXECUTED, "Media volume decreased.", "Ho gaya Boss, volume kam kar diya.")
                }
                "mute" -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                    ActionOutcome(true, ActionStatus.EXECUTED, "Media volume muted.", "Ho gaya Boss, volume mute kar diya.")
                }
                "unmute" -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                    runCatching { am.ringerMode = AudioManager.RINGER_MODE_NORMAL }
                    ActionOutcome(true, ActionStatus.EXECUTED, "Media volume unmuted.", "Ho gaya Boss, volume unmute kar diya.")
                }
                "vibrate" -> {
                    val ok = runCatching {
                        am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                        true
                    }.getOrDefault(false)
                    if (ok) {
                        ActionOutcome(true, ActionStatus.EXECUTED, "Phone set to vibrate mode.", "Ho gaya Boss, vibrate mode on hai.")
                    } else {
                        ActionOutcome(false, ActionStatus.FAILED, "Android DND policy blocked vibrate mode.", "Boss, vibrate mode ke liye Do Not Disturb permission chahiye.")
                    }
                }
                "max" -> {
                    val max = am.getStreamMaxVolume(stream)
                    am.setStreamVolume(stream, max, AudioManager.FLAG_SHOW_UI)
                    ActionOutcome(true, ActionStatus.EXECUTED, "Media volume set to maximum ($max).", "Ho gaya Boss, volume full kar diya.")
                }
                else -> openSystemPanel("volume")
            }
        } catch (e: Exception) {
            ActionOutcome(false, ActionStatus.FAILED, "Could not adjust volume: ${e.message}")
        }
    }

    private fun readBatteryStatus(): ActionOutcome {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val pctFromMgr = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val pct = if (pctFromMgr in 0..100) {
            pctFromMgr
        } else {
            val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) (level * 100) / scale else -1
        }
        return if (pct in 0..100) {
            val chgText = if (charging) "charging par hai" else "charging par nahi hai"
            val enChg = if (charging) "charging" else "not charging"
            ActionOutcome(
                ok = true,
                status = ActionStatus.EXECUTED,
                summary = "Battery: $pct% ($enChg).",
                speechText = "Boss, battery $pct percent hai aur abhi $chgText."
            )
        } else {
            ActionOutcome(false, ActionStatus.FAILED, "Battery percentage unavailable.")
        }
    }

    private fun readDateTime(): ActionOutcome {
        val now = Date()
        val timeText = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(now)
        val dateText = SimpleDateFormat("EEEE, dd MMMM yyyy", Locale.getDefault()).format(now)
        return ActionOutcome(
            ok = true,
            status = ActionStatus.EXECUTED,
            summary = "Current time: $timeText · $dateText.",
            speechText = "Boss, abhi $timeText ho rahe hain, aur aaj $dateText hai."
        )
    }

    private fun dispatchMediaControl(action: String): ActionOutcome {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return ActionOutcome(false, ActionStatus.FAILED, "AudioManager unavailable.")
        val keyCode = when (action) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        return runCatching {
            val t = SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, keyCode, 0))
            am.dispatchMediaKeyEvent(KeyEvent(t, t + 10, KeyEvent.ACTION_UP, keyCode, 0))
            ActionOutcome(
                ok = true,
                status = ActionStatus.EXECUTED,
                summary = "Sent media key: $action.",
                speechText = "Ho gaya Boss!"
            )
        }.getOrElse {
            ActionOutcome(false, ActionStatus.FAILED, "Could not send media control event.")
        }
    }

    private fun openSettingsPage(page: String): ActionOutcome {
        val action = when (page) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "hotspot" -> Settings.ACTION_WIRELESS_SETTINGS
            "airplane" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "display", "dark_mode" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "date" -> Settings.ACTION_DATE_SETTINGS
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "storage" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            "privacy" -> Settings.ACTION_PRIVACY_SETTINGS
            "security" -> Settings.ACTION_SECURITY_SETTINGS
            "language" -> Settings.ACTION_LOCALE_SETTINGS
            "nfc" -> Settings.ACTION_NFC_SETTINGS
            "cast" -> Settings.ACTION_CAST_SETTINGS
            "sim" -> Settings.ACTION_DATA_ROAMING_SETTINGS
            "notifications" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS
            } else {
                Settings.ACTION_SETTINGS
            }
            "developer" -> Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        return launchSettingsIntent(
            intent = Intent(action),
            fallback = Intent(Settings.ACTION_SETTINGS),
            summary = "Opened Android $page settings.",
            speech = "Ho gaya Boss, $page settings khol di hain."
        )
    }
}
