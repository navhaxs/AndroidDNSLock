package com.twohandslifted.dnslock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Some system action buttons hide their label TextViews from accessibility services, so the
 * control arrives with no text, only a description: One UI's App Info and Storage buttons are
 * Buttons (S24); AOSP's "Clear storage" is a clickable LinearLayout (LineageOS, S10e).
 */
class NodeLabelTest {

    private val button = "android.widget.Button"

    private fun label(
        className: String,
        text: String?,
        description: String?,
        buttons: Boolean,
        clickable: Boolean = false
    ) = AccessibilityNodeTextCollector.label(className, text, description, clickable, buttons)

    @Test fun buttonWithoutTextIsReadByItsDescription() {
        assertEquals("Force stop", label(button, "", "Force stop", buttons = true))
        assertEquals("Clear data", label(button, null, "Clear data", buttons = true))
    }

    @Test fun clickableControlWithoutTextIsReadByItsDescription() {
        assertEquals(
            "Clear storage",
            label("android.widget.LinearLayout", "", "Clear storage", buttons = true, clickable = true)
        )
        assertNull(label("android.widget.LinearLayout", "", "Clear storage", buttons = false, clickable = true))
    }

    @Test fun visibleTextWinsOverDescription() {
        assertEquals("Uninstall", label(button, "Uninstall", "Remove this app", buttons = true))
    }

    @Test fun buttonDescriptionsAreIgnoredUnlessAskedFor() {
        assertNull(label(button, "", "Force stop", buttons = false))
    }

    @Test fun otherNodesAreNeverReadByDescription() {
        // Firefox's DoH row describes every possible value while collapsed.
        assertNull(label("android.view.View", "", "Default Protection, Max Protection", buttons = true))
    }
}
