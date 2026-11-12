package com.twohandslifted.dnslock

object DnsScreenMatcher {

    private const val PIXEL_CLASS_FRAGMENT = "PrivateDnsModeDialogPreference"
    private const val SAMSUNG_CLASS_FRAGMENT = "NetworkingSettingsActivity"
    private const val DNS_TEXT = "Private DNS"

    private val CHROME_SECURE_DNS_ANCHORS = listOf(
        "Use your current service provider",
        "Choose another provider"
    )
    private val FIREFOX_DOH_ANCHORS = listOf(
        "Default Protection",
        "Increased Protection",
        "Max Protection"
    )

    private const val CHROME_SETTINGS_ACTIVITY = "org.chromium.chrome.browser.settings.SettingsActivity"
    private const val CHROME_SETTINGS_PANE_CONTAINER = "androidx.slidingpanelayout.widget.SlidingPaneLayout"
    private const val FIREFOX_SETTINGS_TITLE = "Settings"

    fun isDnsScreen(className: String?, textList: List<CharSequence>): Boolean {
        // Stock Android / Pixel: class name alone is sufficient
        if (className != null && className.contains(PIXEL_CLASS_FRAGMENT)) return true
        // Samsung: broad class needs text guard to avoid false-positives
        if (className != null && className.contains(SAMSUNG_CLASS_FRAGMENT)) {
            return textList.any { it.contains(DNS_TEXT) }
        }
        // Fallback: unknown OEM, text-only match
        // Safe because service is scoped to com.android.settings only
        if (textList.any { it.contains(DNS_TEXT) }) return true
        return false
    }

    fun isChromeSecureDnsScreen(texts: List<CharSequence>): Boolean =
        CHROME_SECURE_DNS_ANCHORS.any { anchor -> texts.any { it.contains(anchor) } }

    /**
     * The real "DNS over HTTPS" detail screen renders all protection levels at once as
     * a radio group, so >=2 distinct anchors visible together is the signal. A single
     * anchor is not enough: the parent Settings list row's summary shows only the one
     * currently-selected value, and that value is "Default Protection" even on an
     * untouched install — matching on any single anchor would block the user from ever
     * reaching the rest of Settings.
     */
    fun isFirefoxDohScreen(texts: List<CharSequence>): Boolean =
        FIREFOX_DOH_ANCHORS.count { anchor -> texts.any { it.contains(anchor) } } >= 2

    /**
     * True when a Chrome window-state-changed event's class name indicates its settings
     * surface — either the one Activity used for first entry into Settings, or the
     * generic fragment-pane container Chrome reuses for every sub-screen navigated to
     * from there (e.g. Privacy and security -> Use secure DNS report this container
     * class, not SettingsActivity, on each further navigation). Never true for Chrome's
     * normal browsing UI (e.g. ChromeTabbedActivity) — the signal used to gate node-tree
     * reads to Chrome's settings surface so ordinary web page content is never walked.
     */
    fun isChromeSettingsActivity(className: String?): Boolean =
        className == CHROME_SETTINGS_ACTIVITY || className == CHROME_SETTINGS_PANE_CONTAINER

    /**
     * True only when a Firefox window-state-changed event's title is exactly "Settings"
     * (Firefox uses one Activity for everything, so this title is the only signal that
     * distinguishes its settings surface from ordinary browsing).
     */
    fun isFirefoxSettingsSurface(texts: List<CharSequence>): Boolean =
        texts.any { it.contentEquals(FIREFOX_SETTINGS_TITLE) }
}
