package com.rvassistant.android.automation

import com.rvassistant.android.model.ToolCall
import com.rvassistant.android.security.RvSecurityPolicy
import java.util.Locale
import kotlin.math.abs

data class LocalCommandMatch(
    val toolCall: ToolCall? = null,
    val reply: String,
    val localAction: String? = null
)

/**
 * Pure Kotlin offline command router (JVM unit-testable).
 * Executes common Hindi/Hinglish/English phone commands instantaneously with ZERO API key,
 * ZERO internet requirement, and ZERO 429/503 rate limits.
 * Handles Vosk en-IN phonetic spellings, spoken number words, wake-word prefixes,
 * basic math, greetings, WhatsApp/call drafts, and bare app names.
 */
object RvLocalCommandRouter {

    private val WAKE_PREFIX_REGEX = Regex(
        "^(?:(?:ok|okay|hey|hello|hi|haan|han|sun|suno|please|zara|boss|ek\\s+kaam\\s+karo)\\s+)*(?:(?:vini|vinny|vinnie|veeni|wini|winnie|aarvi|rv|विनी|वीनी)\\s+)+",
        RegexOption.IGNORE_CASE
    )

    private val FILLER_PREFIX_REGEX = Regex(
        "^(?:(?:please|plz|zara|yaar|boss|ek\\s+kaam\\s+karo|mere\\s+liye)\\s+)+",
        RegexOption.IGNORE_CASE
    )

    private val NUMBER_WORDS: Map<String, Int> = mapOf(
        "zero" to 0, "shunya" to 0,
        "one" to 1, "ek" to 1, "a" to 1,
        "two" to 2, "do" to 2,
        "three" to 3, "teen" to 3,
        "four" to 4, "char" to 4, "chaar" to 4,
        "five" to 5, "paanch" to 5, "panch" to 5,
        "six" to 6, "chhe" to 6, "che" to 6, "chah" to 6,
        "seven" to 7, "saat" to 7, "sat" to 7,
        "eight" to 8, "aath" to 8, "ath" to 8,
        "nine" to 9, "nau" to 9, "no" to 9,
        "ten" to 10, "das" to 10,
        "eleven" to 11, "gyarah" to 11,
        "twelve" to 12, "barah" to 12,
        "thirteen" to 13, "terah" to 13,
        "fourteen" to 14, "chaudah" to 14,
        "fifteen" to 15, "pandrah" to 15,
        "sixteen" to 16, "solah" to 16,
        "seventeen" to 17, "satrah" to 17,
        "eighteen" to 18, "atharah" to 18,
        "nineteen" to 19, "unnis" to 19,
        "twenty" to 20, "bees" to 20,
        "twenty five" to 25, "pachis" to 25, "pachchis" to 25,
        "thirty" to 30, "tees" to 30,
        "forty" to 40, "chalis" to 40, "chaalis" to 40,
        "forty five" to 45, "paintalis" to 45,
        "fifty" to 50, "pachas" to 50, "pachaas" to 50,
        "sixty" to 60, "saath" to 60,
        "seventy" to 70, "sattar" to 70,
        "eighty" to 80, "assi" to 80,
        "ninety" to 90, "nabbe" to 90,
        "hundred" to 100, "sau" to 100
    )

    private val TENS_WORDS = mapOf(
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
        "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90
    )

    private val UNITS_WORDS = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
        "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9
    )

    private fun normalizeInput(rawInput: String): String {
        var cleaned = rawInput.trim()
            .replace(Regex("[.,!?।]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        // Repeatedly strip wake-word and conversational fillers so "Ok Vini please torch on" works cleanly
        cleaned = WAKE_PREFIX_REGEX.replace(cleaned, "").trim()
        cleaned = FILLER_PREFIX_REGEX.replace(cleaned, "").trim()
        return cleaned
    }

    private fun normalizeSpokenNumbers(input: String): String {
        var s = input.lowercase(Locale.ROOT)
            .replace("aadha ghanta", "30 minutes")
            .replace("adha ghanta", "30 minutes")
            .replace("half hour", "30 minutes")
            .replace("half an hour", "30 minutes")
            .replace("dedh ghanta", "90 minutes")
            .replace("dhai ghanta", "150 minutes")
            .replace("one and half hour", "90 minutes")

        // Compound English numbers like "twenty five" -> "25"
        for ((tensWord, tensVal) in TENS_WORDS) {
            for ((unitWord, unitVal) in UNITS_WORDS) {
                s = s.replace(Regex("\\b$tensWord\\s+$unitWord\\b"), (tensVal + unitVal).toString())
            }
        }
        // Single-word English & Hindi numbers (skip ambiguous "a" / "no" outside timer/math)
        val safeEntries = NUMBER_WORDS.entries
            .filter { it.key != "a" && it.key != "no" && !it.key.contains(" ") }
            .sortedByDescending { it.key.length }
        for ((word, value) in safeEntries) {
            s = s.replace(Regex("\\b${Regex.escape(word)}\\b"), value.toString())
        }
        return s
    }

    fun match(rawInput: String): LocalCommandMatch? {
        val text = normalizeInput(rawInput)
        if (text.isEmpty()) return null
        val lower = text.lowercase(Locale.ROOT)
        val numLower = normalizeSpokenNumbers(lower)
        val id = "local_${System.currentTimeMillis()}"

        // 0. Unlock phone (triggers official Android fingerprint/face/PIN prompt)
        if (Regex("\\b(unlock\\s*(phone|screen|mobile|device)?|phone\\s*unlock|screen\\s*unlock|lock\\s*kholo|mobile\\s*kholo|phone\\s*kholo)\\b").containsMatchIn(lower) ||
            lower == "unlock"
        ) {
            return LocalCommandMatch(
                toolCall = null,
                reply = "Boss, unlock prompt khol rahi hoon.",
                localAction = "unlock_phone"
            )
        }

        // 1. Flashlight / Torch / Light
        if (Regex("\\b(flashlight|torch|flash|flash\\s*light|light|batti|टॉर्च|फ्लैशलाइट|लाइट)\\b").containsMatchIn(lower) &&
            !lower.contains("brightness") && !lower.contains("display")
        ) {
            val state = when {
                Regex("\\b(off|band|bujha|stop|close|बंद|ऑफ)\\b").containsMatchIn(lower) -> "off"
                Regex("\\b(on|chalu|jala|start|open|चालू|ऑन|जला)\\b").containsMatchIn(lower) -> "on"
                else -> "toggle"
            }
            val reply = when (state) {
                "on" -> "Okay Boss, torch on kar rahi hoon."
                "off" -> "Okay Boss, torch band kar rahi hoon."
                else -> "Okay Boss, torch toggle kar rahi hoon."
            }
            return LocalCommandMatch(
                toolCall = ToolCall(id, "toggle_flashlight", mapOf("state" to state)),
                reply = reply
            )
        }

        // 2. Timer (supports digits AND spoken words: "five minute timer", "5 minute ka timer lagao", "aadha ghanta timer")
        if (Regex("\\b(timer|टाइमर)\\b").containsMatchIn(numLower)) {
            val seconds = parseTimerSeconds(numLower)
            if (seconds != null && seconds > 0) {
                return LocalCommandMatch(
                    toolCall = ToolCall(id, "set_timer", mapOf("seconds" to seconds, "label" to "AARVI Timer")),
                    reply = "Okay Boss, timer set kar rahi hoon."
                )
            }
        }

        // 3. Alarm (supports digits AND spoken words: "six thirty alarm", "subah chhe baje alarm")
        if (Regex("\\b(alarm|अलार्म)\\b").containsMatchIn(numLower)) {
            val hm = parseAlarmTime(numLower)
            if (hm != null) {
                return LocalCommandMatch(
                    toolCall = ToolCall(
                        id,
                        "set_alarm",
                        mapOf("hour" to hm.first, "minute" to hm.second, "label" to "AARVI Alarm")
                    ),
                    reply = "Okay Boss, alarm set kar rahi hoon."
                )
            } else {
                // Even without a specific time, open Clock app offline instead of failing!
                return LocalCommandMatch(
                    toolCall = ToolCall(id, "open_app", mapOf("app" to "clock")),
                    reply = "Okay Boss, Clock khol rahi hoon alarm ke liye."
                )
            }
        }

        // 4. Battery information
        if (Regex("\\b(battery|charging|charge\\s*kitn[ia]|बैटरी|चार्ज)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "get_battery_status", emptyMap()),
                reply = "Okay Boss, battery check kar rahi hoon."
            )
        }

        // 5. Date and time
        if (Regex("\\b(what\\s*time|current\\s*time|time\\s*kya|kitne\\s*baje|kitna\\s*time|kya\\s*time|samay|today'?s?\\s*date|what\\s*date|aaj\\s*ki\\s*date|aaj\\s*kya\\s*din|aaj\\s*kya\\s*date|tarikh|date\\s*and\\s*time|समय|तारीख|कितने बजे)\\b").containsMatchIn(lower) ||
            lower == "time" || lower == "date" || lower == "din" || lower == "aaj ki tarikh" || lower == "kya din hai"
        ) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "get_datetime", emptyMap()),
                reply = "Okay Boss, time check kar rahi hoon."
            )
        }

        // 6. Media play/pause/next/previous
        if (Regex("\\b(pause\\s*(music|song|video|media)?|resume\\s*(music|song|video|media)?|play\\s*(music|song|media)?|gaana\\s*(roko|band|chalao|play|badlo)|gana\\s*(roko|band|chalao|play|badlo)|song\\s*(pause|play|next|previous|stop|change)|next\\s*(song|track|gaana)?|previous\\s*(song|track|gaana)?|agla\\s*(gaana|gana|song)|pichla\\s*(gaana|gana|song)|play\\s*pause|music\\s*(pause|play|stop|resume|band|chalao))\\b").containsMatchIn(lower)) {
            val mediaAction = when {
                Regex("\\b(next|agla|change|badlo)\\b").containsMatchIn(lower) -> "next"
                Regex("\\b(previous|prev|pichla)\\b").containsMatchIn(lower) -> "previous"
                Regex("\\b(pause|roko|band|stop)\\b").containsMatchIn(lower) -> "pause"
                Regex("\\b(play\\s*pause)\\b").containsMatchIn(lower) -> "play_pause"
                else -> "play"
            }
            return LocalCommandMatch(
                toolCall = ToolCall(id, "media_control", mapOf("action" to mediaAction)),
                reply = "Okay Boss!"
            )
        }

        // 7. Volume controls (up / down / mute / unmute / vibrate / max / panel)
        if (Regex("\\b(volume|sound|aawaz|awaz|mute|unmute|vibrate|vibration|silent\\s*mode|ring\\s*mode|normal\\s*mode|आवाज|वॉल्यूम)\\b").containsMatchIn(lower)) {
            val action = when {
                Regex("\\b(vibrate|vibration)\\b").containsMatchIn(lower) -> "vibrate"
                Regex("\\b(unmute|ring\\s*mode|normal\\s*mode)\\b").containsMatchIn(lower) -> "unmute"
                Regex("\\b(mute|silent|chup)\\b").containsMatchIn(lower) -> "mute"
                Regex("\\b(full|max|maximum)\\b").containsMatchIn(lower) -> "max"
                Regex("\\b(up|increase|badhao|badha|zyada|high|tez|louder|ऊपर|बढ़ाओ)\\b").containsMatchIn(lower) -> "up"
                Regex("\\b(down|decrease|kam|low|dheema|quieter|lower|कम|नीचे)\\b").containsMatchIn(lower) -> "down"
                else -> "panel"
            }
            return LocalCommandMatch(
                toolCall = ToolCall(id, "adjust_volume", mapOf("action" to action)),
                reply = "Okay Boss, volume adjust kar rahi hoon."
            )
        }

        // 8. Lock phone
        if (Regex("\\b(lock\\s*(phone|screen|mobile)|phone\\s*lock|screen\\s*lock|lock\\s*karo|lock\\s*kar\\s*do|screen\\s*band\\s*karo)\\b").containsMatchIn(lower) ||
            lower.contains("फोन लॉक") || lower.contains("स्क्रीन लॉक")
        ) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "lock_screen", emptyMap()),
                reply = "Okay Boss, phone lock kar rahi hoon."
            )
        }

        // 9. System panels (Mobile Data / Wi-Fi / Hotspot / Airplane / Bluetooth / Quick Settings / Notifications)
        if (Regex("\\b(mobile\\s*data|data\\s*(on|off|chalu|band)|net\\s*(on|off|chalu|band)|internet\\s*(panel|on|off))\\b").containsMatchIn(lower) ||
            lower.contains("डेटा ऑन") || lower.contains("डेटा ऑफ")
        ) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_system_panel", mapOf("panel" to "mobile_data")),
                reply = "Okay Boss, Mobile Data settings khol rahi hoon."
            )
        }
        if (Regex("\\b(wi-?fi\\s*(on|off|settings|panel|chalu|band)?|वाई-?फाई)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_system_panel", mapOf("panel" to "wifi")),
                reply = "Okay Boss, Wi-Fi panel khol rahi hoon."
            )
        }
        if (Regex("\\b(hotspot|hot\\s*spot|हॉटस्पॉट)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_settings", mapOf("page" to "hotspot")),
                reply = "Okay Boss, Hotspot settings khol rahi hoon."
            )
        }
        if (Regex("\\b(airplane|aeroplane|flight\\s*mode|एयरप्लेन)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_settings", mapOf("page" to "airplane")),
                reply = "Okay Boss, Airplane mode settings khol rahi hoon."
            )
        }
        if (Regex("\\b(bluetooth|ब्लूटूथ)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_system_panel", mapOf("panel" to "bluetooth")),
                reply = "Okay Boss, Bluetooth settings khol rahi hoon."
            )
        }
        if (Regex("\\b(brightness|display\\s*settings?|screen\\s*brightness)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_settings", mapOf("page" to "display")),
                reply = "Okay Boss, Display settings khol rahi hoon."
            )
        }
        if (Regex("\\b(quick\\s*settings|control\\s*center)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_system_panel", mapOf("panel" to "quick_settings")),
                reply = "Okay Boss, Quick Settings khol rahi hoon."
            )
        }
        if (Regex("\\b(open\\s*notifications?|notifications?\\s*(kholo|panel|dikhao))\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_system_panel", mapOf("panel" to "notifications")),
                reply = "Okay Boss, Notifications khol rahi hoon."
            )
        }
        if (Regex("\\b(screenshot|screen\\s*shot|स्क्रीनशॉट)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_system_panel", mapOf("panel" to "screenshot")),
                reply = "Okay Boss, screenshot le rahi hoon."
            )
        }
        if (Regex("\\b(recent\\s*apps?|recents|app\\s*switcher|background\\s*apps)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_system_panel", mapOf("panel" to "recents")),
                reply = "Okay Boss, recent apps khol rahi hoon."
            )
        }
        if (Regex("\\b(power\\s*menu|switch\\s*off\\s*menu|restart\\s*menu|power\\s*dialog)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_system_panel", mapOf("panel" to "power_menu")),
                reply = "Okay Boss, power menu khol rahi hoon."
            )
        }
        if (Regex("\\b(dark\\s*mode|night\\s*mode|theme\\s*settings?)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_settings", mapOf("page" to "dark_mode")),
                reply = "Okay Boss, Display settings khol rahi hoon."
            )
        }
        if (Regex("\\b(location|gps)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_settings", mapOf("page" to "location")),
                reply = "Okay Boss, Location settings khol rahi hoon."
            )
        }
        if (Regex("\\b(storage|memory\\s*settings?)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_settings", mapOf("page" to "storage")),
                reply = "Okay Boss, Storage settings khol rahi hoon."
            )
        }
        if (Regex("\\b(developer\\s*options?|developer\\s*settings?)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_settings", mapOf("page" to "developer")),
                reply = "Okay Boss, Developer options khol rahi hoon."
            )
        }

        // 10. Specific Android settings pages
        if (Regex("\\b(settings|setting|सेटिंग|सेटिंग्स)\\b").containsMatchIn(lower)) {
            val page = when {
                lower.contains("dark") || lower.contains("night") -> "dark_mode"
                lower.contains("display") || lower.contains("brightness") || lower.contains("screen") -> "display"
                lower.contains("sound") || lower.contains("ringtone") || lower.contains("dnd") -> "sound"
                lower.contains("battery") -> "battery"
                lower.contains("accessibility") -> "accessibility"
                lower.contains("hotspot") -> "hotspot"
                lower.contains("airplane") || lower.contains("flight") -> "airplane"
                lower.contains("location") || lower.contains("gps") -> "location"
                lower.contains("storage") || lower.contains("memory") -> "storage"
                lower.contains("privacy") -> "privacy"
                lower.contains("security") || lower.contains("fingerprint") || lower.contains("face") -> "security"
                lower.contains("language") || lower.contains("keyboard") -> "language"
                lower.contains("nfc") -> "nfc"
                lower.contains("cast") || lower.contains("mirror") -> "cast"
                lower.contains("sim") || lower.contains("network") -> "sim"
                lower.contains("notification") -> "notifications"
                lower.contains("developer") -> "developer"
                lower.contains("app") -> "apps"
                lower.contains("date") || lower.contains("time") -> "date"
                else -> "main"
            }
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_settings", mapOf("page" to page)),
                reply = "Okay Boss, Settings khol rahi hoon."
            )
        }

        // 11. Offline SMS / WhatsApp message draft
        val smsPatterns = listOf(
            Regex("^sms\\s+([a-zA-Z0-9+\\s]{2,25})\\s+(.+)$", RegexOption.IGNORE_CASE),
            Regex("^([a-zA-Z0-9+\\s]{2,25})\\s+ko\\s+sms\\s*(?:karo|bhejo)\\s+(.+)$", RegexOption.IGNORE_CASE)
        )
        for (re in smsPatterns) {
            val m = re.find(text)
            if (m != null) {
                val recipient = m.groupValues[1].trim()
                val body = m.groupValues[2].trim()
                if (recipient.length in 2..40 && body.length in 1..400) {
                    return LocalCommandMatch(
                        toolCall = ToolCall(id, "prepare_message", mapOf("recipient" to recipient, "message" to body, "platform" to "sms")),
                        reply = "Okay Boss, $recipient ke liye SMS draft ready kar rahi hoon."
                    )
                }
            }
        }

        val msgPatterns = listOf(
            Regex("^(?:whatsapp|what's\\s*app|whats\\s*app|what's\\s*up)?\\s*(?:pe|par|me|mein)?\\s*([a-zA-Z0-9\\s]{2,25})\\s+ko\\s+(?:message|msg|whatsapp)\\s*(?:karo|bhejo|likho)?\\s+(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:whatsapp|what's\\s*app|whats\\s*app|what's\\s*up)?\\s*(?:pe|par|me|mein)?\\s*([a-zA-Z0-9\\s]{2,25})\\s+ko\\s+(.+?)\\s+(?:message|msg)\\s*(?:karo|bhejo)$", RegexOption.IGNORE_CASE),
            Regex("^(?:send|bhejo)\\s+(?:a\\s+)?(?:message|msg|whatsapp)\\s+to\\s+([a-zA-Z0-9\\s]{2,25})\\s+(?:saying|that|:)?\\s*(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:message|msg)\\s+([a-zA-Z0-9]{2,20})\\s+(.+)$", RegexOption.IGNORE_CASE)
        )
        for (re in msgPatterns) {
            val m = re.find(text)
            if (m != null) {
                val recipient = m.groupValues[1].trim()
                val body = m.groupValues[2].trim()
                if (recipient.length in 2..40 && body.length in 1..400 &&
                    recipient.lowercase(Locale.ROOT) !in setOf("kholo", "open", "on", "off")
                ) {
                    return LocalCommandMatch(
                        toolCall = ToolCall(id, "prepare_message", mapOf("recipient" to recipient, "message" to body, "platform" to "whatsapp")),
                        reply = "Okay Boss, $recipient ke liye WhatsApp draft ready kar rahi hoon."
                    )
                }
            }
        }

        // 12. Call draft ("call Rahul", "mom ko call karo", "call 9876543210", "dial Rahul")
        val callPatterns = listOf(
            Regex("^(?:call|dial|phone\\s*lagao)\\s+([a-zA-Z0-9+\\s]{2,30})$", RegexOption.IGNORE_CASE),
            Regex("^([a-zA-Z0-9+\\s]{2,25})\\s+ko\\s+(?:call|phone)\\s*(?:karo|laga\\s*do|lagao)?$", RegexOption.IGNORE_CASE)
        )
        for (re in callPatterns) {
            val m = re.find(text)
            if (m != null) {
                val target = m.groupValues[1].trim()
                val digits = target.filter { it.isDigit() || it == '+' }
                val phoneArg = if (digits.length >= 6) digits else ""
                return LocalCommandMatch(
                    toolCall = ToolCall(id, "prepare_call", mapOf("recipient" to target, "phone" to phoneArg)),
                    reply = "Okay Boss, $target ke liye dialer khol rahi hoon."
                )
            }
        }

        // 13. Navigation & Scroll
        if (Regex("^(go\\s*back|back|peeche\\s*jao|piche\\s*jao|back\\s*jao|peeche|piche|पीछे जाओ)$").matches(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "scroll_screen", mapOf("direction" to "back")),
                reply = "Ho gaya Boss!"
            )
        }
        if (Regex("^(go\\s*home|home|home\\s*screen|होम)$").matches(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "scroll_screen", mapOf("direction" to "home")),
                reply = "Ho gaya Boss!"
            )
        }
        if (Regex("\\b(scroll\\s*down|neeche\\s*scroll|niche\\s*scroll|neeche\\s*jao|नीचे स्क्रॉल)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "scroll_screen", mapOf("direction" to "down")),
                reply = "Ho gaya Boss!"
            )
        }
        if (Regex("\\b(scroll\\s*up|upar\\s*scroll|upar\\s*jao|ऊपर स्क्रॉल)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "scroll_screen", mapOf("direction" to "up")),
                reply = "Ho gaya Boss!"
            )
        }

        // 14. Read screen / foreground app
        if (Regex("\\b(read\\s*screen|screen\\s*padho|screen\\s*read|स्क्रीन पढ़ो)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "read_screen", emptyMap()),
                reply = "Okay Boss, screen padh rahi hoon."
            )
        }
        if (Regex("\\b(which\\s*app|foreground\\s*app|kaunsa\\s*app|konsa\\s*app)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "get_foreground_app", emptyMap()),
                reply = "Okay Boss, check kar rahi hoon."
            )
        }

        // 15. YouTube search (Hindi/Hinglish/English)
        val ytPatterns = listOf(
            Regex("(?:youtube|you\\s*tube|u\\s*tube|yt|यूट्यूब)\\s+(?:pe|par|me|mein|on)?\\s*(.+?)\\s*(?:search\\s*karo|search|chalao|play\\s*karo|dhundho|खोजो|सर्च करो)$", RegexOption.IGNORE_CASE),
            Regex("(?:youtube|you\\s*tube|u\\s*tube|yt)\\s+(?:search|play)\\s+(.+)$", RegexOption.IGNORE_CASE),
            Regex("(?:search|play)\\s+(.+?)\\s+(?:on|in)\\s+(?:youtube|you\\s*tube|yt)$", RegexOption.IGNORE_CASE)
        )
        for (re in ytPatterns) {
            val m = re.find(text)
            if (m != null) {
                val query = m.groupValues[1].trim()
                if (query.length in 2..120) {
                    return LocalCommandMatch(
                        toolCall = ToolCall(id, "youtube_search", mapOf("query" to query)),
                        reply = "Okay Boss, YouTube par \"$query\" search kar rahi hoon."
                    )
                }
            }
        }

        // 16. Google search
        val googlePatterns = listOf(
            Regex("(?:google|chrome|गूगल|क्रोम)\\s+(?:pe|par|me|mein|on)?\\s*(.+?)\\s*(?:search\\s*karo|search|dhundho|खोजो|सर्च करो)$", RegexOption.IGNORE_CASE),
            Regex("(?:google|search)\\s+(.+?)\\s+(?:on|in)\\s+(?:google|chrome)$", RegexOption.IGNORE_CASE)
        )
        for (re in googlePatterns) {
            val m = re.find(text)
            if (m != null) {
                val query = m.groupValues[1].trim()
                if (query.length in 2..120) {
                    return LocalCommandMatch(
                        toolCall = ToolCall(id, "web_search", mapOf("query" to query)),
                        reply = "Okay Boss, Google par \"$query\" search kar rahi hoon."
                    )
                }
            }
        }

        // 16b. On-screen Accessibility automation: Tap/Click button & Type text offline
        val clickPatterns = listOf(
            Regex("^(?:tap|click|press)\\s+(?:on\\s+)?(.{1,40})$", RegexOption.IGNORE_CASE),
            Regex("^(.{1,35})\\s+(?:par|pe)\\s+(?:click|tap)\\s*(?:karo|kar\\s*do)?$", RegexOption.IGNORE_CASE),
            Regex("^(.{1,35})\\s+(?:dabao|button\\s*dabao)$", RegexOption.IGNORE_CASE)
        )
        for (re in clickPatterns) {
            val m = re.find(text)
            if (m != null) {
                val label = m.groupValues[1].trim()
                if (label.isNotEmpty() && label.length <= 40) {
                    return LocalCommandMatch(
                        toolCall = ToolCall(id, "click_element", mapOf("label" to label)),
                        reply = "Okay Boss, $label par tap kar rahi hoon."
                    )
                }
            }
        }

        val typePatterns = listOf(
            Regex("^(?:type|likho)\\s+(.{1,200})$", RegexOption.IGNORE_CASE),
            Regex("^(.{1,200})\\s+(?:type\\s*karo|likho|likh\\s*do)$", RegexOption.IGNORE_CASE)
        )
        for (re in typePatterns) {
            val m = re.find(text)
            if (m != null) {
                val typed = m.groupValues[1].trim()
                if (typed.isNotEmpty() && typed.length <= 200) {
                    return LocalCommandMatch(
                        toolCall = ToolCall(id, "enter_text", mapOf("text" to typed)),
                        reply = "Okay Boss, type kar rahi hoon."
                    )
                }
            }
        }

        // 17. Open allowlisted apps (accepts wide Hindi/Hinglish verbs AND bare app names like "WhatsApp", "YouTube", "Camera")
        val hasOpenVerb = Regex("\\b(open|launch|start|kholo|khol|khol\\s*do|chalu|chalu\\s*karo|on\\s*karo|on\\s*kar\\s*do|chalao|dikhao|laga\\s*do|app|खोलो|खोल दो)\\b").containsMatchIn(lower)
        val matchedApp = RvSecurityPolicy.APP_REGISTRY.firstOrNull { entry ->
            entry.aliases.any { alias ->
                val exactMatch = lower == alias || lower == "$alias app"
                val tokenMatch = hasOpenVerb && Regex("(^|\\s)${Regex.escape(alias)}(\\s|$)").containsMatchIn(lower)
                exactMatch || tokenMatch
            }
        }
        if (matchedApp != null) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_app", mapOf("app" to matchedApp.id)),
                reply = "Okay Boss, ${matchedApp.label} khol rahi hoon."
            )
        }

        // 17b. Dynamic launch for ANY installed app on the phone ("Facebook kholo", "PhonePe open", "Flipkart chalao", "BGMI launch karo")
        if (hasOpenVerb) {
            val appCandidatePatterns = listOf(
                Regex("^(?:open|launch|start)\\s+(.{2,35})$", RegexOption.IGNORE_CASE),
                Regex("^(.{2,35})\\s+(?:kholo|khol\\s*do|khol|open\\s*karo|open|launch\\s*karo|launch|chalao|chalu\\s*karo|start\\s*karo|start|app\\s*kholo|खोलो)$", RegexOption.IGNORE_CASE)
            )
            val blockedGeneric = setOf("it", "this", "that", "ye", "wo", "kya", "kyun", "kaise", "file", "app", "karo", "do", "link", "page")
            for (re in appCandidatePatterns) {
                val m = re.find(text)
                if (m != null) {
                    val candidate = m.groupValues[1].trim()
                        .replace(Regex("\\s+app$", RegexOption.IGNORE_CASE), "")
                        .trim()
                    val words = candidate.split(Regex("\\s+"))
                    if (candidate.length in 2..35 &&
                        words.size <= 3 &&
                        candidate.lowercase(Locale.ROOT) !in blockedGeneric &&
                        Regex("^[a-zA-Z0-9\\u0900-\\u097F &.'+-]+$").matches(candidate)
                    ) {
                        return LocalCommandMatch(
                            toolCall = ToolCall(id, "open_installed_app", mapOf("app" to candidate)),
                            reply = "Okay Boss, $candidate khol rahi hoon."
                        )
                    }
                }
            }
        }

        // 18. Simple offline calculator / math (e.g., "25 plus 15", "twenty five plus fifteen", "50 ka 10 percent")
        val mathReply = tryEvaluateMath(numLower)
        if (mathReply != null) {
            return LocalCommandMatch(toolCall = null, reply = mathReply)
        }

        // 19. Concise offline greetings, identity & help (never say "internet nahi hai" for basic talk)
        if (Regex("^(hi|hello|hey|namaste|namaskar|haan|han|suno)$").matches(lower)) {
            return LocalCommandMatch(toolCall = null, reply = "Haan Boss! Bolo kya karna hai?")
        }
        if (Regex("\\b(good\\s*morning|suprabhat)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(toolCall = null, reply = "Good morning Boss! Bolo kya help karoon?")
        }
        if (Regex("\\b(good\\s*afternoon)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(toolCall = null, reply = "Good afternoon Boss! Bolo kya karna hai?")
        }
        if (Regex("\\b(good\\s*evening)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(toolCall = null, reply = "Good evening Boss! Bolo kya karna hai?")
        }
        if (Regex("\\b(good\\s*night|shubh\\s*ratri)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(toolCall = null, reply = "Good night Boss! So jao, kuch chahiye to Vini bolna.")
        }
        if (Regex("\\b(kaise\\s*ho|kya\\s*haal|how\\s*are\\s*you)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(toolCall = null, reply = "Main mast hoon Boss! Bolo kya karna hai?")
        }
        if (Regex("\\b(who\\s*are\\s*you|tum\\s*kaun\\s*ho|kaun\\s*ho|your\\s*name|naam\\s*kya\\s*hai)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(toolCall = null, reply = "Main AARVI hoon Boss, aapki assistant.")
        }
        if (Regex("\\b(thank\\s*you|thanks|shukriya|dhanyawad)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(toolCall = null, reply = "Welcome Boss!")
        }
        if (Regex("^(ok|okay|theek\\s*hai|thik\\s*hai|accha|acha|nice|good\\s*job|badhiya)$").matches(lower)) {
            return LocalCommandMatch(toolCall = null, reply = "Haan Boss!")
        }
        if (Regex("\\b(what\\s*can\\s*you\\s*do|kya\\s*kar\\s*sakte\\s*ho|offline\\s*commands|help)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = null,
                reply = "Boss, offline mein app khol sakti hoon, torch, alarm, timer, volume, battery, time, settings, media aur math kar sakti hoon."
            )
        }

        return null
    }

    /**
     * Distinguishes true internet/AI knowledge questions from unmatched local commands
     * so AARVI does not needlessly say "Main offline mode mein hoon" when a user wanted a phone action.
     */
    fun isLikelyOnlineQuestion(rawInput: String): Boolean {
        val lower = normalizeInput(rawInput).lowercase(Locale.ROOT)
        if (lower.isEmpty()) return false
        return Regex("\\b(explain|what|why|how|who|when|where|meaning|translate|define|write|essay|story|poem|joke|recipe|news|weather|mausam|score|price|rate|latest|wikipedia|summary|summarize|difference|compare|batao|samjhao|kya\\s+hota|kyun|kaise|kaun|kab|kahan)\\b")
            .containsMatchIn(lower)
    }

    private fun parseTimerSeconds(lower: String): Int? {
        val m = Regex("(\\d{1,3})\\s*(sec|secs|second|seconds|min|mins|minute|minutes|hr|hrs|hour|hours|ghanta|ghante|मिनट|सेकंड)").find(lower)
            ?: return null
        val value = m.groupValues[1].toIntOrNull() ?: return null
        val unit = m.groupValues[2]
        val secs = when {
            unit.startsWith("sec") || unit == "सेकंड" -> value
            unit.startsWith("min") || unit == "मिनट" -> value * 60
            else -> value * 3600
        }
        return secs.takeIf { it in 1..86400 }
    }

    private fun parseAlarmTime(lower: String): Pair<Int, Int>? {
        val colonMatch = Regex("(\\d{1,2}):(\\d{2})\\s*(am|pm|a\\.m\\.|p\\.m\\.|baje|बजे)?").find(lower)
        val wordMatch = Regex("(\\d{1,2})\\s+(\\d{2})\\s*(am|pm|a\\.m\\.|p\\.m\\.|baje|बजे)?").find(lower)
        val simpleMatch = Regex("(\\d{1,2})\\s*(am|pm|a\\.m\\.|p\\.m\\.|baje|बजे)").find(lower)
        val m = colonMatch ?: wordMatch ?: simpleMatch ?: return null

        var hour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = if (m === simpleMatch) 0 else (m.groupValues[2].toIntOrNull() ?: 0)
        val suffix = if (m === simpleMatch) m.groupValues[2] else m.groupValues[3]
        if (minute !in 0..59) return null
        val isPm = suffix.startsWith("p") || lower.contains("shaam") || lower.contains("raat") || lower.contains("evening") || lower.contains("night")
        val isAm = suffix.startsWith("a") || lower.contains("subah") || lower.contains("morning")
        if (isPm && hour in 1..11) hour += 12
        if (isAm && hour == 12) hour = 0
        if (hour !in 0..23) return null
        return hour to minute
    }

    private fun tryEvaluateMath(numLower: String): String? {
        // Percentage: "50 ka 10 percent" or "10 percent of 50"
        Regex("(\\d+(?:\\.\\d+)?)\\s+ka\\s+(\\d+(?:\\.\\d+)?)\\s*(?:percent|%)").find(numLower)?.let { m ->
            val base = m.groupValues[1].toDoubleOrNull() ?: return@let
            val pct = m.groupValues[2].toDoubleOrNull() ?: return@let
            val res = (base * pct) / 100.0
            return "Boss, answer ${formatMathNumber(res)} hai."
        }
        Regex("(\\d+(?:\\.\\d+)?)\\s*(?:percent|%)\\s+of\\s+(\\d+(?:\\.\\d+)?)").find(numLower)?.let { m ->
            val pct = m.groupValues[1].toDoubleOrNull() ?: return@let
            val base = m.groupValues[2].toDoubleOrNull() ?: return@let
            val res = (base * pct) / 100.0
            return "Boss, answer ${formatMathNumber(res)} hai."
        }

        // Binary arithmetic: "25 plus 15", "100 minus 30", "12 into 5", "100 divided by 4"
        val arith = Regex("(\\d+(?:\\.\\d+)?)(?:\\s*(\\+|-|\\*|/)\\s*|\\s+(plus|minus|into|times|multiply\\s+by|guna|x|divided\\s+by|divide\\s+by|divide|bhag)\\s+)(\\d+(?:\\.\\d+)?)").find(numLower)
            ?: return null
        val a = arith.groupValues[1].toDoubleOrNull() ?: return null
        val op = arith.groupValues[2].ifBlank { arith.groupValues[3] }.trim()
        val b = arith.groupValues[4].toDoubleOrNull() ?: return null
        val res = when {
            op == "+" || op == "plus" -> a + b
            op == "-" || op == "minus" -> a - b
            op == "*" || op == "x" || op == "into" || op == "times" || op == "guna" || op.startsWith("multiply") -> a * b
            op == "/" || op.startsWith("divide") || op == "bhag" -> {
                if (abs(b) < 1e-9) return "Boss, zero se divide nahi ho sakta."
                a / b
            }
            else -> return null
        }
        return "Boss, answer ${formatMathNumber(res)} hai."
    }

    private fun formatMathNumber(value: Double): String {
        val rounded = value.toLong()
        return if (abs(value - rounded.toDouble()) < 1e-9) {
            rounded.toString()
        } else {
            String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
        }
    }
}
