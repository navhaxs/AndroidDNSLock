package com.twohandslifted.dnslock

import android.view.accessibility.AccessibilityNodeInfo

object AccessibilityNodeTextCollector {

    /**
     * @param skipSubtreeClassNameFragments nodes whose className contains any of these are
     * neither read nor descended into. Used to keep rendered web page content (e.g. Firefox's
     * GeckoView) out of the walk: it is both irrelevant to browser-UI matching and the only
     * place arbitrary page text could spoof an anchor phrase.
     * @param includeActionDescriptions also read the description of a button or other clickable control that has
     * no text.
     */
    fun collectVisibleText(
        root: AccessibilityNodeInfo?,
        maxNodes: Int = 500,
        skipSubtreeClassNameFragments: List<String> = emptyList(),
        includeActionDescriptions: Boolean = false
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

            label(className, node.text, node.contentDescription, node.isClickable, includeActionDescriptions)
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
     * The exception, when asked for, is an action control with no text: some system buttons hide
     * their label views from accessibility services, leaving only the description. One UI's are
     * Buttons; AOSP's "Clear storage" is a clickable layout.
     */
    internal fun label(
        className: CharSequence?,
        text: CharSequence?,
        contentDescription: CharSequence?,
        clickable: Boolean,
        includeActionDescriptions: Boolean
    ): CharSequence? {
        if (!text.isNullOrBlank()) return text
        val isAction = clickable || className?.toString() == BUTTON_CLASS
        if (!includeActionDescriptions || !isAction) return null
        return contentDescription?.takeUnless { it.isBlank() }
    }

    private const val BUTTON_CLASS = "android.widget.Button"
}
