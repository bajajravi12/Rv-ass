package com.rvassistant.android.voice

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Contract for plugging in an offline keyword-spotting engine (e.g., Sherpa-ONNX KWS
 * or openWakeWord TFLite). Idle microphone audio is never sent to Gemini.
 */
interface OfflineWakeWordEngine {
    val name: String
    fun processFrame(pcm16: ShortArray, readCount: Int): Boolean
    fun release()
}

/**
 * Transparent Foreground Microphone Service for "Hello RV" wake-word standby.
 * IMPORTANT: No offline keyword model binary is bundled in this repo yet.
 * When started without a registered OfflineWakeWordEngine, the service explicitly
 * reports MODEL_MISSING instead of falsely claiming hands-free detection works.
 */
class RvWakeWordService : Service() {

    companion object {
        const val CHANNEL_ID = "rv_wake_word_channel"
        const val NOTIFICATION_ID = 4101
        const val ACTION_STOP = "com.rvassistant.android.ACTION_STOP_WAKE_WORD"
        const val ACTION_WAKE_TRIGGERED = "com.rvassistant.android.WAKE_TRIGGERED"
        private const val SAMPLE_RATE = 16000
        private const val FRAME_SIZE = 1280 // 80ms frame @ 16kHz

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _engineStatus = MutableStateFlow("Offline KWS model not bundled")
        val engineStatus: StateFlow<String> = _engineStatus.asStateFlow()

        @Volatile
        var registeredEngine: OfflineWakeWordEngine? = null
    }

    private val running = AtomicBoolean(false)
    private var worker: Thread? = null
    private var recorder: AudioRecord? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopServiceAndCleanup()
            return START_NOT_STICKY
        }

        ensureChannel()
        val engine = registeredEngine
        val statusText = if (engine != null) {
            "Offline engine active: ${engine.name}"
        } else {
            "Standby service running — attach Sherpa-ONNX / openWakeWord model to enable offline wake"
        }
        _engineStatus.value = statusText

        val notification = buildNotification(statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (running.compareAndSet(false, true)) {
            _isRunning.value = true
            if (engine != null) {
                startAudioLoop(engine)
            }
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startAudioLoop(engine: OfflineWakeWordEngine) {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_SIZE * 2)

        val audioRecord = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf
        )
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            _engineStatus.value = "AudioRecord failed to initialize (microphone busy or permission missing)."
            audioRecord.release()
            stopServiceAndCleanup()
            return
        }

        recorder = audioRecord
        audioRecord.startRecording()
        worker = Thread {
            val frame = ShortArray(FRAME_SIZE)
            while (running.get() && !Thread.currentThread().isInterrupted) {
                val read = audioRecord.read(frame, 0, frame.size)
                if (read > 0 && engine.processFrame(frame, read)) {
                    sendBroadcast(Intent(ACTION_WAKE_TRIGGERED).setPackage(packageName))
                }
            }
        }.apply {
            name = "rv-offline-kws"
            isDaemon = true
            start()
        }
    }

    private fun stopServiceAndCleanup() {
        running.set(false)
        _isRunning.value = false
        try {
            recorder?.stop()
        } catch (_: Exception) {
        }
        recorder?.release()
        recorder = null
        worker?.interrupt()
        worker = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopServiceAndCleanup()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val mgr = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "RV Assistant Wake Word",
            NotificationManager.IMPORTANCE_LOW
        )
        mgr.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val stopIntent = Intent(this, RvWakeWordService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("RV Assistant")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .addAction(0, "Stop", stopPending)
            .build()
    }
}
