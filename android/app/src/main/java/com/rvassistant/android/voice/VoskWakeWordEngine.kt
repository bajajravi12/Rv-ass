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
 * The custom phrase "Vini" is matched via phonetic grammar variants ("vini", "vinny",
 * "vinnie", "veeni", "wini", "winnie", "binny", "we knee"). Because vosk-model-small-en-in-0.4
 * is a general model, noisy rooms may still cause occasional false wakes — tune sensitivity in
 * Settings or replace with a custom KWS model (Sherpa-ONNX / openWakeWord) — see android/README.md.
 */
class VoskWakeWordEngine private constructor(
    private val model: Model,
    private var wakeRecognizer: Recognizer,
    private val cachedCommandRecognizer: Recognizer?,
    initialWakePhrase: String
) : OfflineWakeWordEngine {

    @Volatile
    var activeWakePhrase: String = normalizePhrase(initialWakePhrase).ifBlank { "vini" }
        private set

    @Volatile
    private var strictMatches: Set<String> = buildStrictVariants(activeWakePhrase)

    @Volatile
    private var relaxedMatches: Set<String> = buildRelaxedVariants(activeWakePhrase)

    override val name: String
        get() = "Vosk Offline (en-IN · $activeWakePhrase)"

    private val wakeRecLock = Any()
    private val cmdRecLock = Any()

    @Volatile
    private var lastTriggerMs: Long = 0L

    @Volatile
    private var suppressUntilMs: Long = 0L

    @Volatile
    private var pendingReset: Boolean = false

    @Volatile
    private var released: Boolean = false

    @Volatile
    var sensitivity: Float = 0.7f

    @Volatile
    var onDebugHearing: ((rmsPercent: Int, heardText: String) -> Unit)? = null

    private var lastDebugEmitMs: Long = 0L
    private val cooldownMs = 1400L

    // Stage 1: Low-power circular pre-roll buffer (12 x 20ms = 240ms lookback so "V-" of "Vini" is never clipped)
    private val preRollSlots = Array(PRE_ROLL_CHUNKS) { ShortArray(EXPECTED_CHUNK_SIZE) }
    private val preRollLengths = IntArray(PRE_ROLL_CHUNKS)
    private var preRollWriteIdx = 0
    private var preRollCount = 0
    private var vadActive = false
    private var vadHangRemaining = 0

    // Stage 2: Consecutive verification hits for softer phonetic variants (prevents TV/noise false wakes)
    private var softCandidateHits = 0
    private var lastSoftCandidateText = ""

    @Volatile
    var lastDetectedRemainder: String = ""
        private set

    fun suppressFor(durationMs: Long) {
        val target = System.currentTimeMillis() + durationMs.coerceAtLeast(0L)
        if (target > suppressUntilMs) {
            suppressUntilMs = target
        }
        // Defer JNI reset to the audio thread so main thread never blocks or collides with acceptWaveForm
        pendingReset = true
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

    private fun computeZeroCrossingRate(pcm16: ShortArray, count: Int): Float {
        if (count <= 1) return 0f
        var crossings = 0
        var prevSign = pcm16[0] >= 0
        for (i in 1 until count) {
            val sign = pcm16[i] >= 0
            if (sign != prevSign) {
                crossings++
                prevSign = sign
            }
        }
        return crossings.toFloat() / (count - 1).toFloat()
    }

    private fun pushPreRoll(pcm16: ShortArray, count: Int) {
        val copyLen = count.coerceAtMost(EXPECTED_CHUNK_SIZE)
        if (copyLen <= 0) return
        System.arraycopy(pcm16, 0, preRollSlots[preRollWriteIdx], 0, copyLen)
        preRollLengths[preRollWriteIdx] = copyLen
        preRollWriteIdx = (preRollWriteIdx + 1) % PRE_ROLL_CHUNKS
        if (preRollCount < PRE_ROLL_CHUNKS) preRollCount++
    }

    private fun flushPreRollIntoRecognizer() {
        if (preRollCount <= 0 || released) return
        val startIdx = (preRollWriteIdx - preRollCount + PRE_ROLL_CHUNKS) % PRE_ROLL_CHUNKS
        synchronized(wakeRecLock) {
            if (released) return
            for (offset in 0 until preRollCount) {
                val slot = (startIdx + offset) % PRE_ROLL_CHUNKS
                val len = preRollLengths[slot]
                if (len > 0) {
                    runCatching { wakeRecognizer.acceptWaveForm(preRollSlots[slot], len) }
                }
            }
        }
        preRollCount = 0
        preRollWriteIdx = 0
    }

    override fun processFrame(pcm16: ShortArray, readCount: Int): Boolean {
        if (released) return false
        if (pendingReset) {
            pendingReset = false
            resetState()
        }
        val now = System.currentTimeMillis()
        if (now < suppressUntilMs || now - lastTriggerMs < cooldownMs) {
            return false
        }

        // Stage 1: Low-power acoustic gate (RMS energy + human speech zero-crossing rate)
        val rmsPct = computeRmsPercent(pcm16, readCount)
        val zcr = computeZeroCrossingRate(pcm16, readCount)
        val minRmsFloor = ((1.0f - sensitivity.coerceIn(0.4f, 0.95f)) * 18f).toInt().coerceIn(1, 12)
        val hasVoice = isSpeechLikeFrame(rmsPct, zcr, minRmsFloor)

        if (!vadActive) {
            if (!hasVoice) {
                pushPreRoll(pcm16, readCount)
                return false
            }
            // Speech onset: flush circular 240ms pre-roll into Stage 2 recognizer
            vadActive = true
            vadHangRemaining = VAD_HANG_CHUNKS
            softCandidateHits = 0
            lastSoftCandidateText = ""
            flushPreRollIntoRecognizer()
        } else {
            if (hasVoice) {
                vadHangRemaining = VAD_HANG_CHUNKS
            } else {
                vadHangRemaining--
                if (vadHangRemaining <= 0) {
                    // Silent discard after hang-time expires
                    vadActive = false
                    softCandidateHits = 0
                    lastSoftCandidateText = ""
                    synchronized(wakeRecLock) {
                        if (!released) runCatching { wakeRecognizer.reset() }
                    }
                    pushPreRoll(pcm16, readCount)
                    return false
                }
            }
        }

        // Stage 2: Constrained phonetic decoding + confidence verification
        var isFinal = false
        val detectedText = synchronized(wakeRecLock) {
            if (released) return@synchronized ""
            try {
                isFinal = wakeRecognizer.acceptWaveForm(pcm16, readCount)
                val json = if (isFinal) wakeRecognizer.result else wakeRecognizer.partialResult
                val key = if (isFinal) "text" else "partial"
                JSONObject(json).optString(key).trim().lowercase()
            } catch (_: Exception) {
                ""
            }
        }

        val cleanHeard = if (detectedText == "[unk]") "" else detectedText
        if (cleanHeard.isNotEmpty() && now - lastDebugEmitMs >= 1500L) {
            lastDebugEmitMs = now
            onDebugHearing?.invoke(rmsPct, cleanHeard)
        }

        if (cleanHeard.isEmpty()) return false

        val stage2 = evaluateWakeCandidate(cleanHeard, sensitivity, strictMatches, relaxedMatches)
        when (stage2.tier) {
            WakeTier.NONE -> {
                softCandidateHits = 0
                lastSoftCandidateText = ""
                return false
            }
            WakeTier.SOFT -> {
                if (isFinal) {
                    lastTriggerMs = now
                    lastDetectedRemainder = stage2.remainder
                    resetState()
                    return true
                }
                if (cleanHeard == lastSoftCandidateText) {
                    softCandidateHits++
                } else {
                    lastSoftCandidateText = cleanHeard
                    softCandidateHits = 1
                }
                if (softCandidateHits >= 2) {
                    lastTriggerMs = now
                    lastDetectedRemainder = stage2.remainder
                    resetState()
                    return true
                }
                return false
            }
            WakeTier.STRONG -> {
                // Core "Vini" hit triggers immediately mid-utterance (~150ms) with zero wait for silence
                lastTriggerMs = now
                lastDetectedRemainder = stage2.remainder
                resetState()
                return true
            }
        }
    }

    /**
     * Thread-safe reusable offline command recognizer sharing the preloaded local Model.
     * Eliminates 200-500ms JNI allocation stutter on every wake turn.
     */
    fun <T> useOfflineCommandRecognizer(block: (Recognizer) -> T): T? {
        val rec = cachedCommandRecognizer ?: return null
        return synchronized(cmdRecLock) {
            if (released) return@synchronized null
            runCatching { rec.reset() }
            try {
                block(rec)
            } finally {
                runCatching { rec.reset() }
            }
        }
    }

    /**
     * Thread-safely rebuilds the constrained Vosk grammar Recognizer for a new custom wake phrase.
     */
    fun updateWakePhrase(newPhrase: String, context: Context): VocabCheck {
        val normalized = normalizePhrase(newPhrase).ifBlank { "vini" }
        val vocab = checkWakeWordVocabulary(context, normalized)
        synchronized(wakeRecLock) {
            if (released) return vocab
            if (normalized == activeWakePhrase) return vocab
            val newStrict = buildStrictVariants(normalized)
            val newRelaxed = buildRelaxedVariants(normalized)
            val grammarJson = buildGrammarJson(newStrict, newRelaxed)
            val newRecognizer = runCatching {
                Recognizer(model, SAMPLE_RATE, grammarJson)
            }.getOrElse {
                Recognizer(model, SAMPLE_RATE)
            }
            val oldRec = wakeRecognizer
            wakeRecognizer = newRecognizer
            activeWakePhrase = normalized
            strictMatches = newStrict
            relaxedMatches = newRelaxed
            runCatching { oldRec.close() }
        }
        resetState()
        return vocab
    }

    fun resetState() {
        vadActive = false
        vadHangRemaining = 0
        preRollCount = 0
        preRollWriteIdx = 0
        softCandidateHits = 0
        lastSoftCandidateText = ""
        synchronized(wakeRecLock) {
            if (!released) runCatching { wakeRecognizer.reset() }
        }
    }

    override fun release() {
        released = true
        synchronized(wakeRecLock) {
            runCatching { wakeRecognizer.close() }
        }
        synchronized(cmdRecLock) {
            runCatching { cachedCommandRecognizer?.close() }
        }
        runCatching { model.close() }
    }

    enum class WakeTier { NONE, SOFT, STRONG }

    data class WakeEvaluation(val tier: WakeTier, val remainder: String = "")

    companion object {
        private const val ASSET_MODEL_DIR = "vosk-model-en-in"
        private const val LOCAL_MODEL_DIR = "vosk-model-en-in"
        private const val MODEL_ZIP_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-en-in-0.4.zip"
        private const val SAMPLE_RATE = 16000.0f
        internal const val EXPECTED_CHUNK_SIZE = 320 // 20ms low-latency frame @ 16kHz
        internal const val PRE_ROLL_CHUNKS = 12      // 240ms circular buffer
        internal const val VAD_HANG_CHUNKS = 14      // 280ms hang time after speech ends

        private val DEFAULT_VINI_STRICT = setOf(
            "vini", "vinny", "vinnie", "veeni", "wini", "winnie"
        )

        private val DEFAULT_VINI_RELAXED = setOf(
            "veeny", "veni", "bini", "binny", "we knee"
        )

        internal fun normalizePhrase(raw: String): String =
            raw.trim().lowercase().replace(Regex("[^a-z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()

        internal fun buildStrictVariants(rawPhrase: String): Set<String> {
            val norm = normalizePhrase(rawPhrase).ifBlank { "vini" }
            return if (norm in DEFAULT_VINI_STRICT) DEFAULT_VINI_STRICT else setOf(norm)
        }

        internal fun buildRelaxedVariants(rawPhrase: String): Set<String> {
            val norm = normalizePhrase(rawPhrase).ifBlank { "vini" }
            return if (norm in DEFAULT_VINI_STRICT) {
                DEFAULT_VINI_RELAXED
            } else {
                emptySet()
            }
        }

        private fun buildGrammarJson(strict: Set<String>, relaxed: Set<String>): String {
            val list = linkedSetOf<String>()
            list.addAll(strict)
            list.addAll(relaxed)
            list.add("[unk]")
            return JSONArray(list.toList()).toString()
        }

        internal fun isSpeechLikeFrame(rmsPct: Int, zcr: Float, minRmsFloor: Int): Boolean {
            if (rmsPct < minRmsFloor) return false
            return if (rmsPct >= minRmsFloor + 8) {
                zcr in 0.005f..0.68f
            } else {
                zcr in 0.015f..0.48f
            }
        }

        internal fun evaluateWakeCandidate(
            cleanHeard: String,
            sensitivity: Float,
            strict: Set<String> = DEFAULT_VINI_STRICT,
            relaxed: Set<String> = DEFAULT_VINI_RELAXED
        ): WakeEvaluation {
            if (cleanHeard.isBlank()) return WakeEvaluation(WakeTier.NONE)
            val norm = cleanHeard.trim().lowercase()

            for (phrase in strict) {
                val remainder = matchWordBoundaryRemainder(norm, phrase)
                if (remainder != null) {
                    return WakeEvaluation(WakeTier.STRONG, remainder)
                }
            }
            if (sensitivity >= 0.6f && relaxed.isNotEmpty()) {
                for (phrase in relaxed) {
                    val remainder = matchWordBoundaryRemainder(norm, phrase)
                    if (remainder != null) {
                        return WakeEvaluation(WakeTier.SOFT, remainder)
                    }
                }
            }
            return WakeEvaluation(WakeTier.NONE)
        }

        internal fun evaluateWakeCandidate(cleanHeard: String, sensitivity: Float, wakePhrase: String): WakeEvaluation =
            evaluateWakeCandidate(
                cleanHeard = cleanHeard,
                sensitivity = sensitivity,
                strict = buildStrictVariants(wakePhrase),
                relaxed = buildRelaxedVariants(wakePhrase)
            )

        private fun matchWordBoundaryRemainder(text: String, phrase: String): String? {
            if (text == phrase) return ""
            if (text.startsWith("$phrase ")) return text.removePrefix("$phrase ").trim()
            val idx = text.indexOf(" $phrase ")
            if (idx >= 0) return text.substring(idx + phrase.length + 2).trim()
            if (text.endsWith(" $phrase")) return ""
            return null
        }

        internal fun matchesWakePhrase(cleanHeard: String, sensitivity: Float): Boolean =
            evaluateWakeCandidate(cleanHeard, sensitivity).tier != WakeTier.NONE

        enum class VocabStatus { READY, MISSING_WORDS, MODEL_NOT_READY }

        data class VocabCheck(val status: VocabStatus, val missingWords: List<String> = emptyList())

        fun checkWakeWordVocabulary(context: Context, rawPhrase: String): VocabCheck {
            val targetDir = File(context.filesDir, LOCAL_MODEL_DIR)
            if (!isModelValid(targetDir)) return VocabCheck(VocabStatus.MODEL_NOT_READY)
            val norm = normalizePhrase(rawPhrase)
            if (norm.isBlank()) return VocabCheck(VocabStatus.MISSING_WORDS, listOf(rawPhrase))
            if (norm in DEFAULT_VINI_STRICT) return VocabCheck(VocabStatus.READY)

            val wordsFile = listOf(
                File(targetDir, "graph/words.txt"),
                File(targetDir, "words.txt")
            ).firstOrNull { it.isFile } ?: return VocabCheck(VocabStatus.READY)

            val wanted = norm.split(" ").filter { it.isNotBlank() }.toSet()
            val found = mutableSetOf<String>()
            runCatching {
                wordsFile.useLines { seq ->
                    for (line in seq) {
                        val token = line.substringBefore(' ').trim().lowercase()
                        if (token in wanted) {
                            found.add(token)
                            if (found.size == wanted.size) break
                        }
                    }
                }
            }
            val missing = wanted.filter { it !in found }
            return if (missing.isEmpty()) {
                VocabCheck(VocabStatus.READY)
            } else {
                VocabCheck(VocabStatus.MISSING_WORDS, missing)
            }
        }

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
            wakePhrase: String = "Vini",
            onProgress: (String) -> Unit
        ): Result<VoskWakeWordEngine> {
            return runCatching {
                val targetDir = ensureModelReady(context, forceRedownload = false, onProgress = onProgress)
                    .getOrThrow()

                val normPhrase = normalizePhrase(wakePhrase).ifBlank { "vini" }
                onProgress("Starting offline wake engine ($wakePhrase)...")
                val model = Model(targetDir.absolutePath)
                val grammar = buildGrammarJson(buildStrictVariants(normPhrase), buildRelaxedVariants(normPhrase))
                val recognizer = runCatching {
                    Recognizer(model, SAMPLE_RATE, grammar)
                }.getOrElse {
                    // Fallback to open vocabulary if device/model rejects constrained grammar
                    Recognizer(model, SAMPLE_RATE)
                }
                val cmdRecognizer = runCatching {
                    Recognizer(model, SAMPLE_RATE)
                }.getOrNull()
                VoskWakeWordEngine(model, recognizer, cmdRecognizer, normPhrase)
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
