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
 */
object RvLocalCommandRouter {

    fun match(rawInput: String): LocalCommandMatch? {
        val text = rawInput.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase()
        val id = "local_${System.currentTimeMillis()}"

        // 1. Lock phone
        if (Regex("\\b(lock\\s*(phone|screen|mobile)|phone\\s*lock|screen\\s*lock|lock\\s*karo|lock\\s*kar\\s*do)\\b").containsMatchIn(lower) ||
            lower.contains("फोन लॉक") || lower.contains("स्क्रीन लॉक")
        ) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "lock_screen", emptyMap()),
                reply = "Phone lock kar raha hoon."
            )
        }

        // 2. System panels (Mobile Data / Wi-Fi / Internet / Bluetooth / Volume / Quick Settings / Notifications)
        if (Regex("\\b(mobile\\s*data|data\\s*(on|off|chalu|band)|net\\s*(on|off)|internet\\s*(panel|on|off))\\b").containsMatchIn(lower) ||
            lower.contains("डेटा ऑन") || lower.contains("डेटा ऑफ")
        ) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_system_panel", mapOf("panel" to "mobile_data")),
                reply = "Mobile Data settings khol raha hoon."
            )
        }
        if (Regex("\\b(wi-?fi\\s*(on|off|settings|panel|chalu|band)?|वाई-?फाई)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_system_panel", mapOf("panel" to "wifi")),
                reply = "Wi-Fi panel khol raha hoon."
            )
        }
        if (Regex("\\b(bluetooth|ब्लूटूथ)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_system_panel", mapOf("panel" to "bluetooth")),
                reply = "Bluetooth settings khol raha hoon."
            )
        }
        if (Regex("\\b(volume|sound|आवाज|वॉल्यूम)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_system_panel", mapOf("panel" to "volume")),
                reply = "Volume controls khol raha hoon."
            )
        }
        if (Regex("\\b(quick\\s*settings|control\\s*center)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_system_panel", mapOf("panel" to "quick_settings")),
                reply = "Quick Settings khol raha hoon."
            )
        }
        if (Regex("\\b(open\\s*notifications?|notifications?\\s*(kholo|panel|dikhao))\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "open_system_panel", mapOf("panel" to "notifications")),
                reply = "Notifications khol raha hoon."
            )
        }

        // 3. Navigation & Scroll
        if (Regex("^(go\\s*back|back|peeche\\s*jao|piche\\s*jao|back\\s*jao|पीछे जाओ)$").matches(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "scroll_screen", mapOf("direction" to "back")),
                reply = "Peeche ja raha hoon."
            )
        }
        if (Regex("^(go\\s*home|home|home\\s*screen|होम)$").matches(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "scroll_screen", mapOf("direction" to "home")),
                reply = "Home screen par ja raha hoon."
            )
        }
        if (Regex("\\b(scroll\\s*down|neeche\\s*scroll|niche\\s*scroll|नीचे स्क्रॉल)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "scroll_screen", mapOf("direction" to "down")),
                reply = "Neeche scroll kar diya."
            )
        }
        if (Regex("\\b(scroll\\s*up|upar\\s*scroll|ऊपर स्क्रॉल)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "scroll_screen", mapOf("direction" to "up")),
                reply = "Upar scroll kar diya."
            )
        }

        // 4. Read screen / foreground app
        if (Regex("\\b(read\\s*screen|screen\\s*padho|screen\\s*read|स्क्रीन पढ़ो)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "read_screen", emptyMap()),
                reply = "Screen padh raha hoon."
            )
        }
        if (Regex("\\b(which\\s*app|foreground\\s*app|kaunsa\\s*app|konsa\\s*app)\\b").containsMatchIn(lower)) {
            return LocalCommandMatch(
                toolCall = ToolCall(id, "get_foreground_app", emptyMap()),
                reply = "Foreground app check kar raha hoon."
            )
        }

        // 5. YouTube search (Hindi/Hinglish/English)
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
                        reply = "YouTube par \"$query\" search kar raha hoon."
                    )
                }
            }
        }

        // 6. Google search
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
                        reply = "Google par \"$query\" search kar raha hoon."
                    )
                }
            }
        }

        // 7. Open allowlisted apps ("open youtube", "youtube kholo", "whatsapp open karo", etc.)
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
                        reply = "${entry.label} khol raha hoon."
                    )
                }
            }
        }

        return null
    }
}
