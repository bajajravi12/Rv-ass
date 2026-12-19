package com.rvassistant.android.automation

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.rvassistant.android.data.DirectGeminiClient
import com.rvassistant.android.data.GeminiBackendClient
import com.rvassistant.android.data.SearchResponse
import com.rvassistant.android.model.ActionOutcome
import com.rvassistant.android.model.ActionStatus
import com.rvassistant.android.model.AssistantSettings
import com.rvassistant.android.model.ConnectionMode
import com.rvassistant.android.model.PendingMessageConfirmation
import com.rvassistant.android.model.ToolCall
import com.rvassistant.android.security.RvSecurityPolicy

/**
 * Executes validated Gemini tool calls directly on the real Android device.
 * Never simulates success — every failure or missing permission is reported honestly.
 */
class RvActionExecutor(
    private val context: Context,
    private val backendClient: GeminiBackendClient,
    private val directClient: DirectGeminiClient
) {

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
                ActionOutcome(
                    ok = true,
                    status = ActionStatus.AWAITING_CONFIRMATION,
                    summary = "Draft prepared for $recipient. Waiting for explicit approval before opening WhatsApp.",
                    speechText = "$recipient ke liye message ready hai. Approve karne par WhatsApp draft khul jayega.",
                    requiresConfirmation = PendingMessageConfirmation(
                        id = call.id,
                        recipient = recipient,
                        message = message,
                        prompt = "Open WhatsApp draft to $recipient with message:\n\"$message\"?\n\nYou will still tap Send inside WhatsApp."
                    )
                )
            }

            else -> ActionOutcome(false, ActionStatus.BLOCKED, "Action not supported.")
        }
    }

    /**
     * Opens a pre-filled WhatsApp / share draft ONLY after explicit user approval.
     * Never claims the message was already sent.
     */
    fun launchApprovedMessageDraft(confirmation: PendingMessageConfirmation): ActionOutcome {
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
                summary = "Opened draft in WhatsApp for ${confirmation.recipient}. Tap Send inside WhatsApp to deliver.",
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

        val intent: Intent? = when (entry.id) {
            "settings" -> Intent(Settings.ACTION_SETTINGS)
            "phone" -> Intent(Intent.ACTION_DIAL)
            else -> context.packageManager.getLaunchIntentForPackage(entry.packageName)
        }

        if (intent == null) {
            return ActionOutcome(
                ok = false,
                status = ActionStatus.FAILED,
                summary = "${entry.label} (${entry.packageName}) is not installed on this device."
            )
        }

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            ActionOutcome(
                ok = true,
                status = ActionStatus.EXECUTED,
                summary = "Launched ${entry.label} on this device.",
                speechText = "${entry.label} khol diya hai."
            )
        } catch (e: Exception) {
            ActionOutcome(
                ok = false,
                status = ActionStatus.FAILED,
                summary = "Android blocked launching ${entry.label}: ${e.message}"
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
}
