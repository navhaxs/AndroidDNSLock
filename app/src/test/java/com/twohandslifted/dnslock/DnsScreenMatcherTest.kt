package com.twohandslifted.dnslock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsScreenMatcherTest {

    @Test
    fun pixelClassMatchesWithoutTextGuard() {
        assertTrue(
            DnsScreenMatcher.isDnsScreen(
                "com.android.settings.network.PrivateDnsModeDialogPreference",
                emptyList()
            )
        )
    }

    @Test
    fun samsungClassMatchesWithTextGuard() {
        assertTrue(
            DnsScreenMatcher.isDnsScreen(
                "com.android.settings.NetworkingSettingsActivity",
                listOf("Private DNS")
            )
        )
    }

    @Test
    fun samsungClassWithoutTextGuardDoesNotMatch() {
        assertFalse(
            DnsScreenMatcher.isDnsScreen(
                "com.android.settings.NetworkingSettingsActivity",
                listOf("Wi-Fi Calling")
            )
        )
    }

    @Test
    fun samsungClassWithPrivateDnsTextInUnrelatedContextDoesNotFallThrough() {
        // Samsung class present but text guard fails → must return false, not fall through to fallback
        assertFalse(
            DnsScreenMatcher.isDnsScreen(
                "com.android.settings.NetworkingSettingsActivity",
                listOf("Wi-Fi Calling")  // no "Private DNS" text
            )
        )
    }

    @Test
    fun fallbackTextMatchOnUnknownClass() {
        assertTrue(
            DnsScreenMatcher.isDnsScreen(
                "com.android.settings.UnknownOemActivity",
                listOf("Private DNS")
            )
        )
    }

    @Test
    fun nullClassWithNoTextDoesNotMatch() {
        assertFalse(DnsScreenMatcher.isDnsScreen(null, emptyList()))
    }

    @Test
    fun unrelatedScreenDoesNotMatch() {
        assertFalse(
            DnsScreenMatcher.isDnsScreen(
                "com.android.settings.WifiSettingsActivity",
                listOf("Wi-Fi")
            )
        )
    }

    @Test
    fun chromeSecureDnsScreenMatchesOnCurrentProviderOption() {
        assertTrue(
            DnsScreenMatcher.isChromeSecureDnsScreen(
                listOf("Use secure DNS", "Use your current service provider", "Secure DNS may not be available all the time")
            )
        )
    }

    @Test
    fun chromeSecureDnsScreenMatchesOnChooseAnotherProviderOption() {
        assertTrue(
            DnsScreenMatcher.isChromeSecureDnsScreen(listOf("Choose another provider"))
        )
    }

    @Test
    fun chromeParentPrivacyRowDoesNotMatch() {
        assertFalse(
            DnsScreenMatcher.isChromeSecureDnsScreen(listOf("Use secure DNS", "Automatic"))
        )
    }

    @Test
    fun firefoxDohDetailScreenMatchesWhenMultipleProtectionLevelsVisible() {
        // The real "DNS over HTTPS" detail screen shows all protection levels at once
        // as a radio group — requiring >=2 distinct anchors is what tells it apart from
        // the parent list row, which shows only the one currently-selected value.
        assertTrue(
            DnsScreenMatcher.isFirefoxDohScreen(
                listOf("Off", "Default Protection", "Increased Protection", "Max Protection")
            )
        )
    }

    @Test
    fun firefoxParentSettingsRowDoesNotMatch() {
        assertFalse(
            DnsScreenMatcher.isFirefoxDohScreen(listOf("DNS over HTTPS", "Off"))
        )
    }

    @Test
    fun firefoxParentRowWithDefaultSummaryDoesNotMatch() {
        // Firefox's DoH row summary reads "Default Protection" even on an untouched
        // install (that is the actual default level) — a single anchor visible on the
        // parent Settings list must not be mistaken for the detail screen, or the lock
        // blocks the user from ever reaching the rest of Settings.
        assertFalse(
            DnsScreenMatcher.isFirefoxDohScreen(listOf("DNS over HTTPS", "Default Protection"))
        )
    }

    @Test
    fun chromeSettingsActivityClassIsRecognised() {
        assertTrue(
            DnsScreenMatcher.isChromeSettingsActivity(
                "org.chromium.chrome.browser.settings.SettingsActivity"
            )
        )
    }

    @Test
    fun chromeTabbedActivityIsNotSettings() {
        assertFalse(
            DnsScreenMatcher.isChromeSettingsActivity(
                "org.chromium.chrome.browser.ChromeTabbedActivity"
            )
        )
    }

    @Test
    fun chromeSettingsPaneContainerIsRecognisedAsSettings() {
        // Navigating between Chrome settings sub-screens (e.g. Privacy and security ->
        // Use secure DNS) reports this generic container class on STATE_CHANGED, not
        // SettingsActivity — only the very first entry into Settings reports that.
        assertTrue(
            DnsScreenMatcher.isChromeSettingsActivity(
                "androidx.slidingpanelayout.widget.SlidingPaneLayout"
            )
        )
    }

    @Test
    fun nullClassNameIsNotChromeSettings() {
        assertFalse(DnsScreenMatcher.isChromeSettingsActivity(null))
    }

    @Test
    fun firefoxMatchesWithJustTwoOfTheAnchors() {
        // Compose may have attached only part of the radio group when we look.
        assertTrue(
            DnsScreenMatcher.isFirefoxDohScreen(listOf("Increased Protection", "Max Protection"))
        )
    }

    @Test
    fun firefoxDuplicateSingleAnchorDoesNotMatch() {
        // Same anchor twice is still one distinct anchor.
        assertFalse(
            DnsScreenMatcher.isFirefoxDohScreen(listOf("Default Protection", "Default Protection"))
        )
    }

    @Test
    fun firefoxMatchesWhenAnchorsAreInsideLongerMergedRowText() {
        // Compose merges a radio row's children into one node's text.
        assertTrue(
            DnsScreenMatcher.isFirefoxDohScreen(
                listOf(
                    "Default Protection, Firefox decides when to use secure DNS",
                    "Increased Protection, Choose your trusted provider"
                )
            )
        )
    }
}
