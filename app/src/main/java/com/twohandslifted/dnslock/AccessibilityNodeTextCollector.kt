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

            val text = node.text
            if (!text.isNullOrBlank()) result.add(text)
            val contentDescription = node.contentDescription
            if (!contentDescription.isNullOrBlank()) result.add(contentDescription)

            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { stack.addLast(it) }
            }

            @Suppress("DEPRECATION")
            node.recycle()
        }

        return result
    }
}
