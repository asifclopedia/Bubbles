package com.asif.bubbles

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.Build
import android.view.RoundedCorner
import android.view.View
import android.view.animation.LinearInterpolator

class GlowView(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val matrix2 = Matrix()
    private var angle = 0f
    private val colors = intArrayOf(
        0xFF5B7CFA.toInt(), 0xFF9B7BF5.toInt(), 0xFF53D6C7.toInt(), 0xFF5B7CFA.toInt()
    )
    private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 3000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { angle = it.animatedValue as Float; invalidate() }
    }

    private fun cornerRadius(): Float {
        if (Build.VERSION.SDK_INT >= 31) {
            rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.let { return it.radius.toFloat() }
        }
        return 32 * d
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = cornerRadius()
        val sweep = SweepGradient(w / 2, h / 2, colors, null)
        matrix2.setRotate(angle, w / 2, h / 2)
        sweep.setLocalMatrix(matrix2)
        paint.shader = sweep
        paint.style = Paint.Style.STROKE
        // Layered strokes give a soft glow
        for (i in 6 downTo 1) {
            paint.strokeWidth = i * 5 * d
            paint.alpha = if (i == 1) 255 else 28
            canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
        }
        // Brighter bloom at the four corners
        paint.style = Paint.Style.FILL
        for ((x, y) in listOf(0f to 0f, w to 0f, 0f to h, w to h)) {
            paint.shader = RadialGradient(x, y, r * 2.2f, 0xAA8A7CFF.toInt(), 0, Shader.TileMode.CLAMP)
            paint.alpha = 255
            canvas.drawCircle(x, y, r * 2.2f, paint)
        }
        // Status chip
        paint.shader = null
        paint.color = 0xF21C2128.toInt()
        val bottom = h - 72 * d
        canvas.drawRoundRect(w / 2 - 92 * d, bottom - 44 * d, w / 2 + 92 * d, bottom, 22 * d, 22 * d, paint)
        paint.color = Color.WHITE
        paint.textSize = 15 * d
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("Bubbles is awake", w / 2, bottom - 17 * d, paint)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); animator.start() }
    override fun onDetachedFromWindow() { animator.cancel(); super.onDetachedFromWindow() }
}
