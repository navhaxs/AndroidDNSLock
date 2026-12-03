package com.twohandslifted.dnslock

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import androidx.core.app.NotificationCompat

class DnsLockAccessibilityService : AccessibilityService() {

    private val lockRepository by lazy { LockRepository(this) }
    private val throttle = EventThrottle(BROWSER_CHECK_THROTTLE_MS)
    private val backThrottle = EventThrottle(BACK_COOLDOWN_MS)
    private val overlayVisibility = OverlayVisibility()
    private val lockOverlay by lazy { LockOverlay(this) }
    private var chromeInSettingsSurface = false
    private val handler = Handler(Looper.getMainLooper())
    private val poller = DeadlinePoller(
        intervalMs = RECHECK_INTERVAL_MS,
        onPoll = ::pollBrowser,
        postDelayed = { runnable, delayMs -> handler.postDelayed(runnable, delayMs) },
        removeCallbacks = { runnable -> handler.removeCallbacks(runnable) }
    )
    private lateinit var notifManager: NotificationManager
    private lateinit var prefs: SharedPreferences

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        updateNotification()
        if (!lockRepository.isLocked()) hideOverlay()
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
        updateChromeSettingsSurfaceState(event)
        if (!lockRepository.isLocked()) return
        keepWatchingBrowserAfterContentChange(event)
        if (!isBlockedScreen(event)) return
        Log.d(TAG, "diag: event-match pkg=${event.packageName} type=${event.eventType} class=${event.className}")
        blockWithBack(event.packageName?.toString())
    }

    private fun performBack() {
        val success = performGlobalAction(GLOBAL_ACTION_BACK)
        Log.d(TAG, "diag: BACK sent success=$success")
        if (!success) Log.w(TAG, "performGlobalAction returned false — service may have unbound transiently")
    }

    /**
     * Sends BACK for a browser screen match, at most once per [BACK_COOLDOWN_MS], and keeps
     * polling afterwards. If the BACK was swallowed (mid-transition, consumed by a popup)
     * the screen is still there on the next poll and — once the cooldown allows — it is
     * sent again. The cooldown also stops the immediate and polled checks from both
     * matching the same screen and double-popping out of Settings entirely.
     */
    private fun blockWithBack(packageName: String?) {
        if (packageName == null || (packageName != CHROME_PACKAGE && packageName != FIREFOX_PACKAGE)) {
            performBack()
            return
        }
        // Cover the screen before BACK so no touch can land on it while BACK is in flight.
        // BACK is sent regardless: LockOverlay never throws.
        val wasShowing = overlayVisibility.isShowing
        overlayVisibility.onMatch()
        lockOverlay.show()
        poller.extend(packageName, POST_BACK_RECHECK_MS)
        val backAllowed = backThrottle.shouldProceed(packageName)
        Log.d(TAG, "diag: block pkg=$packageName overlayWasShowing=$wasShowing backAllowed=$backAllowed")
        if (backAllowed) performBack()
    }

    private fun hideOverlay() {
        overlayVisibility.reset()
        lockOverlay.hide()
    }

    /**
     * Compose screens (Firefox's DNS over HTTPS detail screen) can keep recomposing for a
     * while after the window first changes, and the accessibility events driving that can
     * stop arriving *before* every anchor is attached to the tree (events are also coalesced
     * by `notificationTimeout`). So "events went quiet" does not mean "tree settled": after
     * any qualifying content change we keep re-walking the tree on a fixed cadence for a
     * bounded window, rather than betting on one trailing look.
     */
    private fun keepWatchingBrowserAfterContentChange(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return
        val packageName = event.packageName?.toString() ?: return
        if (packageName != CHROME_PACKAGE && packageName != FIREFOX_PACKAGE) return
        if (!isGateOpen(packageName)) return
        poller.extend(packageName, RECHECK_WINDOW_MS)
    }

    private fun pollBrowser(packageName: String) {
        if (!lockRepository.isLocked()) {
            hideOverlay()
            return
        }
        // Gate closed (Chrome left settings) or another app active counts as "clean".
        val gateOpen = isGateOpen(packageName)
        val matched = gateOpen && browserShowsDnsScreen(packageName)
        if (overlayVisibility.isShowing) {
            val remain = overlayVisibility.onPoll(matched)
            Log.d(TAG, "diag: poll pkg=$packageName gateOpen=$gateOpen matched=$matched overlayRemains=$remain")
            if (remain) {
                poller.extend(packageName, RECHECK_INTERVAL_MS * 2)
            } else {
                lockOverlay.hide()
            }
        }
        if (matched) blockWithBack(packageName)
    }

    /**
     * Chrome fires a window-state-changed event with a distinguishable class on every
     * settings pane swap, so we track whether we are in its settings surface. Runs
     * unconditionally (not just while locked) so the flag is accurate the moment a lock is
     * (re-)enabled.
     *
     * Firefox is deliberately NOT tracked this way: it fires no window event for in-app
     * navigation, and *any* other state-changed event (app resume, dialog, popup, rotation)
     * would flip a "last event was Settings" flag to false and silently disable detection
     * while the user is still inside Settings. Firefox instead relies on the matcher plus
     * excluding rendered web content from the tree walk (see [FIREFOX_WEB_CONTENT_CLASSES]).
     */
    private fun updateChromeSettingsSurfaceState(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (event.packageName?.toString() != CHROME_PACKAGE) return
        chromeInSettingsSurface = DnsScreenMatcher.isChromeSettingsActivity(event.className?.toString())
    }

    /** Whether it is acceptable to walk this browser's node tree right now. */
    private fun isGateOpen(packageName: String): Boolean = when (packageName) {
        CHROME_PACKAGE -> chromeInSettingsSurface
        FIREFOX_PACKAGE -> true
        else -> false
    }

    private fun browserShowsDnsScreen(packageName: String): Boolean {
        val root = rootInActiveWindow
        val rootPackage = root?.packageName?.toString()
        // The active window must belong to the browser (closes a false-positive path via
        // another app, e.g. split-screen or picture-in-picture).
        if (root == null || rootPackage != packageName) {
            diagWalk("walk skipped pkg=$packageName rootNull=${root == null} rootPkg=$rootPackage", force = false)
            return false
        }
        val texts = when (packageName) {
            CHROME_PACKAGE -> AccessibilityNodeTextCollector.collectVisibleText(root)
            FIREFOX_PACKAGE -> AccessibilityNodeTextCollector.collectVisibleText(
                root,
                skipSubtreeClassNameFragments = FIREFOX_WEB_CONTENT_CLASSES
            )
            else -> return false
        }
        val matched = when (packageName) {
            CHROME_PACKAGE -> DnsScreenMatcher.isChromeSecureDnsScreen(texts)
            else -> DnsScreenMatcher.isFirefoxDohScreen(texts)
        }
        // Counts and class only — never the text itself.
        diagWalk(
            "walk pkg=$packageName rootClass=${root.className} windowId=${root.windowId} " +
                "textCount=${texts.size} matched=$matched",
            force = matched
        )
        return matched
    }

    /**
     * Temporary diagnostics (grep "diag:"). Logs only while the overlay is up, or when a walk
     * matched, so ordinary browsing (a walk per content event) stays silent.
     */
    private fun diagWalk(message: String, force: Boolean) {
        if (force || overlayVisibility.isShowing) Log.d(TAG, "diag: $message")
    }

    private fun isBlockedScreen(event: AccessibilityEvent): Boolean {
        val packageName = event.packageName?.toString()
        val eventType = event.eventType

        return when {
            packageName == SETTINGS_PACKAGE && eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ->
                DnsScreenMatcher.isDnsScreen(event.className?.toString(), event.text)

            (packageName == CHROME_PACKAGE || packageName == FIREFOX_PACKAGE) &&
                isBrowserDnsCandidate(packageName, eventType) ->
                browserShowsDnsScreen(packageName)

            else -> false
        }
    }

    /**
     * Gates the (expensive, privacy-sensitive) node-tree walk to only when [isGateOpen]
     * and, for the noisy `TYPE_WINDOW_CONTENT_CHANGED` stream, the per-package throttle
     * allows it. `TYPE_WINDOW_STATE_CHANGED` is never throttled — it already fires at low
     * frequency, and throttling it risked suppressing the one event that would have
     * caught the screen.
     */
    private fun isBrowserDnsCandidate(packageName: String, eventType: Int): Boolean {
        if (!isGateOpen(packageName)) return false
        return when (eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> true
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> throttle.shouldProceed(packageName)
            else -> false
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        super.onDestroy()
        poller.cancelAll()
        handler.removeCallbacksAndMessages(null)
        hideOverlay()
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
        private const val RECHECK_INTERVAL_MS = 150L
        private const val RECHECK_WINDOW_MS = 2000L
        private const val POST_BACK_RECHECK_MS = 1500L
        private const val BACK_COOLDOWN_MS = 500L

        /** Class-name fragments of Firefox's rendered-web-content views; never walked. */
        private val FIREFOX_WEB_CONTENT_CLASSES = listOf("GeckoView")
    }
}
