package com.twohandslifted.dnslock

import android.view.accessibility.AccessibilityNodeInfo

object AccessibilityNodeTextCollector {

    fun collectVisibleText(root: AccessibilityNodeInfo?, maxNodes: Int = 500): List<CharSequence> {
        if (root == null) return emptyList()

        val result = mutableListOf<CharSequence>()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var visited = 0

        while (stack.isNotEmpty() && visited < maxNodes) {
            val node = stack.removeLast()
            visited++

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
