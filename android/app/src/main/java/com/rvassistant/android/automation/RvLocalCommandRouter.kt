package com.rvassistant.android.automation

import com.rvassistant.android.model.ToolCall
import com.rvassistant.android.security.RvSecurityPolicy

data class LocalCommandMatch(
    val toolCall: ToolCall,
    val reply: String
)

/**
 * Pure Kotlin offline command router (JVM unit-testable).
 * Executes common Hindi/Hinglish/English phone commands instantaneously with ZERO API key,
 * ZERO internet requirement, and ZERO 429/503 rate limits.
 * Speaks in AARVI's concise "Boss" personality.
 */
object RvLocalCommandRouter {

    fun match(rawInput: String): LocalCommandMatch? {
        val text = rawInput.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase()
        val id = "local_${System.currentTimeMillis()}"

        // 1. Flashlight / Torch
        if (Regex("\\b(flashlight|torch|flash|टॉर्च|फ्लैशलाइट)\\b").containsMatchIn(lower)) {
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

        // 2. Timer (e.g., "set timer for 5 minutes", "5 minute ka timer lagao", "30 second timer")
        if (Regex("\\b(timer|टाइमर)\\b").containsMatchIn(lower)) {
            val seconds = parseTimerSeconds(lower)
            if (seconds != null && seconds > 0) {
                return LocalCommandMatch(
                    toolCall = ToolCall(id, "set_timer", mapOf("seconds" to seconds, "label" to "AARVI Timer")),
                    reply = "Okay Boss, timer set kar rahi hoon."
                )
            }
        }

        // 3. Alarm (e.g., "set alarm for 6:30 am", "subah 7 baje ka alarm lagao")
        if (Regex("\\b(alarm|अलार्म)\\b").containsMatchIn(lower)) {
            val hm = parseAlarmTime(lower)
            if (hm != null) {
                return LocalCommandMatch(
                    toolCall = ToolCall(
                        id,
                        "set_alarm",
                        mapOf("hour" to hm.first, "minute" to hm.second, "label" to "AARVI Alarm")
                    ),
                    reply = "Okay Boss, alarm set kar rahi hoon."
                )
            }
        }

        // 4. Battery information
        if (Regex("\\b(battery|charging|charge\\s*kitna|बैटरी|चार्ज)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "get_battery_status", emptyMap()),
                reply = "Okay Boss, battery check kar rahi hoon."
            )
        }

        // 5. Date and time
        if (Regex("\\b(what\\s*time|current\\s*time|time\\s*kya|kitne\\s*baje|samay|today'?s?\\s*date|what\\s*date|aaj\\s*ki\\s*date|aaj\\s*kya\\s*din|tarikh|date\\s*and\\s*time|समय|तारीख|कितने बजे)\\b").containsMatchIn(lower) ||
            lower == "time" || lower == "date"
        ) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "get_datetime", emptyMap()),
                reply = "Okay Boss, time check kar rahi hoon."
            )
        }

        // 6. Media play/pause/next/previous
        if (Regex("\\b(pause\\s*(music|song|video|media)?|play\\s*(music|song|media)?|gaana\\s*(roko|band|chalao|play)|song\\s*(pause|play|next|previous)|next\\s*song|previous\\s*song|agla\\s*gaana|pichla\\s*gaana|play\\s*pause|music\\s*(pause|play|stop))\\b").containsMatchIn(lower)) {
            val mediaAction = when {
                Regex("\\b(next|agla)\\b").containsMatchIn(lower) -> "next"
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

        // 7. Volume controls (up / down / mute / unmute / max / panel)
        if (Regex("\\b(volume|sound|aawaz|awaz|mute|unmute|आवाज|वॉल्यूम)\\b").containsMatchIn(lower)) {
            val action = when {
                Regex("\\b(unmute)\\b").containsMatchIn(lower) -> "unmute"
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
        if (Regex("\\b(lock\\s*(phone|screen|mobile)|phone\\s*lock|screen\\s*lock|lock\\s*karo|lock\\s*kar\\s*do)\\b").containsMatchIn(lower) ||
            lower.contains("फोन लॉक") || lower.contains("स्क्रीन लॉक")
        ) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "lock_screen", emptyMap()),
                reply = "Okay Boss, phone lock kar rahi hoon."
            )
        }

        // 9. System panels (Mobile Data / Wi-Fi / Internet / Bluetooth / Quick Settings / Notifications)
        if (Regex("\\b(mobile\\s*data|data\\s*(on|off|chalu|band)|net\\s*(on|off)|internet\\s*(panel|on|off))\\b").containsMatchIn(lower) ||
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
        if (Regex("\\b(bluetooth|ब्लूटूथ)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_system_panel", mapOf("panel" to "bluetooth")),
                reply = "Okay Boss, Bluetooth settings khol rahi hoon."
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

        // 10. Specific Android settings pages
        if (Regex("\\b(settings|setting|सेटिंग|सेटिंग्स)\\b").containsMatchIn(lower)) {
            val page = when {
                lower.contains("display") || lower.contains("brightness") || lower.contains("screen") -> "display"
                lower.contains("sound") || lower.contains("ringtone") -> "sound"
                lower.contains("battery") -> "battery"
                lower.contains("accessibility") -> "accessibility"
                lower.contains("app") -> "apps"
                lower.contains("date") || lower.contains("time") -> "date"
                else -> "main"
            }
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_settings", mapOf("page" to page)),
                reply = "Okay Boss, Settings khol rahi hoon."
            )
        }

        // 11. Confirmation-gated call intent ("call Rahul", "mom ko call karo", "call 9876543210")
        val callPatterns = listOf(
            Regex("^call\\s+([a-zA-Z0-9+\\s]{2,30})$", RegexOption.IGNORE_CASE),
            Regex("^([a-zA-Z0-9+\\s]{2,25})\\s+ko\\s+call\\s*(?:karo|laga\\s*do|lagao)$", RegexOption.IGNORE_CASE)
        )
        for (re in callPatterns) {
            val m = re.find(text)
            if (m != null) {
                val target = m.groupValues[1].trim()
                val digits = target.filter { it.isDigit() || it == '+' }
                val phoneArg = if (digits.length >= 6) digits else ""
                return LocalCommandMatch(
                    toolCall = ToolCall(id, "prepare_call", mapOf("recipient" to target, "phone" to phoneArg)),
                    reply = "Boss, $target ko call karne se pehle confirmation chahiye."
                )
            }
        }

        // 12. Navigation & Scroll
        if (Regex("^(go\\s*back|back|peeche\\s*jao|piche\\s*jao|back\\s*jao|पीछे जाओ)$").matches(lower)) {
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
        if (Regex("\\b(scroll\\s*down|neeche\\s*scroll|niche\\s*scroll|नीचे स्क्रॉल)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "scroll_screen", mapOf("direction" to "down")),
                reply = "Ho gaya Boss!"
            )
        }
        if (Regex("\\b(scroll\\s*up|upar\\s*scroll|ऊपर स्क्रॉल)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "scroll_screen", mapOf("direction" to "up")),
                reply = "Ho gaya Boss!"
            )
        }

        // 13. Read screen / foreground app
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

        // 14. YouTube search (Hindi/Hinglish/English)
        val ytPatterns = listOf(
            Regex("(?:youtube|yt|यूट्यूब)\\s+(?:pe|par|me|mein|on)?\\s*(.+?)\\s*(?:search\\s*karo|search|chalao|play\\s*karo|dhundho|खोजो|सर्च करो)$", RegexOption.IGNORE_CASE),
            Regex("(?:search|play)\\s+(.+?)\\s+(?:on|in)\\s+(?:youtube|yt)$", RegexOption.IGNORE_CASE)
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

        // 15. Google search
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

        // 16. Open allowlisted apps ("open youtube", "youtube kholo", "whatsapp open karo", etc.)
        val hasOpenVerb = Regex("\\b(open|launch|start|kholo|khol\\s*do|chalu\\s*karo|खोलो|खोल दो)\\b").containsMatchIn(lower)
        if (hasOpenVerb) {
            for (entry in RvSecurityPolicy.APP_REGISTRY) {
                val hit = entry.aliases.any { alias ->
                    lower == alias ||
                        lower.contains(" $alias") ||
                        lower.contains("$alias ")
                }
                if (hit) {
                    return LocalCommandMatch(
                        toolCall = ToolCall(id, "open_app", mapOf("app" to entry.id)),
                        reply = "Okay Boss, ${entry.label} khol rahi hoon."
                    )
                }
            }
        }

        return null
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
        val m = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.|baje|बजे)?").find(lower)
            ?: return null
        var hour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = m.groupValues[2].toIntOrNull() ?: 0
        val suffix = m.groupValues[3]
        if (minute !in 0..59) return null
        val isPm = suffix.startsWith("p") || lower.contains("shaam") || lower.contains("raat") || lower.contains("evening") || lower.contains("night")
        val isAm = suffix.startsWith("a") || lower.contains("subah") || lower.contains("morning")
        if (isPm && hour in 1..11) hour += 12
        if (isAm && hour == 12) hour = 0
        if (hour !in 0..23) return null
        return hour to minute
    }
}
