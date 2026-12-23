package com.asif.bubbles

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class BubblesAccessibilityService : AccessibilityService() {
    companion object {
        /** Non-null only while the service is connected. Call on the main thread. */
        var instance: BubblesAccessibilityService? = null
            private set

        private val PASTE_ONLY = setOf("com.foxdebug.acode", "com.foxdebug.acodefree", "io.spck")
    }

    override fun onServiceConnected() { instance = this }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    fun lockScreen() = Build.VERSION.SDK_INT >= 28 && performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
    fun openRecents() = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun goHome() = performGlobalAction(GLOBAL_ACTION_HOME)
    fun goBack() = performGlobalAction(GLOBAL_ACTION_BACK)

    fun insertTextAtCursor(text: String): Boolean {
        val node = findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        val hint = Build.VERSION.SDK_INT >= 26 && node.isShowingHintText
        val current = if (hint) "" else node.text?.toString().orEmpty()
        val from = if (hint) 0 else minOf(node.textSelectionStart, node.textSelectionEnd)
        val to = if (hint) 0 else maxOf(node.textSelectionStart, node.textSelectionEnd)
        // SET_TEXT replaces the whole field, so use it only when the contents are reliable
        val safe = node.isEditable && !node.isPassword &&
            node.packageName?.toString() !in PASTE_ONLY &&
            node.className?.contains("EditText") == true &&
            from >= 0 && to <= current.length
        if (safe) {
            val value = current.substring(0, from) + text + current.substring(to)
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
            }
            if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                val cursor = from + text.length
                node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor)
                })
                return true
            }
        }
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("Bubbles", text))
        return node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    fun tap(x: Float, y: Float) = gesture(x, y, x, y, 60)

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, millis: Long = 300) =
        gesture(x1, y1, x2, y2, millis)

    private fun gesture(x1: Float, y1: Float, x2: Float, y2: Float, millis: Long): Boolean {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val stroke = GestureDescription.StrokeDescription(path, 0, millis)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun findByLabel(label: String, exact: Boolean = false): AccessibilityNodeInfo? {
        if (label.isBlank()) return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        rootInActiveWindow?.let { queue.add(it) }
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.isVisibleToUser &&
                listOfNotNull(node.text, node.contentDescription).any {
                    if (exact) it.toString().equals(label, true) else it.contains(label, true)
                }
            ) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        return null
    }

    fun zoom(into: Boolean): Boolean {
        val screen = resources.displayMetrics
        val x = screen.widthPixels / 2f
        val y = screen.heightPixels / 2f
        val near = screen.widthPixels * 0.1f
        val far = screen.widthPixels * 0.3f
        val from = if (into) near else far
        val to = if (into) far else near
        val builder = GestureDescription.Builder()
        for (side in listOf(-1, 1)) {
            val path = Path().apply { moveTo(x + side * from, y); lineTo(x + side * to, y) }
            builder.addStroke(GestureDescription.StrokeDescription(path, 0, 300))
        }
        return dispatchGesture(builder.build(), null, null)
    }

    fun clickByLabel(label: String, exact: Boolean = false): Boolean {
        val match = findByLabel(label, exact) ?: return false
        var node: AccessibilityNodeInfo? = match
        while (node != null && !node.isClickable) node = node.parent
        if (node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return true
        val bounds = Rect().also { match.getBoundsInScreen(it) }
        return tap(bounds.exactCenterX(), bounds.exactCenterY())
    }
}
