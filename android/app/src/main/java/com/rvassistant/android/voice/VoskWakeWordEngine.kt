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
 * Silent, always-on offline wake-word AND offline command-recognition engine powered by Vosk
 * (AudioRecord 16kHz PCM). Never triggers SpeechRecognizer chimes and sends zero idle audio
 * over the network.
 *
 * Acoustic honesty note: vosk-model-small-en-in-0.4 is an Indian-English vocabulary model.
 * The custom phrase "Only Rv" is matched via phonetic grammar variants ("only rv", "only r v",
 * "only are we", "only our we", "only arvi"). For production-grade custom hotword accuracy,
 * replace this with a dedicated custom KWS model (Sherpa-ONNX / openWakeWord) — see android/README.md.
 */
class VoskWakeWordEngine private constructor(
    private val model: Model,
    private val wakeRecognizer: Recognizer
) : OfflineWakeWordEngine {

    override val name: String = "Vosk Offline (en-IN · Only Rv)"

    @Volatile
    private var lastTriggerMs: Long = 0L

    @Volatile
    private var suppressUntilMs: Long = 0L

    @Volatile
    var sensitivity: Float = 0.7f

    @Volatile
    var onDebugHearing: ((rmsPercent: Int, heardText: String) -> Unit)? = null

    private var lastDebugEmitMs: Long = 0L
    private val cooldownMs = 2400L

    private val strictWakeMatches = setOf(
        "only rv",
        "only r v",
        "only arvi"
    )

    private val relaxedWakeMatches = setOf(
        "only are we",
        "only our we",
        "only r b",
        "only rbi"
    )

    fun suppressFor(durationMs: Long) {
        val target = System.currentTimeMillis() + durationMs.coerceAtLeast(0L)
        if (target > suppressUntilMs) {
            suppressUntilMs = target
        }
        resetState()
    }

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

        if (now < suppressUntilMs || now - lastTriggerMs < cooldownMs) {
            return false
        }

        // Minimum ambient energy gate tuned by sensitivity (higher sensitivity = lower floor)
        val minRmsFloor = ((1.0f - sensitivity.coerceIn(0.4f, 0.95f)) * 18f).toInt().coerceIn(1, 12)
        if (rmsPct < minRmsFloor) {
            if (now - lastDebugEmitMs >= 1200L) {
                lastDebugEmitMs = now
                onDebugHearing?.invoke(rmsPct, "")
            }
            return false
        }

        val detectedText = try {
            val isFinal = wakeRecognizer.acceptWaveForm(pcm16, readCount)
            val json = if (isFinal) wakeRecognizer.result else wakeRecognizer.partialResult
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

        val activePhrases = if (sensitivity >= 0.65f) {
            strictWakeMatches + relaxedWakeMatches
        } else {
            strictWakeMatches
        }

        val matched = activePhrases.any { phrase ->
            cleanHeard == phrase ||
                cleanHeard.startsWith("$phrase ") ||
                cleanHeard.endsWith(" $phrase") ||
                cleanHeard.contains(" $phrase ")
        }
        if (matched) {
            lastTriggerMs = now
            runCatching { wakeRecognizer.reset() }
            return true
        }
        return false
    }

    /**
     * Creates a separate open-vocabulary Recognizer sharing the already-loaded local Model
     * for 100% offline command capture (zero network, zero Google cloud SpeechRecognizer).
     */
    fun createOfflineCommandRecognizer(): Recognizer? = runCatching {
        Recognizer(model, SAMPLE_RATE)
    }.getOrNull()

    fun resetState() {
        runCatching { wakeRecognizer.reset() }
    }

    override fun release() {
        runCatching { wakeRecognizer.close() }
        runCatching { model.close() }
    }

    companion object {
        private const val ASSET_MODEL_DIR = "vosk-model-en-in"
        private const val LOCAL_MODEL_DIR = "vosk-model-en-in"
        private const val MODEL_ZIP_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-en-in-0.4.zip"
        private const val SAMPLE_RATE = 16000.0f

        // Strict phonetic grammar strictly for "Only Rv" inside Vosk en-IN vocabulary
        private val GRAMMAR_PHRASES = listOf(
            "only rv",
            "only r v",
            "only are we",
            "only our we",
            "only r b",
            "only rbi",
            "only arvi",
            "[unk]"
        )

        fun inspectModelStatus(context: Context): String {
            val targetDir = File(context.filesDir, LOCAL_MODEL_DIR)
            return when {
                isModelValid(targetDir) -> "Ready (en-IN unpacked on device)"
                hasBundledAssetModel(context) -> "Bundled in APK (unpacks on start)"
                else -> "Not downloaded (~36 MB one-time)"
            }
        }

        fun ensureModelReady(
            context: Context,
            forceRedownload: Boolean = false,
            onProgress: (String) -> Unit
        ): Result<File> {
            return runCatching {
                val targetDir = File(context.filesDir, LOCAL_MODEL_DIR)
                if (forceRedownload && targetDir.exists()) {
                    targetDir.deleteRecursively()
                }
                if (!isModelValid(targetDir)) {
                    if (!forceRedownload && hasBundledAssetModel(context)) {
                        onProgress("Unpacking offline model (en-IN)...")
                        copyAssetFolderRecursively(context, ASSET_MODEL_DIR, targetDir)
                    } else {
                        onProgress("Downloading offline model (~36 MB, one time)...")
                        downloadAndUnzipModel(context, targetDir)
                    }
                }
                if (!isModelValid(targetDir)) {
                    throw IllegalStateException("Offline model files are incomplete.")
                }
                onProgress("Ready (en-IN unpacked on device)")
                targetDir
            }
        }

        fun loadOrCreate(
            context: Context,
            onProgress: (String) -> Unit
        ): Result<VoskWakeWordEngine> {
            return runCatching {
                val targetDir = ensureModelReady(context, forceRedownload = false, onProgress = onProgress)
                    .getOrThrow()

                onProgress("Starting offline wake engine (Only Rv)...")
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
