package com.rvassistant.android.data

import com.rvassistant.android.model.BackendTestResult
import com.rvassistant.android.model.ConversationEntry
import com.rvassistant.android.model.GroundedSource
import com.rvassistant.android.model.ToolCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Direct on-device client calling Google Gemini REST API (generativelanguage.googleapis.com)
 * using the user's own API key stored in SecureKeyStore (Android Keystore AES-256-GCM).
 * Sends API key strictly in the x-goog-api-key header, never in the URL or logs.
 */
class DirectGeminiClient {

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun nowStamp(): String =
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())

    private val PREFERRED_MODEL_ORDER = listOf(
        "gemini-helium",
        "gemini-3.5-flash-lite",
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.5-pro"
    )

    private val EXCLUDED_MODEL_KEYWORDS = listOf(
        "embedding", "tts", "transcribe", "imagen", "image", "veo", "omni",
        "lyria", "live", "audio", "decision", "genie", "robotics",
        "computer-use", "deep-research", "aqa", "bisheng",
        "gemini-1.5", "gemini-2.0", "gemini-pro"
    )

    private fun resolveDirectModel(modelId: String): String =
        modelId.trim().removePrefix("models/").ifBlank { "gemini-helium" }

    private fun endpoint(modelId: String): String =
        "https://generativelanguage.googleapis.com/v1beta/models/${resolveDirectModel(modelId)}:generateContent"

    /**
     * Fetches real generateContent-capable text models enabled for THIS user's API key
     * directly from Google's Gemini API (/v1beta/models).
     */
    suspend fun discoverGenerateContentModels(apiKey: String): List<String> =
        withContext(Dispatchers.IO) {
            val key = apiKey.trim()
            if (key.isEmpty()) return@withContext emptyList()

            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=100")
                .addHeader("x-goog-api-key", key)
                .get()
                .build()

            runCatching {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        emptyList()
                    } else {
                        val raw = resp.body?.string().orEmpty()
                        val arr = JSONObject(raw).optJSONArray("models")
                        if (arr == null) {
                            emptyList()
                        } else {
                            val found = mutableListOf<String>()
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                val name = obj.optString("name").removePrefix("models/").trim()
                                if (name.isEmpty() || !name.startsWith("gemini")) continue
                                val lower = name.lowercase()
                                if (EXCLUDED_MODEL_KEYWORDS.any { lower.contains(it) }) continue
                                val methods = obj.optJSONArray("supportedGenerationMethods") ?: continue
                                var supportsGenerate = false
                                for (j in 0 until methods.length()) {
                                    if (methods.optString(j) == "generateContent") {
                                        supportsGenerate = true
                                        break
                                    }
                                }
                                if (supportsGenerate) found.add(name)
                            }
                            found.distinct().sortedBy { id ->
                                val prefIdx = PREFERRED_MODEL_ORDER.indexOf(id)
                                when {
                                    prefIdx >= 0 -> prefIdx
                                    id.contains("flash-lite") -> 20
                                    id.contains("flash") -> 30
                                    id.contains("helium") -> 10
                                    id.contains("pro") -> 50
                                    else -> 99
                                }
                            }
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }

    private fun buildFunctionDeclarations(): JSONArray {
        fun tool(
            name: String,
            description: String,
            properties: JSONObject = JSONObject(),
            required: List<String> = emptyList()
        ): JSONObject {
            val params = JSONObject()
                .put("type", "OBJECT")
                .put("properties", properties)
            if (required.isNotEmpty()) {
                params.put("required", JSONArray(required))
            }
            return JSONObject()
                .put("name", name)
                .put("description", description)
                .put("parameters", params)
        }

        val appEnum = JSONArray(
            listOf(
                "home", "chrome", "whatsapp", "youtube", "telegram", "instagram",
                "gmail", "spotify", "playstore", "files", "phone", "settings",
                "gallery", "camera", "maps", "calculator", "clock"
            )
        )
        val panelEnum = JSONArray(
            listOf("internet", "wifi", "mobile_data", "bluetooth", "volume", "quick_settings", "notifications")
        )
        val dirEnum = JSONArray(listOf("up", "down", "back", "home"))

        return JSONArray()
            .put(
                tool(
                    "open_app",
                    "Open an installed Android app on the user phone.",
                    JSONObject().put("app", JSONObject().put("type", "STRING").put("enum", appEnum)),
                    listOf("app")
                )
            )
            .put(
                tool(
                    "web_search",
                    "Search Google in Chrome and return a concise summary.",
                    JSONObject().put("query", JSONObject().put("type", "STRING")),
                    listOf("query")
                )
            )
            .put(
                tool(
                    "youtube_search",
                    "Search YouTube app for videos, songs, tutorials, or channels.",
                    JSONObject().put("query", JSONObject().put("type", "STRING")),
                    listOf("query")
                )
            )
            .put(
                tool(
                    "open_url",
                    "Open a public https:// website URL in the browser.",
                    JSONObject().put("url", JSONObject().put("type", "STRING")),
                    listOf("url")
                )
            )
            .put(
                tool(
                    "read_screen",
                    "Read visible non-sensitive text on the current phone screen (OTPs and passwords are redacted).",
                    JSONObject().put("reason", JSONObject().put("type", "STRING"))
                )
            )
            .put(
                tool(
                    "click_element",
                    "Tap a visible non-sensitive button or item by its text label.",
                    JSONObject().put("label", JSONObject().put("type", "STRING")),
                    listOf("label")
                )
            )
            .put(
                tool(
                    "enter_text",
                    "Type plain text into a visible non-sensitive input field.",
                    JSONObject()
                        .put("field_label", JSONObject().put("type", "STRING"))
                        .put("text", JSONObject().put("type", "STRING")),
                    listOf("text")
                )
            )
            .put(
                tool(
                    "scroll_screen",
                    "Scroll up, down, go back, or return to the Android Home screen.",
                    JSONObject().put("direction", JSONObject().put("type", "STRING").put("enum", dirEnum)),
                    listOf("direction")
                )
            )
            .put(tool("get_foreground_app", "Check which Android app is currently open in the foreground."))
            .put(tool("lock_screen", "Lock the Android phone screen using AccessibilityService (Android 9+)."))
            .put(
                tool(
                    "open_system_panel",
                    "Open Android Internet, Wi-Fi, Mobile Data, Bluetooth, Volume, Quick Settings, or Notification panel so user can toggle settings directly.",
                    JSONObject().put("panel", JSONObject().put("type", "STRING").put("enum", panelEnum)),
                    listOf("panel")
                )
            )
            .put(
                tool(
                    "summarize_page",
                    "Summarize the active phone screen or a public https:// URL.",
                    JSONObject().put("url", JSONObject().put("type", "STRING"))
                )
            )
            .put(
                tool(
                    "prepare_message",
                    "Prepare a WhatsApp message draft. Always asks Boss confirmation before opening WhatsApp.",
                    JSONObject()
                        .put("recipient", JSONObject().put("type", "STRING"))
                        .put("message", JSONObject().put("type", "STRING")),
                    listOf("recipient", "message")
                )
            )
            .put(
                tool(
                    "prepare_call",
                    "Prepare a Phone dialer call draft. Always asks Boss confirmation before opening the dialer.",
                    JSONObject()
                        .put("recipient", JSONObject().put("type", "STRING"))
                        .put("phone", JSONObject().put("type", "STRING")),
                    listOf("recipient")
                )
            )
            .put(
                tool(
                    "toggle_flashlight",
                    "Turn the phone flashlight/torch on, off, or toggle it.",
                    JSONObject().put("state", JSONObject().put("type", "STRING").put("enum", JSONArray(listOf("on", "off", "toggle")))),
                    listOf("state")
                )
            )
            .put(
                tool(
                    "set_alarm",
                    "Open Android Clock to set an alarm.",
                    JSONObject()
                        .put("hour", JSONObject().put("type", "INTEGER"))
                        .put("minute", JSONObject().put("type", "INTEGER"))
                        .put("label", JSONObject().put("type", "STRING")),
                    listOf("hour", "minute")
                )
            )
            .put(
                tool(
                    "set_timer",
                    "Open Android Clock to start a countdown timer.",
                    JSONObject()
                        .put("seconds", JSONObject().put("type", "INTEGER"))
                        .put("label", JSONObject().put("type", "STRING")),
                    listOf("seconds")
                )
            )
            .put(
                tool(
                    "adjust_volume",
                    "Adjust media volume up, down, mute, unmute, max, or open the volume panel.",
                    JSONObject().put("action", JSONObject().put("type", "STRING").put("enum", JSONArray(listOf("up", "down", "mute", "unmute", "max", "panel")))),
                    listOf("action")
                )
            )
            .put(tool("get_battery_status", "Read the current battery percentage and charging state."))
            .put(tool("get_datetime", "Get the current local date and time."))
            .put(
                tool(
                    "media_control",
                    "Control media playback: play_pause, play, pause, next, or previous.",
                    JSONObject().put("action", JSONObject().put("type", "STRING").put("enum", JSONArray(listOf("play_pause", "play", "pause", "next", "previous")))),
                    listOf("action")
                )
            )
            .put(
                tool(
                    "open_settings",
                    "Open a specific Android Settings screen.",
                    JSONObject().put("page", JSONObject().put("type", "STRING").put("enum", JSONArray(listOf("main", "wifi", "bluetooth", "display", "sound", "battery", "apps", "accessibility", "date")))),
                    listOf("page")
                )
            )
    }

    private fun buildSystemPrompt(languageCode: String, screenContext: String): String {
        val langGuide = when (languageCode) {
            "hi-IN" -> "Respond naturally in concise Hindi (Devanagari script)."
            "en-US", "en-IN" -> "Respond naturally in concise English."
            else -> "Respond naturally in friendly Hinglish (Hindi in Roman script mixed with clear English), matching the user's style."
        }
        return listOf(
            "You are AARVI (RV Assistant), a friendly, intelligent, concise native Android voice assistant.",
            "Always address the user as Boss (e.g., \"Okay Boss!\", \"Ho gaya Boss!\", \"Haan Boss!\").",
            langGuide,
            "Keep spoken replies short (1-3 sentences) unless Boss asks for detail.",
            "Call the matching tool immediately when asked to open apps, toggle flashlight, set alarm/timer, adjust volume, check battery or date/time, control media, open Android settings, search Google/YouTube, read screen, tap buttons, type text, scroll, go back/home, check foreground app, lock screen, open mobile data/Wi-Fi/quick settings panels, or prepare a WhatsApp draft or call.",
            "Be honest: Android blocks third-party apps from unlocking PIN/fingerprint lockscreens or silently toggling mobile data/Wi-Fi without opening the system panel.",
            "Never claim to read passwords/OTPs, bypass security, or send messages/place calls without Boss confirmation.",
            "Current Android screen context: $screenContext"
        ).joinToString("\n")
    }

    private fun friendlyError(code: Int, rawBody: String): String {
        val apiMsg = runCatching {
            JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")
        return when (code) {
            400 -> "Invalid request or API key format. ${apiMsg.take(140)}"
            401, 403 -> "Gemini API key rejected (HTTP $code). Verify key in Google AI Studio. ${apiMsg.take(120)}"
            404 -> {
                val detail = apiMsg.take(160).ifBlank { "Model not found for this API key." }
                "Model unavailable (HTTP 404): $detail"
            }
            429 -> "Gemini API quota/rate limit reached (HTTP 429). Add a backup key in Settings or wait briefly."
            503 -> "Gemini model is experiencing high demand (HTTP 503). Switching to backup model/key or try again shortly."
            else -> if (apiMsg.isNotBlank()) "HTTP $code: ${apiMsg.take(160)}" else "Gemini API returned HTTP $code."
        }
    }

    suspend fun testConnectionWithKeys(apiKeys: List<String>, modelId: String): BackendTestResult {
        val cleaned = apiKeys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) {
            return BackendTestResult(
                ok = false,
                model = resolveDirectModel(modelId),
                message = "No Gemini API key saved. Basic phone commands still work without a key!",
                timestamp = nowStamp()
            )
        }
        var lastResult: BackendTestResult? = null
        cleaned.forEachIndexed { idx, key ->
            val res = testConnection(key, modelId)
            if (res.ok) {
                val tag = if (cleaned.size > 1) " (Key #${idx + 1})" else ""
                return res.copy(message = res.message + tag)
            }
            lastResult = res.copy(message = "Key #${idx + 1}: ${res.message}")
        }
        return lastResult ?: BackendTestResult(
            ok = false,
            model = resolveDirectModel(modelId),
            message = "All configured API keys failed.",
            timestamp = nowStamp()
        )
    }

    suspend fun sendTurnWithKeys(
        apiKeys: List<String>,
        message: String,
        modelId: String,
        languageCode: String,
        screenContext: String,
        history: List<ConversationEntry>
    ): TurnResponse {
        val cleaned = apiKeys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) {
            return TurnResponse(
                ok = false,
                error = "No Gemini API key saved yet. Basic phone commands (open app, YouTube/Google search, lock, data/Wi-Fi panel) work without a key. For AI chat, add your free key in Settings."
            )
        }
        var lastErr = "All configured API keys failed."
        cleaned.forEachIndexed { idx, key ->
            val res = sendTurn(key, message, modelId, languageCode, screenContext, history)
            if (res.ok) return res
            lastErr = "Key #${idx + 1}: ${res.error ?: "failed"}"
        }
        return TurnResponse(ok = false, error = lastErr)
    }

    suspend fun testConnection(apiKey: String, modelId: String): BackendTestResult =
        withContext(Dispatchers.IO) {
            val key = apiKey.trim()
            val resolved = resolveDirectModel(modelId)
            if (key.isEmpty()) {
                return@withContext BackendTestResult(
                    ok = false,
                    model = resolved,
                    message = "Enter and save your Gemini API key from Google AI Studio first.",
                    timestamp = nowStamp()
                )
            }

            val start = System.currentTimeMillis()
            val body = JSONObject()
                .put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "Reply with exactly: RV Assistant connected.")))
                    )
                )
                .toString()

            fun buildReq(targetModel: String): Request = Request.Builder()
                .url(endpoint(targetModel))
                .addHeader("x-goog-api-key", key)
                .post(body.toRequestBody(jsonMedia))
                .build()

            try {
                var activeModel = resolved
                client.newCall(buildReq(activeModel)).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val latency = System.currentTimeMillis() - start
                    if (resp.isSuccessful) {
                        val text = extractReplyText(JSONObject(raw)).ifBlank { "RV Assistant connected." }
                        return@withContext BackendTestResult(
                            ok = true,
                            model = activeModel,
                            latencyMs = latency,
                            message = text,
                            timestamp = nowStamp()
                        )
                    }

                    // Auto-discover & fallback across available models on HTTP 404, 429, or 503 (high demand)
                    if (resp.code == 404 || resp.code == 429 || resp.code == 503) {
                        val defaults = listOf(
                            "gemini-3.5-flash-lite",
                            "gemini-2.5-flash-lite",
                            "gemini-helium",
                            "gemini-2.5-flash"
                        )
                        val discovered = discoverGenerateContentModels(key)
                        val candidates = (defaults + discovered)
                            .distinct()
                            .filterNot { it.equals(activeModel, ignoreCase = true) }
                        for (candidate in candidates.take(4)) {
                            val retryRes = runCatching {
                                client.newCall(buildReq(candidate)).execute().use { r2 ->
                                    val raw2 = r2.body?.string().orEmpty()
                                    val lat2 = System.currentTimeMillis() - start
                                    if (r2.isSuccessful) {
                                        val t2 = extractReplyText(JSONObject(raw2)).ifBlank { "RV Assistant connected." }
                                        BackendTestResult(
                                            ok = true,
                                            model = candidate,
                                            latencyMs = lat2,
                                            message = "$t2 (Auto-switched from $activeModel)",
                                            timestamp = nowStamp()
                                        )
                                    } else {
                                        null
                                    }
                                }
                            }.getOrNull()
                            if (retryRes != null) return@withContext retryRes
                        }
                        val availHint = if (discovered.isNotEmpty()) {
                            " Available on your key: ${discovered.take(5).joinToString(", ")}."
                        } else {
                            ""
                        }
                        return@withContext BackendTestResult(
                            ok = false,
                            model = activeModel,
                            latencyMs = latency,
                            message = friendlyError(resp.code, raw) + availHint,
                            timestamp = nowStamp()
                        )
                    }

                    BackendTestResult(
                        ok = false,
                        model = activeModel,
                        latencyMs = latency,
                        message = friendlyError(resp.code, raw),
                        timestamp = nowStamp()
                    )
                }
            } catch (e: Exception) {
                BackendTestResult(
                    ok = false,
                    model = resolved,
                    message = "Network error: ${e.message ?: "unable to reach Google Gemini API"}",
                    timestamp = nowStamp()
                )
            }
        }

    suspend fun sendTurn(
        apiKey: String,
        message: String,
        modelId: String,
        languageCode: String,
        screenContext: String,
        history: List<ConversationEntry>
    ): TurnResponse = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            return@withContext TurnResponse(
                ok = false,
                error = "Gemini API key not set. Open Settings -> Paste your API key -> Save Key."
            )
        }

        val contents = JSONArray()
        history.takeLast(6).forEach { entry ->
            if (entry.role == "user" || entry.role == "assistant") {
                contents.put(
                    JSONObject()
                        .put("role", if (entry.role == "assistant") "model" else "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", entry.text.take(400))))
                )
            }
        }
        contents.put(
            JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", message.take(1500))))
        )

        val payload = JSONObject()
            .put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", buildSystemPrompt(languageCode, screenContext))))
            )
            .put("contents", contents)
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", buildFunctionDeclarations())))
            .toString()

        fun buildReq(targetModel: String): Request = Request.Builder()
            .url(endpoint(targetModel))
            .addHeader("x-goog-api-key", key)
            .post(payload.toRequestBody(jsonMedia))
            .build()

        val initialModel = resolveDirectModel(modelId)
        try {
            client.newCall(buildReq(initialModel)).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val json = JSONObject(raw)
                    return@withContext TurnResponse(
                        ok = true,
                        reply = extractReplyText(json),
                        toolCalls = extractFunctionCalls(json),
                        resolvedModel = initialModel
                    )
                }
                if (resp.code == 404 || resp.code == 429 || resp.code == 503) {
                    val defaults = listOf(
                        "gemini-3.5-flash-lite",
                        "gemini-2.5-flash-lite",
                        "gemini-helium",
                        "gemini-2.5-flash"
                    )
                    val discovered = discoverGenerateContentModels(key)
                    val candidates = (defaults + discovered)
                        .distinct()
                        .filterNot { it.equals(initialModel, ignoreCase = true) }
                    for (candidate in candidates.take(4)) {
                        val fallback = runCatching {
                            client.newCall(buildReq(candidate)).execute().use { r2 ->
                                if (!r2.isSuccessful) return@use null
                                val raw2 = r2.body?.string().orEmpty()
                                val json2 = JSONObject(raw2)
                                TurnResponse(
                                    ok = true,
                                    reply = extractReplyText(json2),
                                    toolCalls = extractFunctionCalls(json2),
                                    resolvedModel = candidate
                                )
                            }
                        }.getOrNull()
                        if (fallback != null) return@withContext fallback
                    }
                }
                TurnResponse(ok = false, error = friendlyError(resp.code, raw))
            }
        } catch (e: Exception) {
            TurnResponse(
                ok = false,
                error = "Could not reach Google Gemini API: ${e.message ?: "check internet connection"}"
            )
        }
    }

    suspend fun searchOrSummarize(
        apiKey: String,
        modelId: String,
        languageCode: String,
        query: String? = null,
        url: String? = null
    ): SearchResponse = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) return@withContext SearchResponse(ok = false, error = "API key missing.")

        val langHint = when (languageCode) {
            "hi-IN" -> "Summarize in concise Hindi."
            "hinglish" -> "Summarize in concise Hinglish."
            else -> "Summarize in concise English."
        }
        val prompt = if (!url.isNullOrBlank()) {
            "Summarize the key facts from $url. $langHint"
        } else {
            "Search for: \"${query.orEmpty()}\". Give a crisp 2-4 sentence summary. $langHint"
        }

        val payload = JSONObject()
            .put(
                "contents",
                JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt))))
            )
            .put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
            .toString()

        fun buildReq(targetModel: String): Request = Request.Builder()
            .url(endpoint(targetModel))
            .addHeader("x-goog-api-key", key)
            .post(payload.toRequestBody(jsonMedia))
            .build()

        val initialModel = resolveDirectModel(modelId)
        try {
            client.newCall(buildReq(initialModel)).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val json = JSONObject(raw)
                    return@withContext SearchResponse(
                        ok = true,
                        summary = extractReplyText(json),
                        sources = extractGroundingSources(json)
                    )
                }
                if (resp.code == 404) {
                    val discovered = discoverGenerateContentModels(key)
                        .filterNot { it.equals(initialModel, ignoreCase = true) }
                    for (candidate in discovered.take(2)) {
                        val fallback = runCatching {
                            client.newCall(buildReq(candidate)).execute().use { r2 ->
                                if (!r2.isSuccessful) return@use null
                                val json2 = JSONObject(r2.body?.string().orEmpty())
                                SearchResponse(
                                    ok = true,
                                    summary = extractReplyText(json2),
                                    sources = extractGroundingSources(json2)
                                )
                            }
                        }.getOrNull()
                        if (fallback != null) return@withContext fallback
                    }
                }
                SearchResponse(ok = false, error = friendlyError(resp.code, raw))
            }
        } catch (e: Exception) {
            SearchResponse(ok = false, error = "Search error: ${e.message}")
        }
    }

    private fun extractReplyText(json: JSONObject): String {
        val parts = json.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val t = part.optString("text")
            if (t.isNotBlank()) {
                if (sb.isNotEmpty()) sb.append("\n")
                sb.append(t.trim())
            }
        }
        return sb.toString()
    }

    private fun extractFunctionCalls(json: JSONObject): List<ToolCall> {
        val parts = json.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?: return emptyList()
        val out = mutableListOf<ToolCall>()
        for (i in 0 until parts.length()) {
            val fc = parts.optJSONObject(i)?.optJSONObject("functionCall") ?: continue
            val name = fc.optString("name")
            if (name.isBlank()) continue
            val argsJson = fc.optJSONObject("args") ?: JSONObject()
            val map = mutableMapOf<String, Any?>()
            val keys = argsJson.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = argsJson.opt(k)
            }
            out.add(ToolCall(id = "fc_${System.currentTimeMillis()}_$i", name = name, args = map))
        }
        return out
    }

    private fun extractGroundingSources(json: JSONObject): List<GroundedSource> {
        val chunks = json.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("groundingMetadata")
            ?.optJSONArray("groundingChunks")
            ?: return emptyList()
        val out = mutableListOf<GroundedSource>()
        for (i in 0 until chunks.length()) {
            val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
            val url = web.optString("uri")
            if (url.startsWith("https://")) {
                out.add(GroundedSource(title = web.optString("title").ifBlank { url }, url = url))
            }
        }
        return out
    }
}
