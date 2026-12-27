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
    private val throttle = EventThrottle(TREE_CHECK_THROTTLE_MS)
    private val backGate = BackGate(EventThrottle(BACK_COOLDOWN_MS))
    private val overlayVisibility = OverlayVisibility()
    private val lockOverlay by lazy { LockOverlay(this) }
    private var chromeInSettingsSurface = false
    private val handler = Handler(Looper.getMainLooper())
    private val poller = DeadlinePoller(
        intervalMs = RECHECK_INTERVAL_MS,
        onPoll = ::pollScreen,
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
        keepWatchingAfterContentChange(event)
        val packageName = event.packageName?.toString() ?: return
        if (isPrivateDnsDialog(packageName, event)) {
            blockWithBack(packageName, R.string.lock_overlay_text, polled = false)
        } else if (isBlockedTree(packageName, event.eventType)) {
            blockWithBack(packageName, overlayTextFor(packageName))
        }
    }

    private fun performBack() {
        val success = performGlobalAction(GLOBAL_ACTION_BACK)
        if (!success) android.util.Log.w(TAG, "performGlobalAction returned false — service may have unbound transiently")
    }

    /**
     * Covers a matched screen, sends BACK as [BackGate] allows ([BACK_COOLDOWN_MS]), and keeps
     * polling afterwards. If the BACK was swallowed (mid-transition, consumed by a popup)
     * the screen is still there on the next poll and — once the cooldown allows — it is
     * sent again. The cooldown also stops the immediate and polled checks from both
     * matching the same screen and double-popping out of Settings entirely.
     *
     * Settings' Private DNS dialog is detected from its event only, never re-checked in the
     * node tree: the screen behind the dialog also has a "Private DNS" row. Its polls
     * therefore read as clean and the overlay drops after the minimum show time.
     */
    private fun blockWithBack(packageName: String, overlayText: Int, polled: Boolean = true) {
        // Cover the screen before BACK so no touch can land on it while BACK is in flight.
        // BACK is sent regardless: LockOverlay never throws.
        if (overlayVisibility.onMatch()) lockOverlay.show(overlayText)
        poller.extend(packageName, POST_BACK_RECHECK_MS)
        if (backGate.shouldSend(packageName, polled)) performBack()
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
    private fun keepWatchingAfterContentChange(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return
        val packageName = event.packageName?.toString() ?: return
        if (!isGateOpen(packageName)) return
        poller.extend(packageName, RECHECK_WINDOW_MS)
    }

    /**
     * Judges whatever is in the foreground, not the package whose poll this is: the pollers of
     * two packages (App Info -> uninstall prompt) then always agree, and one cannot count
     * "clean" polls against the other's overlay. [pollKey] only keeps this poll loop alive.
     */
    private fun pollScreen(pollKey: String) {
        if (!lockRepository.isLocked()) {
            hideOverlay()
            return
        }
        // Gate closed (Chrome left settings) or an unwatched app active counts as "clean".
        val foreground = rootInActiveWindow?.packageName?.toString()
        val blocked = foreground?.takeIf { isGateOpen(it) && screenIsBlocked(it) }
        // Always fed, not only while showing: a poll that sees the screen gone is what lifts
        // the suppression left behind by a hard-timeout dismissal. hide() is idempotent.
        if (overlayVisibility.onPoll(blocked != null)) {
            poller.extend(pollKey, RECHECK_INTERVAL_MS * 2)
        } else {
            lockOverlay.hide()
        }
        if (blocked != null) blockWithBack(blocked, overlayTextFor(blocked))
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

    /** Whether it is acceptable to walk this package's node tree right now. */
    private fun isGateOpen(packageName: String): Boolean = when (packageName) {
        CHROME_PACKAGE -> chromeInSettingsSurface
        FIREFOX_PACKAGE -> true
        else -> packageName in ProtectedScreenMatcher.PACKAGES
    }

    private fun screenIsBlocked(packageName: String): Boolean {
        val root = rootInActiveWindow ?: return false
        // The active window must belong to that package (closes a false-positive path via
        // another app, e.g. split-screen or picture-in-picture).
        if (root.packageName?.toString() != packageName) return false
        return when (packageName) {
            CHROME_PACKAGE ->
                DnsScreenMatcher.isChromeSecureDnsScreen(AccessibilityNodeTextCollector.collectVisibleText(root))
            FIREFOX_PACKAGE ->
                DnsScreenMatcher.isFirefoxDohScreen(
                    AccessibilityNodeTextCollector.collectVisibleText(
                        root,
                        skipSubtreeClassNameFragments = FIREFOX_WEB_CONTENT_CLASSES
                    )
                )
            else -> ProtectedScreenMatcher.isProtectedScreen(
                packageName,
                AccessibilityNodeTextCollector.collectVisibleText(root, includeActionDescriptions = true),
                appLabel = getString(R.string.app_name),
                serviceDescription = getString(R.string.accessibility_service_description)
            )
        }
    }

    /** Settings' Private DNS dialog is recognised from the event itself, not the node tree. */
    private fun isPrivateDnsDialog(packageName: String, event: AccessibilityEvent): Boolean =
        packageName == SETTINGS_PACKAGE &&
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            DnsScreenMatcher.isDnsScreen(event.className?.toString(), event.text)

    private fun isBlockedTree(packageName: String, eventType: Int): Boolean =
        isTreeWalkCandidate(packageName, eventType) && screenIsBlocked(packageName)

    private fun overlayTextFor(packageName: String): Int =
        if (packageName in ProtectedScreenMatcher.PACKAGES) {
            R.string.protected_overlay_text
        } else {
            R.string.lock_overlay_text
        }

    /**
     * Gates the (expensive, privacy-sensitive) node-tree walk to only when [isGateOpen]
     * and, for the noisy `TYPE_WINDOW_CONTENT_CHANGED` stream, the per-package throttle
     * allows it. `TYPE_WINDOW_STATE_CHANGED` is never throttled — it already fires at low
     * frequency, and throttling it risked suppressing the one event that would have
     * caught the screen.
     */
    private fun isTreeWalkCandidate(packageName: String, eventType: Int): Boolean {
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
        private const val TREE_CHECK_THROTTLE_MS = 50L
        private const val RECHECK_INTERVAL_MS = 150L
        private const val RECHECK_WINDOW_MS = 2000L
        private const val POST_BACK_RECHECK_MS = 1500L
        private const val BACK_COOLDOWN_MS = 500L

        /** Class-name fragments of Firefox's rendered-web-content views; never walked. */
        private val FIREFOX_WEB_CONTENT_CLASSES = listOf("GeckoView")
    }
}
