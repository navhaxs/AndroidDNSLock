package com.twohandslifted.dnslock

import android.view.accessibility.AccessibilityNodeInfo

object AccessibilityNodeTextCollector {

    /**
     * @param skipSubtreeClassNameFragments nodes whose className contains any of these are
     * neither read nor descended into. Used to keep rendered web page content (e.g. Firefox's
     * GeckoView) out of the walk: it is both irrelevant to browser-UI matching and the only
     * place arbitrary page text could spoof an anchor phrase.
     */
    fun collectVisibleText(
        root: AccessibilityNodeInfo?,
        maxNodes: Int = 500,
        skipSubtreeClassNameFragments: List<String> = emptyList()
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

            // contentDescription is deliberately not collected: some preference rows
            // (e.g. Firefox's "DNS over HTTPS") attach a contentDescription enumerating
            // every possible value for screen readers, even while collapsed — collecting
            // it would match any screen that merely contains the row, not just its detail
            // screen. Only visible `text` is a reliable per-screen signal.
            val text = node.text
            if (!text.isNullOrBlank()) result.add(text)

            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { stack.addLast(it) }
            }

            @Suppress("DEPRECATION")
            node.recycle()
        }

        return result
    }
}
