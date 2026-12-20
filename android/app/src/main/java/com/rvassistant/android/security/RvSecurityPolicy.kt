package com.rvassistant.android.security

import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class AppEntry(
    val id: String,
    val label: String,
    val packageName: String,
    val aliases: List<String>
)

data class ValidationOutcome(
    val valid: Boolean,
    val action: String? = null,
    val requiresPermission: String? = null,
    val requiresConfirmation: Boolean = false,
    val reason: String? = null
)

data class WakeWordMatch(
    val matched: Boolean,
    val remainder: String,
    val confidence: Float
)

/**
 * Pure Kotlin security & validation layer (JVM unit-testable without Android SDK).
 * Preserves fundotinc/joyride SkydiveEditor.sensitive() mask flags (0x81, 0x91, 0xe1, 0x12).
 */
object RvSecurityPolicy {

    val ALLOWED_ACTIONS: Set<String> = setOf(
        "open_app",
        "open_installed_app",
        "web_search",
        "youtube_search",
        "open_url",
        "read_screen",
        "click_element",
        "enter_text",
        "scroll_screen",
        "get_foreground_app",
        "lock_screen",
        "open_system_panel",
        "summarize_page",
        "prepare_message",
        "prepare_call",
        "toggle_flashlight",
        "set_alarm",
        "set_timer",
        "adjust_volume",
        "get_battery_status",
        "get_datetime",
        "media_control",
        "open_settings"
    )

    val VALID_SYSTEM_PANELS: Set<String> = setOf(
        "internet",
        "wifi",
        "mobile_data",
        "bluetooth",
        "volume",
        "quick_settings",
        "notifications",
        "recents",
        "screenshot",
        "power_menu"
    )

    val VALID_SETTINGS_PAGES: Set<String> = setOf(
        "main",
        "wifi",
        "bluetooth",
        "hotspot",
        "airplane",
        "display",
        "dark_mode",
        "sound",
        "battery",
        "apps",
        "accessibility",
        "date",
        "location",
        "storage",
        "privacy",
        "security",
        "language",
        "nfc",
        "cast",
        "sim",
        "notifications",
        "developer"
    )

    val APP_REGISTRY: List<AppEntry> = listOf(
        AppEntry("chrome", "Chrome", "com.android.chrome", listOf("chrome", "browser", "google chrome", "web", "internet browser", "क्रोम", "ब्राउज़र")),
        AppEntry("whatsapp", "WhatsApp", "com.whatsapp", listOf("whatsapp", "whats app", "what app", "watsapp", "what's app", "what's up", "wa", "व्हाट्सएप", "व्हाट्सऐप")),
        AppEntry("youtube", "YouTube", "com.google.android.youtube", listOf("youtube", "you tube", "u tube", "yt", "यूट्यूब")),
        AppEntry("telegram", "Telegram", "org.telegram.messenger", listOf("telegram", "tg", "tele", "tele gram", "टेलीग्राम")),
        AppEntry("instagram", "Instagram", "com.instagram.android", listOf("instagram", "insta gram", "insta", "ig", "इंस्टाग्राम")),
        AppEntry("gmail", "Gmail", "com.google.android.gm", listOf("gmail", "g mail", "email", "mail", "जीमेल", "ईमेल")),
        AppEntry("spotify", "Spotify", "com.spotify.music", listOf("spotify", "music", "music player", "songs", "स्पॉटिफाई")),
        AppEntry("playstore", "Play Store", "com.android.vending", listOf("play store", "playstore", "google play", "store", "प्ले स्टोर")),
        AppEntry("files", "Files", "com.google.android.apps.nbu.files", listOf("files", "file manager", "my files", "downloads", "फाइल्स")),
        AppEntry("phone", "Phone", "com.google.android.dialer", listOf("phone", "dialer", "call", "calls", "call log", "फोन")),
        AppEntry("settings", "Settings", "com.android.settings", listOf("settings", "setting", "preferences", "सेटिंग", "सेटिंग्स")),
        AppEntry("gallery", "Gallery", "com.google.android.apps.photos", listOf("gallery", "photos", "photo", "pictures", "album", "गैलरी", "फोटो")),
        AppEntry("camera", "Camera", "com.android.camera2", listOf("camera", "cam", "कैमरा")),
        AppEntry("maps", "Maps", "com.google.android.apps.maps", listOf("maps", "map", "google maps", "google map", "navigation", "मैप्स", "नक्शा")),
        AppEntry("calculator", "Calculator", "com.google.android.calculator", listOf("calculator", "calc", "कैलकुलेटर")),
        AppEntry("clock", "Clock", "com.google.android.deskclock", listOf("clock", "alarm", "timer", "घड़ी", "अलार्म"))
    )

    // Exact InputType class|variation flags preserved from Joyride SkydiveEditor.kt
    private val JOYRIDE_PASSWORD_INPUT_MASKS: Set<Int> = setOf(0x81, 0x91, 0xe1, 0x12)
    private const val INPUT_TYPE_MASK_CLASS = 0x0000000f
    private const val INPUT_TYPE_MASK_VARIATION = 0x00000ff0

    private val SENSITIVE_LABEL_REGEX = Regex(
        "password|passcode|\\botp\\b|\\bpin\\b|\\bcvv\\b|card\\s*number|bank\\s*account|upi\\s*pin|secret\\s*key|api\\s*key",
        RegexOption.IGNORE_CASE
    )

    private val PRIVATE_HOST_REGEXES = listOf(
        Regex("^localhost$", RegexOption.IGNORE_CASE),
        Regex("^127\\."),
        Regex("^10\\."),
        Regex("^192\\.168\\."),
        Regex("^169\\.254\\."),
        Regex("^172\\.(1[6-9]|2\\d|3[0-1])\\."),
        Regex("^0\\."),
        Regex("^\\[::1\\]$"),
        Regex("\\.local$", RegexOption.IGNORE_CASE)
    )

    fun resolveApp(rawName: String?): AppEntry? {
        val cleaned = rawName?.trim()?.lowercase().orEmpty()
        if (cleaned.isEmpty()) return null
        return APP_REGISTRY.firstOrNull { entry ->
            cleaned == entry.id ||
                cleaned == entry.packageName.lowercase() ||
                entry.aliases.contains(cleaned)
        }
    }

    fun isSensitiveField(label: String, isPassword: Boolean = false, inputType: Int = 0): Boolean {
        if (isPassword) return true
        val mask = inputType and (INPUT_TYPE_MASK_CLASS or INPUT_TYPE_MASK_VARIATION)
        if (mask in JOYRIDE_PASSWORD_INPUT_MASKS) return true
        return SENSITIVE_LABEL_REGEX.containsMatchIn(label)
    }

    fun redactValue(label: String, rawValue: String, isPassword: Boolean = false, inputType: Int = 0): String {
        return if (isSensitiveField(label, isPassword, inputType)) {
            "[REDACTED — sensitive field protected]"
        } else {
            rawValue
        }
    }

    fun validateHttpsUrl(rawUrl: String?, allowLoopbackForBackend: Boolean = false): Pair<Boolean, String> {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return false to "URL must be non-empty."
        if (trimmed.length > 1024) return false to "URL exceeds 1024 character limit."

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return false to "URL format is invalid."
        }

        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        if (host.isEmpty()) return false to "URL host is missing."

        val isLoopback = host == "127.0.0.1" || host == "localhost" || host == "10.0.2.2"
        if (allowLoopbackForBackend && isLoopback && (scheme == "http" || scheme == "https")) {
            return true to trimmed
        }

        if (scheme != "https") {
            return false to "Only https:// URLs are permitted (blocked \"$scheme:\")."
        }
        if (PRIVATE_HOST_REGEXES.any { it.containsMatchIn(host) }) {
            return false to "Private or local host \"$host\" is blocked."
        }
        return true to trimmed
    }

    fun validateToolCall(
        rawName: String,
        args: Map<String, Any?>,
        screenReadAllowed: Boolean,
        accessibilityAllowed: Boolean
    ): ValidationOutcome {
        val name = rawName.trim()
        if (name !in ALLOWED_ACTIONS) {
            return ValidationOutcome(
                valid = false,
                reason = "Action \"$name\" is not in the RV Assistant allowlist."
            )
        }

        return when (name) {
            "open_app" -> {
                val appArg = (args["app"] ?: args["app_name"])?.toString()
                if (appArg.equals("home", ignoreCase = true)) {
                    ValidationOutcome(valid = true, action = name)
                } else if (resolveApp(appArg) == null) {
                    val allowed = APP_REGISTRY.joinToString(", ") { it.label }
                    ValidationOutcome(
                        valid = false,
                        action = name,
                        reason = "Unsupported app \"${appArg.orEmpty()}\". Allowed: $allowed."
                    )
                } else {
                    ValidationOutcome(valid = true, action = name)
                }
            }

            "open_installed_app" -> {
                val appArg = (args["app"] ?: args["app_name"])?.toString()?.trim().orEmpty()
                val safeLabel = Regex("^[a-zA-Z0-9\\u0900-\\u097F &.'+-]{2,40}$").matches(appArg)
                if (!safeLabel) {
                    ValidationOutcome(
                        valid = false,
                        action = name,
                        reason = "Invalid app name \"$appArg\"."
                    )
                } else {
                    ValidationOutcome(valid = true, action = name)
                }
            }

            "web_search", "youtube_search" -> {
                val query = args["query"]?.toString()?.trim().orEmpty()
                if (query.isEmpty() || query.length > 240) {
                    ValidationOutcome(valid = false, action = name, reason = "Search query must be 1–240 characters.")
                } else {
                    ValidationOutcome(valid = true, action = name)
                }
            }

            "open_url" -> {
                val (ok, detail) = validateHttpsUrl(args["url"]?.toString())
                if (!ok) ValidationOutcome(valid = false, action = name, reason = detail)
                else ValidationOutcome(valid = true, action = name)
            }

            "read_screen" -> {
                if (!screenReadAllowed) {
                    ValidationOutcome(
                        valid = false,
                        action = name,
                        requiresPermission = "screen_read",
                        reason = "Screen reading consent is disabled. Enable it in Settings first."
                    )
                } else {
                    ValidationOutcome(valid = true, action = name)
                }
            }

            "click_element" -> {
                if (!accessibilityAllowed) {
                    ValidationOutcome(
                        valid = false,
                        action = name,
                        requiresPermission = "accessibility",
                        reason = "Accessibility controls are disabled in Settings."
                    )
                } else {
                    val label = (args["label"] ?: args["element_label"])?.toString()?.trim().orEmpty()
                    if (label.isEmpty() || label.length > 120) {
                        ValidationOutcome(valid = false, action = name, reason = "Element label must be 1–120 characters.")
                    } else if (isSensitiveField(label)) {
                        ValidationOutcome(
                            valid = false,
                            action = name,
                            reason = "Refused to tap sensitive element \"$label\"."
                        )
                    } else {
                        ValidationOutcome(valid = true, action = name)
                    }
                }
            }

            "enter_text" -> {
                if (!accessibilityAllowed) {
                    ValidationOutcome(
                        valid = false,
                        action = name,
                        requiresPermission = "accessibility",
                        reason = "Accessibility controls are disabled in Settings."
                    )
                } else {
                    val text = args["text"]?.toString()?.trim().orEmpty()
                    val field = args["field_label"]?.toString()?.trim().orEmpty()
                    if (text.isEmpty() || text.length > 500) {
                        ValidationOutcome(valid = false, action = name, reason = "Text must be 1–500 characters.")
                    } else if (field.isNotEmpty() && isSensitiveField(field)) {
                        ValidationOutcome(
                            valid = false,
                            action = name,
                            reason = "Refused to type into sensitive field \"$field\"."
                        )
                    } else {
                        ValidationOutcome(valid = true, action = name)
                    }
                }
            }

            "scroll_screen" -> {
                if (!accessibilityAllowed) {
                    ValidationOutcome(
                        valid = false,
                        action = name,
                        requiresPermission = "accessibility",
                        reason = "Accessibility controls are disabled in Settings."
                    )
                } else {
                    val dir = args["direction"]?.toString()?.lowercase()?.trim() ?: "down"
                    if (dir !in setOf("up", "down", "back", "home")) {
                        ValidationOutcome(valid = false, action = name, reason = "Direction must be up, down, back, or home.")
                    } else {
                        ValidationOutcome(valid = true, action = name)
                    }
                }
            }

            "get_foreground_app" -> ValidationOutcome(valid = true, action = name)

            "lock_screen" -> {
                if (!accessibilityAllowed) {
                    ValidationOutcome(
                        valid = false,
                        action = name,
                        requiresPermission = "accessibility",
                        reason = "Enable Accessibility controls in Settings to lock the phone screen."
                    )
                } else {
                    ValidationOutcome(valid = true, action = name)
                }
            }

            "open_system_panel" -> {
                val panel = args["panel"]?.toString()?.lowercase()?.trim().orEmpty()
                if (panel !in VALID_SYSTEM_PANELS) {
                    val allowed = VALID_SYSTEM_PANELS.joinToString(", ")
                    ValidationOutcome(
                        valid = false,
                        action = name,
                        reason = "Unsupported system panel \"$panel\". Allowed: $allowed."
                    )
                } else if ((panel == "quick_settings" || panel == "notifications" || panel == "recents" || panel == "screenshot" || panel == "power_menu") && !accessibilityAllowed) {
                    ValidationOutcome(
                        valid = false,
                        action = name,
                        requiresPermission = "accessibility",
                        reason = "Enable Accessibility controls in Settings to open $panel."
                    )
                } else {
                    ValidationOutcome(valid = true, action = name)
                }
            }

            "summarize_page" -> {
                val url = args["url"]?.toString()?.trim().orEmpty()
                if (url.isNotEmpty()) {
                    val (ok, detail) = validateHttpsUrl(url)
                    if (!ok) ValidationOutcome(valid = false, action = name, reason = detail)
                    else ValidationOutcome(valid = true, action = name)
                } else if (!screenReadAllowed) {
                    ValidationOutcome(
                        valid = false,
                        action = name,
                        requiresPermission = "screen_read",
                        reason = "Screen reading consent is disabled in Settings."
                    )
                } else {
                    ValidationOutcome(valid = true, action = name)
                }
            }

            "prepare_message" -> {
                val recipient = args["recipient"]?.toString()?.trim().orEmpty()
                val message = args["message"]?.toString()?.trim().orEmpty()
                if (recipient.isEmpty() || message.isEmpty() || message.length > 500) {
                    ValidationOutcome(
                        valid = false,
                        action = name,
                        reason = "Message draft requires a recipient and text (1–500 chars)."
                    )
                } else {
                    ValidationOutcome(valid = true, action = name, requiresConfirmation = true)
                }
            }

            "prepare_call" -> {
                val recipient = args["recipient"]?.toString()?.trim().orEmpty()
                val phone = args["phone"]?.toString()?.trim().orEmpty()
                val digitsOnly = phone.filter { it.isDigit() || it == '+' }
                if (recipient.isEmpty() && digitsOnly.isEmpty()) {
                    ValidationOutcome(
                        valid = false,
                        action = name,
                        reason = "Call requires a recipient name or phone number."
                    )
                } else {
                    ValidationOutcome(valid = true, action = name, requiresConfirmation = true)
                }
            }

            "toggle_flashlight" -> {
                val state = args["state"]?.toString()?.lowercase()?.trim().orEmpty().ifBlank { "toggle" }
                if (state !in setOf("on", "off", "toggle")) {
                    ValidationOutcome(valid = false, action = name, reason = "Flashlight state must be on, off, or toggle.")
                } else {
                    ValidationOutcome(valid = true, action = name)
                }
            }

            "set_alarm" -> {
                val hour = (args["hour"] as? Number)?.toInt() ?: args["hour"]?.toString()?.toIntOrNull() ?: -1
                val minute = (args["minute"] as? Number)?.toInt() ?: args["minute"]?.toString()?.toIntOrNull() ?: 0
                if (hour !in 0..23 || minute !in 0..59) {
                    ValidationOutcome(valid = false, action = name, reason = "Alarm requires valid hour (0-23) and minute (0-59).")
                } else {
                    ValidationOutcome(valid = true, action = name)
                }
            }

            "set_timer" -> {
                val seconds = (args["seconds"] as? Number)?.toInt() ?: args["seconds"]?.toString()?.toIntOrNull() ?: 0
                if (seconds !in 1..86400) {
                    ValidationOutcome(valid = false, action = name, reason = "Timer duration must be between 1 second and 24 hours.")
                } else {
                    ValidationOutcome(valid = true, action = name)
                }
            }

            "adjust_volume" -> {
                val action = args["action"]?.toString()?.lowercase()?.trim().orEmpty().ifBlank { "panel" }
                if (action !in setOf("up", "down", "mute", "unmute", "vibrate", "max", "panel")) {
                    ValidationOutcome(valid = false, action = name, reason = "Volume action must be up, down, mute, unmute, vibrate, max, or panel.")
                } else {
                    ValidationOutcome(valid = true, action = name)
                }
            }

            "get_battery_status", "get_datetime" -> ValidationOutcome(valid = true, action = name)

            "media_control" -> {
                val action = args["action"]?.toString()?.lowercase()?.trim().orEmpty().ifBlank { "play_pause" }
                if (action !in setOf("play_pause", "play", "pause", "next", "previous")) {
                    ValidationOutcome(valid = false, action = name, reason = "Media action must be play_pause, play, pause, next, or previous.")
                } else {
                    ValidationOutcome(valid = true, action = name)
                }
            }

            "open_settings" -> {
                val page = args["page"]?.toString()?.lowercase()?.trim().orEmpty().ifBlank { "main" }
                if (page !in VALID_SETTINGS_PAGES) {
                    ValidationOutcome(valid = false, action = name, reason = "Unsupported settings page \"$page\".")
                } else {
                    ValidationOutcome(valid = true, action = name)
                }
            }

            else -> ValidationOutcome(valid = false, reason = "Action blocked.")
        }
    }

    /**
     * Strict wake-phrase matcher for AARVI's wake phrase "Vini" (and Hindi/phonetic forms of "Vini").
     * Anchored at utterance start so legacy phrases like "Rv", "Only Rv", or "Hello RV" and mid-word matches do NOT trigger.
     */
    fun matchWakeWord(transcript: String, wakePhrase: String = "Vini", sensitivity: Float = 0.7f): WakeWordMatch {
        val normText = transcript.trim().lowercase()
            .replace(Regex("[.,!?।]+"), " ")
            .replace(Regex("\\s+"), " ")
        val normPhrase = wakePhrase.trim().lowercase()
            .replace(Regex("[.,!?।]+"), " ")
            .replace(Regex("\\s+"), " ")
        if (normText.isEmpty() || normPhrase.isEmpty()) {
            return WakeWordMatch(false, "", 0f)
        }

        val isDefaultVini = normPhrase in setOf("vini", "vinny", "vinnie", "veeni", "wini", "winnie", "विनी", "वीनी")
        val variants = linkedSetOf(normPhrase)
        if (isDefaultVini) {
            variants.addAll(listOf("vini", "vinny", "vinnie", "veeni", "wini", "winnie", "विनी", "वीनी"))
            if (sensitivity >= 0.72f) {
                variants.addAll(listOf("veeny", "veni", "bini", "binny", "we knee"))
            }
        }

        for (variant in variants) {
            val escaped = Regex.escape(variant)
            val re = Regex("^$escaped(?:\\s+(.*))?$")
            val m = re.find(normText)
            if (m != null) {
                val remainder = m.groupValues.getOrNull(1).orEmpty().trim()
                val conf = if (variant == normPhrase) 1.0f else if (variant.startsWith("vin")) 0.92f else 0.8f
                return WakeWordMatch(true, remainder, conf)
            }
        }
        return WakeWordMatch(false, "", 0f)
    }

    fun buildGoogleSearchUrl(query: String): String =
        "https://www.google.com/search?q=" + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())

    fun buildYouTubeSearchUrl(query: String): String =
        "https://www.youtube.com/results?search_query=" + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())

    fun buildWhatsAppDraftUrl(message: String): String =
        "https://wa.me/?text=" + URLEncoder.encode(message.trim(), StandardCharsets.UTF_8.name())
}
