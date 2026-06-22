package com.twohandslifted.dnslock

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class DnsLockAccessibilityService : AccessibilityService() {

    private val lockRepository by lazy { LockRepository(this) }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (!lockRepository.isLocked()) return
        if (!DnsScreenMatcher.isDnsScreen(event.className?.toString(), event.text)) return
        val success = performGlobalAction(GLOBAL_ACTION_BACK)
        if (!success) android.util.Log.w(TAG, "performGlobalAction returned false — service may have unbound transiently")
    }

    override fun onInterrupt() = Unit

    companion object {
        private const val TAG = "DnsLockService"
    }
}
