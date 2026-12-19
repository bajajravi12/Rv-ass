package com.rvassistant.android.data

import com.rvassistant.android.model.BackendTestResult
import com.rvassistant.android.model.ConversationEntry
import com.rvassistant.android.model.GroundedSource
import com.rvassistant.android.model.ToolCall
import com.rvassistant.android.security.RvSecurityPolicy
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

data class TurnResponse(
    val ok: Boolean,
    val reply: String = "",
    val toolCalls: List<ToolCall> = emptyList(),
    val error: String? = null,
    val resolvedModel: String? = null
)

data class SearchResponse(
    val ok: Boolean,
    val summary: String = "",
    val sources: List<GroundedSource> = emptyList(),
    val error: String? = null
)

/**
 * Calls the RV Assistant server proxy (/api/assistant/ endpoints).
 * No Gemini API key is ever bundled inside the Android APK.
 */
class GeminiBackendClient {

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun nowStamp(): String =
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())

    private fun normalizeBaseUrl(rawUrl: String): Result<String> {
        val cleaned = rawUrl.trim().trimEnd('/')
        val (ok, detail) = RvSecurityPolicy.validateHttpsUrl(cleaned, allowLoopbackForBackend = true)
        return if (ok) Result.success(detail) else Result.failure(IllegalArgumentException(detail))
    }

    suspend fun testConnection(baseUrl: String, modelId: String): BackendTestResult =
        withContext(Dispatchers.IO) {
            val validUrl = normalizeBaseUrl(baseUrl).getOrElse { err ->
                return@withContext BackendTestResult(
                    ok = false,
                    model = modelId,
                    message = err.message ?: "Invalid backend URL.",
                    timestamp = nowStamp()
                )
            }

            val start = System.currentTimeMillis()
            val payload = JSONObject().put("model", modelId).toString()
            val req = Request.Builder()
                .url("$validUrl/api/assistant/test")
                .post(payload.toRequestBody(jsonMedia))
                .build()

            try {
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val json = runCatching { JSONObject(raw) }.getOrNull()
                    val latency = json?.optLong("latencyMs")?.takeIf { it > 0L }
                        ?: (System.currentTimeMillis() - start)
                    val ok = resp.isSuccessful && (json?.optBoolean("ok") == true)
                    val fallbackMsg = when {
                        ok -> "Connected to RV backend."
                        resp.code == 404 -> "HTTP 404 — this URL does not serve /api/assistant/*. Use your published backend URL or local Termux proxy (http://127.0.0.1:8787)."
                        else -> "HTTP ${resp.code}"
                    }
                    BackendTestResult(
                        ok = ok,
                        model = json?.optString("model").orEmpty().ifBlank { modelId },
                        latencyMs = latency,
                        message = json?.optString("message").orEmpty().ifBlank { fallbackMsg },
                        timestamp = nowStamp()
                    )
                }
            } catch (e: Exception) {
                BackendTestResult(
                    ok = false,
                    model = modelId,
                    message = "Network error: ${e.message ?: "unable to reach backend"}",
                    timestamp = nowStamp()
                )
            }
        }

    suspend fun sendTurn(
        baseUrl: String,
        message: String,
        modelId: String,
        languageCode: String,
        screenContext: String,
        history: List<ConversationEntry>
    ): TurnResponse = withContext(Dispatchers.IO) {
        val validUrl = normalizeBaseUrl(baseUrl).getOrElse { err ->
            return@withContext TurnResponse(ok = false, error = err.message ?: "Invalid backend URL.")
        }

        val histArray = JSONArray()
        history.takeLast(8).forEach { entry ->
            histArray.put(
                JSONObject()
                    .put("role", if (entry.role == "assistant") "assistant" else "user")
                    .put("text", entry.text.take(400))
            )
        }

        val payload = JSONObject()
            .put("message", message.take(1500))
            .put("model", modelId)
            .put("language", languageCode)
            .put("screenContext", screenContext.take(1200))
            .put("history", histArray)
            .toString()

        val req = Request.Builder()
            .url("$validUrl/api/assistant/turn")
            .post(payload.toRequestBody(jsonMedia))
            .build()

        try {
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (!resp.isSuccessful || json == null) {
                    return@withContext TurnResponse(
                        ok = false,
                        error = json?.optString("error").orEmpty().ifBlank { "Backend returned HTTP ${resp.code}." }
                    )
                }

                val calls = mutableListOf<ToolCall>()
                val rawCalls = json.optJSONArray("toolCalls")
                if (rawCalls != null) {
                    for (i in 0 until rawCalls.length()) {
                        val c = rawCalls.optJSONObject(i) ?: continue
                        val argsObj = c.optJSONObject("args") ?: JSONObject()
                        val map = mutableMapOf<String, Any?>()
                        val keys = argsObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            map[k] = argsObj.opt(k)
                        }
                        calls.add(
                            ToolCall(
                                id = c.optString("id").ifBlank { "call_${System.currentTimeMillis()}_$i" },
                                name = c.optString("name"),
                                args = map
                            )
                        )
                    }
                }

                TurnResponse(
                    ok = true,
                    reply = json.optString("reply").trim(),
                    toolCalls = calls
                )
            }
        } catch (e: Exception) {
            TurnResponse(
                ok = false,
                error = "Could not reach RV backend: ${e.message ?: "check internet or backend URL"}"
            )
        }
    }

    suspend fun searchOrSummarize(
        baseUrl: String,
        modelId: String,
        languageCode: String,
        query: String? = null,
        url: String? = null
    ): SearchResponse = withContext(Dispatchers.IO) {
        val validUrl = normalizeBaseUrl(baseUrl).getOrElse { err ->
            return@withContext SearchResponse(ok = false, error = err.message)
        }

        val payload = JSONObject()
            .put("model", modelId)
            .put("language", languageCode)
            .apply {
                if (!query.isNullOrBlank()) put("query", query.trim())
                if (!url.isNullOrBlank()) put("url", url.trim())
            }
            .toString()

        val req = Request.Builder()
            .url("$validUrl/api/assistant/search")
            .post(payload.toRequestBody(jsonMedia))
            .build()

        try {
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (!resp.isSuccessful || json == null) {
                    return@withContext SearchResponse(
                        ok = false,
                        error = json?.optString("error").orEmpty().ifBlank { "Search failed (HTTP ${resp.code})." }
                    )
                }

                val sources = mutableListOf<GroundedSource>()
                val arr = json.optJSONArray("sources")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val s = arr.optJSONObject(i) ?: continue
                        val sUrl = s.optString("url")
                        if (sUrl.startsWith("https://")) {
                            sources.add(
                                GroundedSource(
                                    title = s.optString("title").ifBlank { sUrl },
                                    url = sUrl
                                )
                            )
                        }
                    }
                }

                SearchResponse(
                    ok = true,
                    summary = json.optString("summary").trim(),
                    sources = sources
                )
            }
        } catch (e: Exception) {
            SearchResponse(ok = false, error = "Search request error: ${e.message}")
        }
    }
}
