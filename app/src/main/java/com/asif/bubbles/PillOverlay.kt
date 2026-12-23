package com.asif.bubbles

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Small touchable pill, separate from the pass-through glow. */
class PillOverlay(private val context: Context, private val onClosed: () -> Unit) {
    private val manager = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var view: View? = null
    var confirming = false
        private set
    val showing: Boolean get() = view != null

    fun show(message: String, secret: Boolean = false, onConfirm: (() -> Unit)? = null) {
        remove()
        val d = context.resources.displayMetrics.density
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (14 * d).toInt(), (20 * d).toInt(), (10 * d).toInt())
            background = GradientDrawable().apply { setColor(0xF21C2128.toInt()); cornerRadius = 28 * d }
        }
        box.addView(TextView(context).apply { text = message; setTextColor(Color.WHITE); textSize = 15f; maxLines = 10 })
        val buttons = LinearLayout(context).apply { gravity = Gravity.END }
        fun button(label: String, click: () -> Unit) =
            buttons.addView(Button(context).apply { text = label; setOnClickListener { click() } })
        button(if (onConfirm == null) "Close" else "Cancel") { close() }
        if (onConfirm != null) button("Confirm") { remove(); onConfirm(); if (!showing) onClosed() }
        box.addView(buttons)
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (secret) flags = flags or WindowManager.LayoutParams.FLAG_SECURE
        val params = WindowManager.LayoutParams(
            (320 * d).toInt(), -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = (72 * d).toInt() }
        manager.addView(box, params)
        view = box
        confirming = onConfirm != null
        handler.postDelayed({ close() }, if (onConfirm == null) 8000 else 20000)
    }

    /** Runs the action unless the user cancels in time. */
    fun countdown(message: String, millis: Long, action: () -> Unit) {
        show(message, onConfirm = action)
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ remove(); action(); onClosed() }, millis)
    }

    fun remove() {
        handler.removeCallbacksAndMessages(null)
        view?.let { manager.removeView(it) }
        view = null
        confirming = false
    }

    private fun close() { remove(); onClosed() }
}
