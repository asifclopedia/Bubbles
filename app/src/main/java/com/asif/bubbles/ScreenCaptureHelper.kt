package com.asif.bubbles

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.util.Base64
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

/** One consent dialog, one frame, then everything is released. */
object ScreenCaptureHelper {
    private var pending: CompletableDeferred<String?>? = null

    suspend fun capture(context: Context): String? = withContext(Dispatchers.Main) {
        val result = CompletableDeferred<String?>()
        pending = result
        context.startActivity(Intent(context, CaptureActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        withTimeoutOrNull(30_000) { result.await() }
    }

    fun deliver(jpeg: String?) { pending?.complete(jpeg); pending = null }
}

class CaptureActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            val manager = getSystemService(MediaProjectionManager::class.java)
            startActivityForResult(manager.createScreenCaptureIntent(), 1)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode == RESULT_OK && data != null) {
            ContextCompat.startForegroundService(this, Intent(this, CaptureService::class.java)
                .putExtra("code", resultCode).putExtra("data", data))
        } else ScreenCaptureHelper.deliver(null)
        finish()
    }
}

class CaptureService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("capture", "Screen capture", NotificationManager.IMPORTANCE_LOW)
            )
            val note = NotificationCompat.Builder(this, "capture")
                .setSmallIcon(R.drawable.ic_bubbles).setContentTitle("Reading your screen once").build()
            val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
            ServiceCompat.startForeground(this, 4, note, type)
            @Suppress("DEPRECATION")
            val data = intent!!.getParcelableExtra<Intent>("data")!!
            projection = getSystemService(MediaProjectionManager::class.java)
                .getMediaProjection(intent.getIntExtra("code", 0), data)
            // Wait for the consent dialog to disappear before mirroring
            handler.postDelayed({ grab() }, 700)
            handler.postDelayed({ done(null) }, 6000)
        } catch (e: Exception) {
            done(null)
        }
        return START_NOT_STICKY
    }

    private fun grab() {
        try {
            val metrics = resources.displayMetrics
            var width = metrics.widthPixels
            var height = metrics.heightPixels
            if (Build.VERSION.SDK_INT >= 30) {
                val bounds = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
                width = bounds.width(); height = bounds.height()
            }
            val w = width * 2 / 3
            val h = height * 2 / 3
            val frames = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
            reader = frames
            frames.setOnImageAvailableListener({ source ->
                val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                source.setOnImageAvailableListener(null, null)
                val plane = image.planes[0]
                val padded = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, h, Bitmap.Config.ARGB_8888)
                padded.copyPixelsFromBuffer(plane.buffer)
                image.close()
                val out = ByteArrayOutputStream()
                Bitmap.createBitmap(padded, 0, 0, w, h).compress(Bitmap.CompressFormat.JPEG, 80, out)
                done(Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
            }, handler)
            val active = projection ?: return done(null)
            active.registerCallback(object : MediaProjection.Callback() {}, handler)
            active.createVirtualDisplay("bubbles", w, h, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, frames.surface, null, handler)
        } catch (e: Exception) {
            done(null)
        }
    }

    private fun done(jpeg: String?) {
        handler.removeCallbacksAndMessages(null)
        ScreenCaptureHelper.deliver(jpeg)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        projection?.stop()
        reader?.close()
        super.onDestroy()
    }
}
