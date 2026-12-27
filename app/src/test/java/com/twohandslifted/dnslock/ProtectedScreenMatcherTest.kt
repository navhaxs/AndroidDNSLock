package com.twohandslifted.dnslock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixture texts are the ones captured from an S24; see the uninstall guard design doc. */
class ProtectedScreenMatcherTest {

    private val label = "DNS Lock"
    private val description = "Keeps DNS settings locked while protection is on."
    private val settings = "com.android.settings"
    private val installer = "com.google.android.packageinstaller"

    private fun matches(packageName: String, vararg texts: String) =
        ProtectedScreenMatcher.isProtectedScreen(packageName, texts.toList(), label, description)

    @Test fun ownAppInfoMatches() {
        assertTrue(matches(settings, "App info", "DNS Lock", "Installed", "Open", "Uninstall", "Force stop"))
    }

    @Test fun otherAppInfoDoesNotMatch() {
        assertFalse(matches(settings, "App info", "Maps", "Uninstall", "Force stop"))
    }

    @Test fun similarlyNamedAppDoesNotMatch() {
        assertFalse(matches(settings, "DNS Locker", "Uninstall", "Force stop"))
        assertFalse(matches(installer, "Uninstall this app?", "DNS Locker", "Cancel", "Uninstall"))
    }

    @Test fun appListWithUninstallProseDoesNotMatch() {
        assertFalse(matches(settings, "Apps", "DNS Lock", "Uninstall apps you no longer use"))
    }

    @Test fun ownAccessibilityPageMatches() {
        assertTrue(matches(settings, "DNS Lock", "Off", "DNS Lock shortcut", "App info", description))
    }

    @Test fun accessibilityListDoesNotMatch() {
        assertFalse(matches(settings, "Installed apps", "Bitwarden", "DNS Lock", "Tasker"))
    }

    @Test fun ownUninstallPromptMatches() {
        assertTrue(matches(installer, "Uninstall this app?", "DNS Lock", "Cancel", "Uninstall"))
    }

    @Test fun ownUpdatePromptDoesNotMatch() {
        assertFalse(matches(installer, "DNS Lock", "Do you want to update this app?", "Cancel", "Update"))
    }

    @Test fun unwatchedPackageNeverMatches() {
        assertFalse(matches("com.example.other", "DNS Lock", "Uninstall", "Force stop", description))
    }
}
