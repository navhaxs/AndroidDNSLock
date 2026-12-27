package com.twohandslifted.dnslock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * One UI's App Info and Storage buttons hide their label TextViews from accessibility services,
 * so the button node arrives with no text, only a description (captured from an S24).
 */
class NodeLabelTest {

    private val button = "android.widget.Button"

    private fun label(className: String, text: String?, description: String?, buttons: Boolean) =
        AccessibilityNodeTextCollector.label(className, text, description, buttons)

    @Test fun buttonWithoutTextIsReadByItsDescription() {
        assertEquals("Force stop", label(button, "", "Force stop", buttons = true))
        assertEquals("Clear data", label(button, null, "Clear data", buttons = true))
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
