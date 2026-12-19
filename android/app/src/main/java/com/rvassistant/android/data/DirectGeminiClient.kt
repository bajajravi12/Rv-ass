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

    private fun resolveDirectModel(modelId: String): String =
        when (modelId) {
            "gemini-2.5-flash", "gemini-2.5-flash-lite" -> modelId
            else -> "gemini-2.5-flash"
        }

    private fun endpoint(modelId: String): String =
        "https://generativelanguage.googleapis.com/v1beta/models/${resolveDirectModel(modelId)}:generateContent"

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
                    "Prepare a WhatsApp message draft. Always asks user confirmation before opening WhatsApp.",
                    JSONObject()
                        .put("recipient", JSONObject().put("type", "STRING"))
                        .put("message", JSONObject().put("type", "STRING")),
                    listOf("recipient", "message")
                )
            )
    }

    private fun buildSystemPrompt(languageCode: String, screenContext: String): String {
        val langGuide = when (languageCode) {
            "hi-IN" -> "Respond naturally in concise Hindi (Devanagari script)."
            "en-US", "en-IN" -> "Respond naturally in concise English."
            else -> "Respond naturally in friendly Hinglish (Hindi written in Roman script mixed with English), matching the user's style."
        }
        return listOf(
            "You are RV Assistant, a real native Android voice assistant powered by Google Gemini.",
            langGuide,
            "Keep spoken replies short (1-3 sentences).",
            "Call the matching tool immediately when asked to open apps, search Google/YouTube, read screen, tap buttons, type text, scroll, go back/home, check foreground app, lock screen, open mobile data/Wi-Fi/quick settings panels, or prepare a WhatsApp draft.",
            "Be honest: Android blocks third-party apps from unlocking PIN/fingerprint lockscreens or silently toggling mobile data/Wi-Fi without opening the system panel.",
            "Never claim to read passwords/OTPs, bypass security, or send messages without user confirmation.",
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
            404 -> "Selected model not available for this API key (HTTP 404). Try gemini-2.5-flash."
            429 -> "Gemini API quota/rate limit reached (HTTP 429). Wait briefly and try again."
            else -> if (apiMsg.isNotBlank()) "HTTP $code: ${apiMsg.take(160)}" else "Gemini API returned HTTP $code."
        }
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

            val req = Request.Builder()
                .url(endpoint(resolved))
                .addHeader("x-goog-api-key", key)
                .post(body.toRequestBody(jsonMedia))
                .build()

            try {
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val latency = System.currentTimeMillis() - start
                    if (!resp.isSuccessful) {
                        return@withContext BackendTestResult(
                            ok = false,
                            model = resolved,
                            latencyMs = latency,
                            message = friendlyError(resp.code, raw),
                            timestamp = nowStamp()
                        )
                    }
                    val text = extractReplyText(JSONObject(raw)).ifBlank { "RV Assistant connected." }
                    BackendTestResult(
                        ok = true,
                        model = resolved,
                        latencyMs = latency,
                        message = text,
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

        val req = Request.Builder()
            .url(endpoint(modelId))
            .addHeader("x-goog-api-key", key)
            .post(payload.toRequestBody(jsonMedia))
            .build()

        try {
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext TurnResponse(ok = false, error = friendlyError(resp.code, raw))
                }
                val json = JSONObject(raw)
                val replyText = extractReplyText(json)
                val calls = extractFunctionCalls(json)
                TurnResponse(ok = true, reply = replyText, toolCalls = calls)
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

        val req = Request.Builder()
            .url(endpoint(modelId))
            .addHeader("x-goog-api-key", key)
            .post(payload.toRequestBody(jsonMedia))
            .build()

        try {
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext SearchResponse(ok = false, error = friendlyError(resp.code, raw))
                }
                val json = JSONObject(raw)
                SearchResponse(
                    ok = true,
                    summary = extractReplyText(json),
                    sources = extractGroundingSources(json)
                )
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
