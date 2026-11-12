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
    fun firefoxDohScreenMatchesOnAnyProtectionLevel() {
        assertTrue(DnsScreenMatcher.isFirefoxDohScreen(listOf("Increased Protection")))
        assertTrue(DnsScreenMatcher.isFirefoxDohScreen(listOf("Max Protection")))
        assertTrue(DnsScreenMatcher.isFirefoxDohScreen(listOf("Default Protection")))
    }

    @Test
    fun firefoxParentSettingsRowDoesNotMatch() {
        assertFalse(
            DnsScreenMatcher.isFirefoxDohScreen(listOf("DNS over HTTPS", "Off"))
        )
    }
}
