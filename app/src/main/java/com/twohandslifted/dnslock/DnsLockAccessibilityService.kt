package com.twohandslifted.dnslock

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.SharedPreferences
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import androidx.core.app.NotificationCompat

class DnsLockAccessibilityService : AccessibilityService() {

    private val lockRepository by lazy { LockRepository(this) }
    private val throttle = EventThrottle(BROWSER_CHECK_THROTTLE_MS)
    private lateinit var notifManager: NotificationManager
    private lateinit var prefs: SharedPreferences

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        updateNotification()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        notifManager = getSystemService(NotificationManager::class.java)
        createNotificationChannel()
        prefs = getSharedPreferences(LockRepository.PREFS_NAME, MODE_PRIVATE)
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        updateNotification()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!lockRepository.isLocked()) return
        if (!isBlockedScreen(event)) return
        val success = performGlobalAction(GLOBAL_ACTION_BACK)
        if (!success) android.util.Log.w(TAG, "performGlobalAction returned false — service may have unbound transiently")
    }

    private fun isBlockedScreen(event: AccessibilityEvent): Boolean {
        val packageName = event.packageName?.toString()
        val eventType = event.eventType
        val isWindowEvent = eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED

        return when {
            packageName == SETTINGS_PACKAGE && eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ->
                DnsScreenMatcher.isDnsScreen(event.className?.toString(), event.text)

            packageName == CHROME_PACKAGE && isWindowEvent ->
                throttle.shouldProceed(CHROME_PACKAGE) &&
                    DnsScreenMatcher.isChromeSecureDnsScreen(AccessibilityNodeTextCollector.collectVisibleText(rootInActiveWindow))

            packageName == FIREFOX_PACKAGE && isWindowEvent ->
                throttle.shouldProceed(FIREFOX_PACKAGE) &&
                    DnsScreenMatcher.isFirefoxDohScreen(AccessibilityNodeTextCollector.collectVisibleText(rootInActiveWindow))

            else -> false
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        super.onDestroy()
        if (::prefs.isInitialized) {
            prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        }
        notifManager.cancel(NOTIF_ID)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIF_CHANNEL_ID,
                "DNS Lock Status",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows when DNS Lock is protecting your DNS settings"
                setShowBadge(false)
            }
            notifManager.createNotificationChannel(channel)
        }
    }

    private fun updateNotification() {
        if (lockRepository.isLocked()) {
            val notification = NotificationCompat.Builder(this, NOTIF_CHANNEL_ID)
                .setContentTitle("DNS Lock is active")
                .setContentText("Private DNS settings are protected")
                .setSmallIcon(R.drawable.ic_notification_lock)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setSilent(true)
                .build()
            notifManager.notify(NOTIF_ID, notification)
        } else {
            notifManager.cancel(NOTIF_ID)
        }
    }

    companion object {
        private const val TAG = "DnsLockService"
        private const val NOTIF_CHANNEL_ID = "dns_lock_status"
        private const val NOTIF_ID = 1
        private const val SETTINGS_PACKAGE = "com.android.settings"
        private const val CHROME_PACKAGE = "com.android.chrome"
        private const val FIREFOX_PACKAGE = "org.mozilla.firefox"
        private const val BROWSER_CHECK_THROTTLE_MS = 250L
    }
}
