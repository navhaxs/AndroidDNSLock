package com.twohandslifted.dnslock

import android.os.SystemClock

/**
 * Decides when the lock overlay stays up. An "episode" starts on the first match and ends
 * after [cleanPollsToDismiss] consecutive polls that no longer match — but never sooner than
 * [minShowMs] after it started, so a fast BACK can't turn the overlay into an unreadable
 * flash — or [hardTimeoutMs] after it started, whichever comes first, so the overlay can
 * never trap the user even if detection keeps matching (e.g. a persistent false positive).
 */
class OverlayVisibility(
    private val cleanPollsToDismiss: Int = 2,
    private val minShowMs: Long = 1000L,
    private val hardTimeoutMs: Long = 3000L,
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() }
) {
    var isShowing: Boolean = false
        private set
    private var shownAtMs = 0L
    private var cleanPolls = 0

    fun onMatch() {
        if (isShowing) {
            // Same episode: reset the clean streak but never extend the hard timeout.
            cleanPolls = 0
            return
        }
        isShowing = true
        shownAtMs = nowMs()
        cleanPolls = 0
    }

    /** @return true if the overlay should remain visible after this poll. */
    fun onPoll(screenStillMatched: Boolean): Boolean {
        if (!isShowing) return false
        cleanPolls = if (screenStillMatched) 0 else cleanPolls + 1
        val shownForMs = nowMs() - shownAtMs
        val cleanLongEnough = cleanPolls >= cleanPollsToDismiss && shownForMs >= minShowMs
        if (cleanLongEnough || shownForMs >= hardTimeoutMs) {
            isShowing = false
        }
        return isShowing
    }

    fun reset() {
        isShowing = false
        cleanPolls = 0
    }
}
