package com.asif.bubbles

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat

/** Invisible launcher: Android only lets a camera service start while the app is visible. */
class DeskStartActivity : Activity() {
    private var asked = false

    override fun onResume() {
        super.onResume()
        val problem = when {
            !hasModel(this) -> "Hand model missing: add hand_landmarker.task to assets and rebuild"
            !Settings.canDrawOverlays(this) -> "Enable Display over apps first"
            else -> null
        }
        if (problem != null) return finishWith(problem)
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            if (!asked) { asked = true; requestPermissions(arrayOf(Manifest.permission.CAMERA), 1) }
            else finishWith("Camera permission is needed for desk mode")
            return
        }
        ContextCompat.startForegroundService(this, Intent(this, DeskGestureService::class.java))
        Handler(Looper.getMainLooper()).postDelayed({ finish() }, 500)
    }

    private fun finishWith(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }

    companion object {
        fun hasModel(context: Context) =
            context.assets.list("")?.contains(DeskGestureService.MODEL) == true
    }
}
