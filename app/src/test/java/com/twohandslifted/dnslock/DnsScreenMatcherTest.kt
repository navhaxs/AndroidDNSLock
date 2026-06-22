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
}
