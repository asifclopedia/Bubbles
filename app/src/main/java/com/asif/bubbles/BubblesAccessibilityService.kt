package com.asif.bubbles

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class BubblesAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
}
