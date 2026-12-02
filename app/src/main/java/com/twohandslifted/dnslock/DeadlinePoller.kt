package com.twohandslifted.dnslock

import android.os.SystemClock

/**
 * Re-runs [onPoll] for a key every [intervalMs] until that key's deadline passes.
 * [extend] pushes the deadline out (never pulls it in) and starts polling if idle.
 *
 * Replaces a one-shot "quiet period" recheck: accessibility events going quiet does not
 * mean a Compose tree has finished attaching its nodes, so instead of betting on a single
 * look we keep looking, at a fixed cadence, for a bounded window after the last activity.
 */
class DeadlinePoller(
    private val intervalMs: Long,
    private val onPoll: (String) -> Unit,
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val postDelayed: (Runnable, Long) -> Unit,
    private val removeCallbacks: (Runnable) -> Unit
) {
    private val deadlines = mutableMapOf<String, Long>()
    private val pending = mutableMapOf<String, Runnable>()

    fun extend(key: String, windowMs: Long) {
        val until = nowMs() + windowMs
        deadlines[key] = maxOf(deadlines[key] ?: 0L, until)
        if (!pending.containsKey(key)) schedule(key)
    }

    fun cancelAll() {
        pending.values.forEach(removeCallbacks)
        pending.clear()
        deadlines.clear()
    }

    private fun schedule(key: String) {
        val runnable = Runnable {
            pending.remove(key)
            onPoll(key)
            // onPoll may itself call extend(), which already re-scheduled.
            if (!pending.containsKey(key) && nowMs() < (deadlines[key] ?: 0L)) schedule(key)
        }
        pending[key] = runnable
        postDelayed(runnable, intervalMs)
    }
}
