package com.rvassistant.android.voice

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlin.math.sqrt

/**
 * Silent, always-on offline wake-word engine powered by Vosk (AudioRecord 16kHz PCM).
 * Never triggers SpeechRecognizer chimes and sends zero idle microphone audio over the network.
 */
class VoskWakeWordEngine private constructor(
    private val model: Model,
    private val recognizer: Recognizer
) : OfflineWakeWordEngine {

    override val name: String = "Vosk Offline (en-IN)"

    @Volatile
    private var lastTriggerMs: Long = 0L

    @Volatile
    var onDebugHearing: ((rmsPercent: Int, heardText: String) -> Unit)? = null

    private var lastDebugEmitMs: Long = 0L
    private val cooldownMs = 2200L

    private val wakeMatches = setOf(
        "hello are we",
        "hey are we",
        "hi are we",
        "ok are we",
        "okay are we",
        "hello our we",
        "hey our we",
        "hello r v",
        "hey r v",
        "hi r v",
        "ok r v",
        "okay r v",
        "hello r b",
        "hey r b",
        "hello rv",
        "hey rv",
        "hi rv",
        "ok rv",
        "okay rv",
        "rv assistant",
        "arvi",
        "rv"
    )

    private fun computeRmsPercent(pcm16: ShortArray, count: Int): Int {
        if (count <= 0) return 0
        var sumSq = 0.0
        for (i in 0 until count) {
            val s = pcm16[i].toDouble() / 32768.0
            sumSq += s * s
        }
        val rms = sqrt(sumSq / count)
        return (rms * 420.0).toInt().coerceIn(0, 100)
    }

    override fun processFrame(pcm16: ShortArray, readCount: Int): Boolean {
        val now = System.currentTimeMillis()
        val rmsPct = computeRmsPercent(pcm16, readCount)

        if (now - lastTriggerMs < cooldownMs) {
            return false
        }

        val detectedText = try {
            val isFinal = recognizer.acceptWaveForm(pcm16, readCount)
            val json = if (isFinal) recognizer.result else recognizer.partialResult
            val key = if (isFinal) "text" else "partial"
            JSONObject(json).optString(key).trim().lowercase()
        } catch (_: Exception) {
            ""
        }

        val cleanHeard = if (detectedText == "[unk]") "" else detectedText
        if (now - lastDebugEmitMs >= 900L) {
            lastDebugEmitMs = now
            onDebugHearing?.invoke(rmsPct, cleanHeard)
        }

        if (cleanHeard.isEmpty()) return false

        val matched = wakeMatches.any { phrase ->
            cleanHeard == phrase ||
                cleanHeard.startsWith("$phrase ") ||
                cleanHeard.endsWith(" $phrase") ||
                cleanHeard.contains(" $phrase ")
        }
        if (matched) {
            lastTriggerMs = now
            runCatching { recognizer.reset() }
            return true
        }
        return false
    }

    fun resetState() {
        runCatching { recognizer.reset() }
    }

    override fun release() {
        runCatching { recognizer.close() }
        runCatching { model.close() }
    }

    companion object {
        private const val ASSET_MODEL_DIR = "vosk-model-en-in"
        private const val LOCAL_MODEL_DIR = "vosk-model-en-in"
        private const val MODEL_ZIP_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-en-in-0.4.zip"
        private const val SAMPLE_RATE = 16000.0f

        // Phonetic dictionary phrases safe for Vosk en-IN vocabulary
        private val GRAMMAR_PHRASES = listOf(
            "hello are we",
            "hey are we",
            "hi are we",
            "ok are we",
            "okay are we",
            "hello our we",
            "hey our we",
            "hello r v",
            "hey r v",
            "hi r v",
            "ok r v",
            "okay r v",
            "hello r b",
            "hey r b",
            "hello rv",
            "hey rv",
            "hi rv",
            "ok rv",
            "okay rv",
            "rv assistant",
            "arvi",
            "rv",
            "[unk]"
        )

        fun loadOrCreate(
            context: Context,
            onProgress: (String) -> Unit
        ): Result<VoskWakeWordEngine> {
            return runCatching {
                val targetDir = File(context.filesDir, LOCAL_MODEL_DIR)
                if (!isModelValid(targetDir)) {
                    if (hasBundledAssetModel(context)) {
                        onProgress("Unpacking offline wake model...")
                        copyAssetFolderRecursively(context, ASSET_MODEL_DIR, targetDir)
                    } else {
                        onProgress("Downloading offline wake model (~36 MB, one time)...")
                        downloadAndUnzipModel(context, targetDir)
                    }
                }
                if (!isModelValid(targetDir)) {
                    throw IllegalStateException("Offline wake model files are incomplete.")
                }

                onProgress("Starting silent offline wake engine...")
                val model = Model(targetDir.absolutePath)
                val grammar = JSONArray(GRAMMAR_PHRASES).toString()
                val recognizer = runCatching {
                    Recognizer(model, SAMPLE_RATE, grammar)
                }.getOrElse {
                    // Fallback to open vocabulary if device/model rejects constrained grammar
                    Recognizer(model, SAMPLE_RATE)
                }
                VoskWakeWordEngine(model, recognizer)
            }
        }

        private fun isModelValid(dir: File): Boolean =
            dir.isDirectory && File(dir, "conf/model.conf").isFile

        private fun hasBundledAssetModel(context: Context): Boolean =
            runCatching {
                val items = context.assets.list("$ASSET_MODEL_DIR/conf").orEmpty()
                items.contains("model.conf")
            }.getOrDefault(false)

        private fun copyAssetFolderRecursively(
            context: Context,
            assetPath: String,
            destDir: File
        ) {
            val entries = context.assets.list(assetPath).orEmpty()
            if (entries.isEmpty()) {
                destDir.parentFile?.mkdirs()
                context.assets.open(assetPath).use { input ->
                    FileOutputStream(destDir).use { output ->
                        input.copyTo(output)
                    }
                }
            } else {
                destDir.mkdirs()
                for (name in entries) {
                    copyAssetFolderRecursively(
                        context,
                        "$assetPath/$name",
                        File(destDir, name)
                    )
                }
            }
        }

        private fun downloadAndUnzipModel(context: Context, targetDir: File) {
            val http = OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder().url(MODEL_ZIP_URL).build()
            val tmpZip = File(context.cacheDir, "vosk-en-in-tmp.zip")
            val tmpExtract = File(context.cacheDir, "vosk-en-in-extract")

            try {
                if (tmpExtract.exists()) tmpExtract.deleteRecursively()
                tmpExtract.mkdirs()

                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Download failed (HTTP ${resp.code})")
                    }
                    val body = resp.body ?: throw IllegalStateException("Empty model response.")
                    body.byteStream().use { input ->
                        FileOutputStream(tmpZip).use { output -> input.copyTo(output) }
                    }
                }

                val rootCanonical = tmpExtract.canonicalPath + File.separator
                ZipInputStream(BufferedInputStream(tmpZip.inputStream())).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val outFile = File(tmpExtract, entry.name)
                        if (!outFile.canonicalPath.startsWith(rootCanonical)) {
                            throw SecurityException("Blocked unsafe zip entry path.")
                        }
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }

                val unpackedRoot = tmpExtract.listFiles()?.firstOrNull { isModelValid(it) }
                    ?: if (isModelValid(tmpExtract)) tmpExtract else null
                if (unpackedRoot == null) {
                    throw IllegalStateException("Downloaded archive missing conf/model.conf")
                }

                if (targetDir.exists()) targetDir.deleteRecursively()
                if (!unpackedRoot.renameTo(targetDir)) {
                    unpackedRoot.copyRecursively(targetDir, overwrite = true)
                }
            } finally {
                runCatching { tmpZip.delete() }
                runCatching { tmpExtract.deleteRecursively() }
            }
        }
    }
}
