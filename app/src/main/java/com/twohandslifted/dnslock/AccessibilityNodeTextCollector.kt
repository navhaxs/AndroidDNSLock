package com.twohandslifted.dnslock

import android.view.accessibility.AccessibilityNodeInfo

object AccessibilityNodeTextCollector {

    /**
     * @param skipSubtreeClassNameFragments nodes whose className contains any of these are
     * neither read nor descended into. Used to keep rendered web page content (e.g. Firefox's
     * GeckoView) out of the walk: it is both irrelevant to browser-UI matching and the only
     * place arbitrary page text could spoof an anchor phrase.
     * @param includeButtonDescriptions also read the description of a button that has no text.
     */
    fun collectVisibleText(
        root: AccessibilityNodeInfo?,
        maxNodes: Int = 500,
        skipSubtreeClassNameFragments: List<String> = emptyList(),
        includeButtonDescriptions: Boolean = false
    ): List<CharSequence> {
        if (root == null) return emptyList()

        val result = mutableListOf<CharSequence>()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var visited = 0

        while (stack.isNotEmpty() && visited < maxNodes) {
            val node = stack.removeLast()
            visited++

            val className = node.className?.toString()
            if (className != null && skipSubtreeClassNameFragments.any { className.contains(it) }) {
                @Suppress("DEPRECATION")
                node.recycle()
                continue
            }

            label(className, node.text, node.contentDescription, includeButtonDescriptions)
                ?.let { result.add(it) }

            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { stack.addLast(it) }
            }

            @Suppress("DEPRECATION")
            node.recycle()
        }

        return result
    }

    /**
     * What one node says on screen, normally its visible text.
     *
     * contentDescription is deliberately not read in general: some preference rows (e.g.
     * Firefox's "DNS over HTTPS") attach one enumerating every possible value for screen
     * readers, even while collapsed, which would match any screen that merely contains the row.
     * The exception is a button with no text, when asked for: One UI's App Info and Storage
     * buttons hide their label views from accessibility services, leaving only the description.
     */
    internal fun label(
        className: CharSequence?,
        text: CharSequence?,
        contentDescription: CharSequence?,
        includeButtonDescriptions: Boolean
    ): CharSequence? {
        if (!text.isNullOrBlank()) return text
        if (!includeButtonDescriptions || className?.toString() != BUTTON_CLASS) return null
        return contentDescription?.takeUnless { it.isBlank() }
    }

    private const val BUTTON_CLASS = "android.widget.Button"
}
