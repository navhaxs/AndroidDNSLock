package com.twohandslifted.dnslock

import android.os.ParcelFileDescriptor
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccessibilityNodeTextCollectorTest {

    // MainActivity requests POST_NOTIFICATIONS on launch (Android 13+); without this
    // pre-grant the resulting system permission dialog steals window focus and
    // UiAutomation.rootInActiveWindow() returns permissioncontroller's tree instead of ours.
    @Before
    fun grantNotificationPermission() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val targetPackage = instrumentation.targetContext.packageName
        val pfd: ParcelFileDescriptor = instrumentation.uiAutomation
            .executeShellCommand("pm grant $targetPackage android.permission.POST_NOTIFICATIONS")
        ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
    }

    @Test
    fun collectsTextFromNestedViews() {
        val texts = collectFromView { activity ->
            val outer = LinearLayout(activity)
            outer.addView(TextView(activity).apply { text = "Alpha" })
            val inner = LinearLayout(activity)
            inner.addView(TextView(activity).apply { text = "Beta" })
            outer.addView(inner)
            outer
        }

        assertTrue(texts.any { it.contains("Alpha") })
        assertTrue(texts.any { it.contains("Beta") })
    }

    @Test
    fun contentDescriptionIsNotCollected() {
        // Some preference rows (e.g. Firefox's "DNS over HTTPS") carry a contentDescription
        // enumerating all their possible values for screen readers, even while collapsed —
        // collecting it would match a settings LIST screen that merely contains the row,
        // not just its detail screen. Only visible `text` is a reliable per-screen signal.
        val texts = collectFromView { activity ->
            val container = LinearLayout(activity)
            container.addView(
                TextView(activity).apply {
                    text = "Visible summary"
                    contentDescription = "Max Protection"
                }
            )
            container
        }

        assertTrue(texts.any { it.contains("Visible summary") })
        assertTrue(texts.none { it.contains("Max Protection") })
    }

    @Test
    fun skipsSubtreesWhoseClassNameMatches() {
        // Rendered web content (Firefox's GeckoView) must never be walked: it is where
        // arbitrary page text could spoof an anchor phrase.
        val texts = collectFromView(skipFragments = listOf("FakeGeckoView")) { activity ->
            val outer = LinearLayout(activity)
            outer.addView(TextView(activity).apply { text = "Browser chrome" })
            val web = FakeGeckoView(activity)
            web.addView(TextView(activity).apply { text = "Max Protection" })
            outer.addView(web)
            outer
        }

        assertTrue(texts.any { it.contains("Browser chrome") })
        assertTrue(texts.none { it.contains("Max Protection") })
    }

    private class FakeGeckoView(context: android.content.Context) : LinearLayout(context)

    @Test
    fun nullRootReturnsEmptyList() {
        assertTrue(AccessibilityNodeTextCollector.collectVisibleText(null).isEmpty())
    }

    @Test
    fun maxNodesBoundsTheWalk() {
        val texts = collectFromView(maxNodes = 3) { activity ->
            val container = LinearLayout(activity)
            repeat(10) { i ->
                container.addView(TextView(activity).apply { text = "Item $i" })
            }
            container
        }

        assertTrue(texts.size <= 3)
    }

    private fun collectFromView(
        maxNodes: Int = 500,
        skipFragments: List<String> = emptyList(),
        buildView: (MainActivity) -> LinearLayout
    ): List<CharSequence> {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            activity.setContentView(buildView(activity))
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        // view.createAccessibilityNodeInfo() produces an unsealed node whose getChild()
        // throws "not sealed" — real traversal needs a node fetched through the
        // accessibility IPC path, same as the production root (AccessibilityService's
        // rootInActiveWindow). UiAutomation.rootInActiveWindow is that path in a test.
        val uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val root = uiAutomation.rootInActiveWindow
        val texts = AccessibilityNodeTextCollector.collectVisibleText(root, maxNodes, skipFragments)
        scenario.close()
        return texts
    }
}
