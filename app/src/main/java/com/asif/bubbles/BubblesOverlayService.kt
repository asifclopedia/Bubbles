package com.asif.bubbles

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.*
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

class BubblesOverlayService : Service(), RecognitionListener {
    companion object {
        const val ACTION_LISTEN = "listen"
        const val ACTION_TEST = "test"
        const val ACTION_DISMISS = "dismiss"
        const val ACTION_STOP = "stop"
        var listening = false
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var glow: GlowView? = null
    private var foreground = false
    private val autoDismiss = Runnable { dismiss() }
    private val restart = Runnable { listen() }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (!foreground) {
            val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            ServiceCompat.startForeground(this, 1, notification(), type)
            foreground = true
        }
        when (intent.action) {
            ACTION_LISTEN -> if (!listening) {
                if (SpeechRecognizer.isRecognitionAvailable(this)) { listening = true; listen() }
                else stopSelf()
            }
            ACTION_TEST -> wake()
            ACTION_DISMISS -> dismiss()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("bubbles", "Bubbles", NotificationManager.IMPORTANCE_LOW)
        )
        fun action(a: String, code: Int) = PendingIntent.getService(
            this, code, Intent(this, BubblesOverlayService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, "bubbles")
            .setSmallIcon(R.drawable.ic_bubbles)
            .setContentTitle("Bubbles is running")
            .addAction(0, "Dismiss glow", action(ACTION_DISMISS, 1))
            .addAction(0, "Stop", action(ACTION_STOP, 2))
            .setOngoing(true)
            .build()
    }

    private fun listen() {
        if (!listening) return
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(this@BubblesOverlayService)
            startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true))
        }
    }

    private fun schedule(delay: Long) {
        handler.removeCallbacks(restart)
        handler.postDelayed(restart, delay)
    }

    private fun check(results: Bundle?) {
        val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            .map { it.lowercase() }
        if (heard.any { ("wake up" in it || "wakeup" in it) && "bubble" in it }) {
            if (glow == null) wake()
        } else if (heard.any { "go to sleep" in it }) dismiss()
    }

    private fun wake() {
        handler.removeCallbacks(autoDismiss)
        handler.postDelayed(autoDismiss, 6000)
        if (glow != null || !Settings.canDrawOverlays(this)) return
        val params = WindowManager.LayoutParams(
            -1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        params.alpha = 0.8f // Android 12+ blocks touches through more opaque overlays
        if (Build.VERSION.SDK_INT >= 30) {
            params.fitInsetsTypes = 0
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        glow = GlowView(this).also {
            it.alpha = 0f
            getSystemService(WindowManager::class.java).addView(it, params)
            it.animate().alpha(1f).setDuration(300).start()
        }
    }

    private fun dismiss() {
        handler.removeCallbacks(autoDismiss)
        val view = glow ?: return
        view.animate().alpha(0f).setDuration(500).withEndAction {
            removeGlow()
            if (!listening) stopSelf()
        }.start()
    }

    private fun removeGlow() {
        glow?.let { getSystemService(WindowManager::class.java).removeView(it) }
        glow = null
    }

    override fun onPartialResults(partialResults: Bundle?) = check(partialResults)
    override fun onResults(results: Bundle?) { check(results); schedule(300) }
    override fun onError(error: Int) {
        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) stopSelf()
        else schedule(
            if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) 500 else 3000
        )
    }
    override fun onReadyForSpeech(params: Bundle?) = Unit
    override fun onBeginningOfSpeech() = Unit
    override fun onRmsChanged(rmsdB: Float) = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() = Unit
    override fun onEvent(eventType: Int, params: Bundle?) = Unit

    override fun onDestroy() {
        listening = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        glow?.animate()?.cancel()
        removeGlow()
        super.onDestroy()
    }
}
