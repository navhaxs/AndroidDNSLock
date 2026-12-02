package com.twohandslifted.dnslock

import org.junit.Assert.assertEquals
import org.junit.Test

class DeadlinePollerTest {

    /** Single-threaded fake clock + scheduler: [advanceTo] runs due runnables in order. */
    private class Harness(intervalMs: Long, onPoll: (Harness, String) -> Unit = { _, _ -> }) {
        var now = 0L
        private val queue = mutableListOf<Pair<Long, Runnable>>()
        val polls = mutableListOf<Pair<Long, String>>()
        val poller = DeadlinePoller(
            intervalMs = intervalMs,
            onPoll = { key ->
                polls.add(now to key)
                onPoll(this, key)
            },
            nowMs = { now },
            postDelayed = { r, delay -> queue.add((now + delay) to r) },
            removeCallbacks = { r -> queue.removeAll { it.second === r } }
        )

        fun advanceTo(target: Long) {
            while (true) {
                val next = queue.minByOrNull { it.first }?.takeIf { it.first <= target } ?: break
                queue.remove(next)
                now = next.first
                next.second.run()
            }
            now = target
        }
    }

    @Test
    fun pollsAtIntervalUntilDeadline() {
        val h = Harness(intervalMs = 100L)
        h.poller.extend("firefox", windowMs = 350L)
        h.advanceTo(1000L)
        assertEquals(listOf(100L, 200L, 300L, 400L), h.polls.map { it.first })
    }

    @Test
    fun extendWhilePollingDoesNotDoubleSchedule() {
        val h = Harness(intervalMs = 100L)
        h.poller.extend("firefox", windowMs = 250L)
        h.advanceTo(150L)
        h.poller.extend("firefox", windowMs = 250L) // deadline -> 400
        h.advanceTo(1000L)
        assertEquals(listOf(100L, 200L, 300L, 400L), h.polls.map { it.first })
    }

    @Test
    fun extendNeverShortensDeadline() {
        val h = Harness(intervalMs = 100L)
        h.poller.extend("firefox", windowMs = 500L)
        h.poller.extend("firefox", windowMs = 50L)
        h.advanceTo(1000L)
        assertEquals(5, h.polls.size)
    }

    @Test
    fun extendFromInsidePollKeepsSingleChain() {
        val h = Harness(intervalMs = 100L) { harness, key ->
            if (harness.now == 100L) harness.poller.extend(key, windowMs = 300L) // deadline -> 400
        }
        h.poller.extend("firefox", windowMs = 150L)
        h.advanceTo(1000L)
        assertEquals(listOf(100L, 200L, 300L, 400L), h.polls.map { it.first })
    }

    @Test
    fun keysAreIndependent() {
        val h = Harness(intervalMs = 100L)
        h.poller.extend("chrome", windowMs = 150L)
        h.poller.extend("firefox", windowMs = 350L)
        h.advanceTo(1000L)
        assertEquals(2, h.polls.count { it.second == "chrome" })
        assertEquals(4, h.polls.count { it.second == "firefox" })
    }

    @Test
    fun cancelAllStopsPollingAndAllowsRestart() {
        val h = Harness(intervalMs = 100L)
        h.poller.extend("firefox", windowMs = 1000L)
        h.advanceTo(150L)
        h.poller.cancelAll()
        h.advanceTo(1000L)
        assertEquals(1, h.polls.size)

        h.poller.extend("firefox", windowMs = 150L)
        h.advanceTo(2000L)
        assertEquals(3, h.polls.size)
    }
}
