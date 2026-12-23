package com.asif.bubbles

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.os.*
import android.view.WindowManager
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

class DeskGestureService : LifecycleService() {
    companion object {
        const val MODEL = "hand_landmarker.task"
        private const val STOP = "stop"
    }

    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val classifier = GestureClassifier()
    private val navigator = ShareNavigator()
    private val pill by lazy { PillOverlay(this) {} }
    private var landmarker: HandLandmarker? = null
    private var camera: ProcessCameraProvider? = null
    private var indicator: DeskIndicator? = null
    private var lastFrame = 0L
    private var closed = false
    private val idleStop = Runnable { stopSelf() }
    private val endShare = Runnable { classifier.shareMode = false }
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent == null || intent.action == STOP) { stopSelf(); return START_NOT_STICKY }
        if (indicator != null) return START_NOT_STICKY
        try {
            val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0
            ServiceCompat.startForeground(this, 2, notification(), type)
            start()
        } catch (e: Exception) {
            Toast.makeText(this, "Desk mode could not start", Toast.LENGTH_LONG).show()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("desk", "Desk mode", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 3, Intent(this, DeskGestureService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, "desk")
            .setSmallIcon(R.drawable.ic_bubbles)
            .setContentTitle("Desk mode: camera is on")
            .setContentText("Tap to stop")
            .setContentIntent(stop)
            .setOngoing(true)
            .build()
    }

    private fun start() {
        val options = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL).build())
            .setRunningMode(RunningMode.VIDEO)
            .setNumHands(1)
            .build()
        landmarker = HandLandmarker.createFromOptions(this, options)

        val params = WindowManager.LayoutParams(
            -1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply { alpha = 0.8f }
        indicator = DeskIndicator(this).also { getSystemService(WindowManager::class.java).addView(it, params) }
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        main.postDelayed(idleStop, 5 * 60_000L)

        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (closed) return@addListener
            try {
                val analysis = ImageAnalysis.Builder()
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor, ::analyze)
                camera = future.get().also { it.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis) }
            } catch (e: Exception) {
                Toast.makeText(this, "Front camera unavailable", Toast.LENGTH_LONG).show()
                stopSelf()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyze(image: ImageProxy) {
        image.use {
            val now = SystemClock.uptimeMillis()
            if (now - lastFrame < 66) return // about 15 fps to limit heat
            lastFrame = now
            val turn = Matrix().apply {
                postRotate(image.imageInfo.rotationDegrees.toFloat())
                postScale(-1f, 1f)
            }
            val raw = image.toBitmap()
            val frame = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, turn, true)
            val hand = landmarker?.detectForVideo(BitmapImageBuilder(frame).build(), now)
                ?.landmarks()?.firstOrNull()
            if (hand == null) return classifier.reset()
            main.removeCallbacks(idleStop)
            main.postDelayed(idleStop, 5 * 60_000L)
            val points = hand.map { P(it.x() * frame.width, it.y() * frame.height) }
            classifier.update(points, now)?.let { g -> main.post { act(g) } }
        }
    }

    private fun act(gesture: Gesture) {
        if (closed) return
        indicator?.pulse()
        val service = BubblesAccessibilityService.instance
            ?: return pill.show("Turn on the accessibility service")
        when (gesture) {
            Gesture.DELETE -> if (!pill.showing) pill.countdown("Deleting in 1.5s", 1500) { delete() }
            Gesture.SHARE ->
                if (service.clickByLabel("Share", true)) {
                    classifier.shareMode = true
                    main.postDelayed(endShare, 20_000)
                } else pill.show("No Share button on screen")
            Gesture.SELECT -> if (navigator.select()) {
                main.removeCallbacks(endShare)
                classifier.shareMode = false
            }
            Gesture.LEFT, Gesture.RIGHT, Gesture.UP, Gesture.DOWN -> navigator.move(gesture)
            Gesture.ZOOM_IN -> service.zoom(true)
            Gesture.ZOOM_OUT -> service.zoom(false)
            Gesture.RECENTS -> service.openRecents()
        }
    }

    private fun delete() {
        if (BubblesAccessibilityService.instance?.clickByLabel("Delete", true) == true) return
        // No Delete button: send the Delete key through Shizuku
        lifecycleScope.launch {
            if (ShizukuBridge.keyDelete(this@DeskGestureService).isFailure) pill.show("Nothing to delete here")
        }
    }

    override fun onDestroy() {
        closed = true
        main.removeCallbacksAndMessages(null)
        camera?.unbindAll()
        executor.execute { landmarker?.close(); landmarker = null }
        executor.shutdown()
        pill.remove()
        indicator?.let {
            getSystemService(WindowManager::class.java).removeView(it)
            unregisterReceiver(screenOff)
        }
        indicator = null
        super.onDestroy()
    }
}
