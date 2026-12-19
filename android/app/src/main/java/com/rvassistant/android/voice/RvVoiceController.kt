package com.rvassistant.android.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Native Android SpeechRecognizer + TextToSpeech controller supporting
 * Hindi (hi-IN), English (en-IN / en-US), and Hinglish commands.
 */
class RvVoiceController(
    private val context: Context,
    private val onTranscript: (String) -> Unit,
    private val onPartial: (String) -> Unit,
    private val onRmsLevel: (Float) -> Unit,
    private val onListeningChanged: (Boolean) -> Unit,
    private val onSpeakingChanged: (Boolean) -> Unit,
    private val onSpeechFinished: () -> Unit,
    private val onError: (String) -> Unit
) : TextToSpeech.OnInitListener {

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var currentLocaleTag = "en-IN"
    private var speechRate = 1.0f

    init {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        }
        tts = TextToSpeech(context, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            tts?.language = Locale.forLanguageTag(currentLocaleTag)
            tts?.setSpeechRate(speechRate)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    onSpeakingChanged(true)
                }

                override fun onDone(utteranceId: String?) {
                    onSpeakingChanged(false)
                    onSpeechFinished()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    onSpeakingChanged(false)
                }
            })
        }
    }

    fun configure(localeTag: String, rate: Float) {
        currentLocaleTag = localeTag
        speechRate = rate.coerceIn(0.7f, 1.5f)
        if (ttsReady) {
            tts?.language = Locale.forLanguageTag(currentLocaleTag)
            tts?.setSpeechRate(speechRate)
        }
    }

    fun startListening() {
        val sr = recognizer
        if (sr == null) {
            onError("Android SpeechRecognizer is unavailable on this device (install Google app / speech services).")
            return
        }

        stopSpeaking()
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = onListeningChanged(true)
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                onRmsLevel(normalized)
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                onListeningChanged(false)
                onRmsLevel(0f)
                if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_CLIENT) {
                    onError(describeSpeechError(error))
                }
            }
            override fun onResults(results: Bundle?) {
                onListeningChanged(false)
                onRmsLevel(0f)
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                if (!text.isNullOrEmpty()) onTranscript(text)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                if (!text.isNullOrEmpty()) onPartial(text)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentLocaleTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
        }

        runCatching { sr.startListening(intent) }.onFailure { err ->
            onListeningChanged(false)
            onError("Could not start microphone: ${err.message}")
        }
    }

    fun stopListening() {
        runCatching { recognizer?.stopListening() }
        onListeningChanged(false)
        onRmsLevel(0f)
    }

    fun speak(text: String) {
        if (!ttsReady) return
        val cleaned = text.replace(Regex("https?://\\S+"), "").trim()
        if (cleaned.isEmpty()) return
        tts?.speak(cleaned, TextToSpeech.QUEUE_FLUSH, null, "rv_${System.currentTimeMillis()}")
    }

    fun stopSpeaking() {
        runCatching { tts?.stop() }
        onSpeakingChanged(false)
    }

    fun emergencyStop() {
        runCatching { recognizer?.cancel() }
        runCatching { tts?.stop() }
        onListeningChanged(false)
        onSpeakingChanged(false)
        onRmsLevel(0f)
    }

    fun release() {
        runCatching { recognizer?.destroy() }
        runCatching { tts?.shutdown() }
        recognizer = null
        tts = null
    }

    private fun describeSpeechError(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "Microphone audio error."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition needs network connectivity."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy — try again."
        else -> "Speech recognition failed (code $code)."
    }
}
