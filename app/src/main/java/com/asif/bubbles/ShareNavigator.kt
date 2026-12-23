package com.asif.bubbles

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs

/** Moves a highlight across the clickable items of the share sheet. */
class ShareNavigator {
    private var current: AccessibilityNodeInfo? = null

    private fun items(): List<AccessibilityNodeInfo> {
        val found = mutableListOf<AccessibilityNodeInfo>()
        fun walk(node: AccessibilityNodeInfo) {
            if (node.isVisibleToUser && node.isClickable) found.add(node)
            for (i in 0 until node.childCount) node.getChild(i)?.let { walk(it) }
        }
        BubblesAccessibilityService.instance?.rootInActiveWindow?.let { walk(it) }
        return found
    }

    private fun bounds(node: AccessibilityNodeInfo) = Rect().also { node.getBoundsInScreen(it) }

    fun move(direction: Gesture) {
        val all = items()
        val from = current?.takeIf { it.refresh() }?.let { bounds(it) }
        val next = if (from == null) all.firstOrNull() else all.filter {
            val r = bounds(it)
            val dx = r.centerX() - from.centerX()
            val dy = r.centerY() - from.centerY()
            when (direction) {
                Gesture.LEFT -> dx < -10
                Gesture.RIGHT -> dx > 10
                Gesture.UP -> dy < -10
                else -> dy > 10
            }
        }.minByOrNull {
            val r = bounds(it)
            val dx = abs(r.centerX() - from.centerX())
            val dy = abs(r.centerY() - from.centerY())
            if (direction == Gesture.LEFT || direction == Gesture.RIGHT) dx + dy * 3 else dy + dx * 3
        }
        next?.let {
            it.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
            current = it
        }
    }

    /** True if something was highlighted and clicked. */
    fun select(): Boolean {
        val done = current?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        current = null
        return done
    }
}
