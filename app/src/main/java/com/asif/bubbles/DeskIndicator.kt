package com.asif.bubbles

import android.content.Context
import android.graphics.*
import android.view.View

/** Persistent camera-active dot; corners glow briefly on each gesture. */
class DeskIndicator(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var glowing = false
    private val end = Runnable { glowing = false; invalidate() }

    fun pulse() {
        glowing = true
        invalidate()
        removeCallbacks(end)
        postDelayed(end, 450)
    }

    override fun onDraw(canvas: Canvas) {
        if (glowing) for ((x, y) in listOf(0f to 0f, width.toFloat() to 0f,
            0f to height.toFloat(), width.toFloat() to height.toFloat())) {
            paint.shader = RadialGradient(x, y, 110 * d, 0xFF5B7CFA.toInt(), 0, Shader.TileMode.CLAMP)
            canvas.drawCircle(x, y, 110 * d, paint)
        }
        paint.shader = null
        paint.color = if (glowing) 0xFF5B7CFA.toInt() else 0xFFFFB020.toInt()
        canvas.drawCircle(28 * d, 28 * d, 7 * d, paint)
    }
}
