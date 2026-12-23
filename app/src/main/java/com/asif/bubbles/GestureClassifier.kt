package com.asif.bubbles

import kotlin.math.abs
import kotlin.math.hypot

enum class Gesture { DELETE, SHARE, ZOOM_IN, ZOOM_OUT, RECENTS, LEFT, RIGHT, UP, DOWN, SELECT }

data class P(val x: Float, val y: Float)

/**
 * Feed 21 landmarks in pixel space (mirrored like a selfie).
 * Pinch-drag = thumb and index touching, other fingers open ("OK" sign).
 * Zoom = thumb and index only, other fingers curled.
 */
class GestureClassifier {
    @Volatile var shareMode = false
        set(value) { field = value; reset() }

    private var pinched = false
    private var used = false
    private var pose = ""
    private var frames = 0
    private var anchor: P? = null
    private var anchorTime = 0L
    private var spread = 0f
    private var quietUntil = 0L

    @Synchronized
    fun reset() {
        pinched = false; used = false; pose = ""; frames = 0; anchor = null
    }

    @Synchronized
    fun update(points: List<P>, now: Long): Gesture? {
        fun dist(a: Int, b: Int) = hypot(points[a].x - points[b].x, points[a].y - points[b].y)
        val palm = dist(0, 9).coerceAtLeast(1f)
        fun extended(tip: Int) = dist(0, tip) > dist(0, tip - 2) * 1.1f
        val gap = dist(4, 8) / palm
        pinched = if (pinched) gap < 0.55f else gap < 0.32f
        val others = listOf(12, 16, 20).count { extended(it) }
        val next = when {
            pinched && others >= 2 -> "pinch"
            others == 0 && (extended(8) || pose == "zoom") -> "zoom"
            !pinched && others == 3 && extended(8) -> "palm"
            else -> "other"
        }
        val hand = points[9]
        if (next != pose) {
            pose = next; frames = 0; used = false; anchor = null
        }
        // Debounce: a pose must hold for 3 frames before it counts
        if (++frames < 3) return null
        val start = anchor
        if (start == null) {
            anchor = hand; anchorTime = now; spread = gap
            return null
        }
        if (now < quietUntil) { anchor = hand; anchorTime = now; spread = gap; return null }
        val dx = (hand.x - start.x) / palm
        val dy = (hand.y - start.y) / palm

        fun fire(g: Gesture, cooldown: Long = 1200): Gesture {
            quietUntil = now + cooldown
            anchor = hand
            return g
        }

        if (shareMode) {
            if (pose == "pinch") return if (used) null else { used = true; fire(Gesture.SELECT) }
            return when {
                abs(dx) > 0.7f && abs(dx) > abs(dy) -> fire(if (dx > 0) Gesture.RIGHT else Gesture.LEFT, 400)
                abs(dy) > 0.7f -> fire(if (dy > 0) Gesture.DOWN else Gesture.UP, 400)
                else -> null
            }
        }
        return when (pose) {
            "pinch" -> when {
                used -> null
                dy > 1.2f && dy > abs(dx) * 1.5f -> { used = true; fire(Gesture.DELETE) }
                dx > 1.2f && dx > abs(dy) * 1.5f -> { used = true; fire(Gesture.SHARE) }
                else -> null
            }
            "zoom" -> if (abs(gap - spread) > 0.5f && hypot(dx, dy) < 0.8f) {
                val g = if (gap > spread) Gesture.ZOOM_IN else Gesture.ZOOM_OUT
                spread = gap
                fire(g, 700)
            } else null
            "palm" -> if (now - anchorTime > 600) {
                anchor = hand; anchorTime = now; null
            } else if (dy > 1.4f && dy > abs(dx) * 1.5f) fire(Gesture.RECENTS) else null
            else -> null
        }
    }
}
