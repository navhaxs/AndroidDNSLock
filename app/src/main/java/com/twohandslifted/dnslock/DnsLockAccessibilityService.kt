package com.twohandslifted.dnslock

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import androidx.core.app.NotificationCompat

class DnsLockAccessibilityService : AccessibilityService() {

    private val lockRepository by lazy { LockRepository(this) }
    private val throttle = EventThrottle(BROWSER_CHECK_THROTTLE_MS)
    private val inBrowserSettingsSurface = mutableMapOf<String, Boolean>()
    private val handler = Handler(Looper.getMainLooper())
    private val pendingTrailingRecheck = mutableMapOf<String, Runnable>()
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
        updateBrowserSettingsSurfaceState(event)
        scheduleTrailingRecheckIfCandidate(event)
        if (!lockRepository.isLocked()) return
        if (!isBlockedScreen(event)) return
        performBack()
    }

    private fun performBack() {
        val success = performGlobalAction(GLOBAL_ACTION_BACK)
        if (!success) android.util.Log.w(TAG, "performGlobalAction returned false — service may have unbound transiently")
    }

    /**
     * Compose screens (Firefox's DNS over HTTPS detail screen) can keep recomposing for a
     * while after the window first changes, and the accessibility content-changed events
     * driving that recomposition can stop arriving *before* every anchor is actually
     * attached to the tree — so an immediate, per-event check can watch the whole burst
     * and still never see all anchors at once. A debounced trailing check re-walks the
     * tree once events for this package go quiet, catching the screen's final settled
     * state regardless of how the immediate per-event checks fared.
     */
    private fun scheduleTrailingRecheckIfCandidate(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return
        val packageName = event.packageName?.toString() ?: return
        if (packageName != CHROME_PACKAGE && packageName != FIREFOX_PACKAGE) return
        if (inBrowserSettingsSurface[packageName] != true) return
        if (rootInActiveWindow?.packageName?.toString() != packageName) return

        pendingTrailingRecheck.remove(packageName)?.let { handler.removeCallbacks(it) }
        val runnable = Runnable { runTrailingRecheck(packageName) }
        pendingTrailingRecheck[packageName] = runnable
        handler.postDelayed(runnable, TRAILING_RECHECK_DELAY_MS)
    }

    private fun runTrailingRecheck(packageName: String) {
        pendingTrailingRecheck.remove(packageName)
        if (!lockRepository.isLocked()) return
        if (inBrowserSettingsSurface[packageName] != true) return
        if (rootInActiveWindow?.packageName?.toString() != packageName) return
        val texts = AccessibilityNodeTextCollector.collectVisibleText(rootInActiveWindow)
        val matched = when (packageName) {
            CHROME_PACKAGE -> DnsScreenMatcher.isChromeSecureDnsScreen(texts)
            FIREFOX_PACKAGE -> DnsScreenMatcher.isFirefoxDohScreen(texts)
            else -> false
        }
        if (matched) performBack()
    }

    /**
     * Tracks, per browser package, whether that browser's last window-state-changed event
     * indicated its settings surface (vs. its normal browsing UI). Runs unconditionally
     * (not just while locked) so the flag is accurate the moment a lock is (re-)enabled.
     */
    private fun updateBrowserSettingsSurfaceState(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        when (val packageName = event.packageName?.toString()) {
            CHROME_PACKAGE ->
                inBrowserSettingsSurface[packageName] = DnsScreenMatcher.isChromeSettingsActivity(event.className?.toString())
            FIREFOX_PACKAGE ->
                inBrowserSettingsSurface[packageName] = DnsScreenMatcher.isFirefoxSettingsSurface(event.text)
        }
    }

    private fun isBlockedScreen(event: AccessibilityEvent): Boolean {
        val packageName = event.packageName?.toString()
        val eventType = event.eventType

        return when {
            packageName == SETTINGS_PACKAGE && eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ->
                DnsScreenMatcher.isDnsScreen(event.className?.toString(), event.text)

            packageName == CHROME_PACKAGE && isBrowserDnsCandidate(packageName, eventType) ->
                DnsScreenMatcher.isChromeSecureDnsScreen(AccessibilityNodeTextCollector.collectVisibleText(rootInActiveWindow))

            packageName == FIREFOX_PACKAGE && isBrowserDnsCandidate(packageName, eventType) ->
                DnsScreenMatcher.isFirefoxDohScreen(AccessibilityNodeTextCollector.collectVisibleText(rootInActiveWindow))

            else -> false
        }
    }

    /**
     * Gates the (expensive, privacy-sensitive) node-tree walk to only when:
     * - the browser's last state-changed event put it in its own settings surface
     *   (never its normal browsing UI — closes a false-positive path where ordinary
     *   web page content containing an anchor phrase could otherwise trigger a block),
     * - the currently active window actually belongs to that package (closes a
     *   false-positive path via another app, e.g. in split-screen or picture-in-picture),
     * - and, for the noisy `TYPE_WINDOW_CONTENT_CHANGED` stream, the per-package throttle
     *   allows it. `TYPE_WINDOW_STATE_CHANGED` is never throttled — it already fires at low
     *   frequency, and throttling it risked suppressing the one event that would have
     *   caught the screen.
     */
    private fun isBrowserDnsCandidate(packageName: String, eventType: Int): Boolean {
        if (inBrowserSettingsSurface[packageName] != true) return false
        if (rootInActiveWindow?.packageName?.toString() != packageName) return false
        return when (eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> true
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> throttle.shouldProceed(packageName)
            else -> false
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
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
        private const val BROWSER_CHECK_THROTTLE_MS = 50L
        private const val TRAILING_RECHECK_DELAY_MS = 300L
    }
}
