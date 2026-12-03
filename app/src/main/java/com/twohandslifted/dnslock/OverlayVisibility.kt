package com.twohandslifted.dnslock

import android.os.SystemClock

/**
 * Decides when the lock overlay stays up. An "episode" starts on the first match and ends
 * after [cleanPollsToDismiss] consecutive polls that no longer match — but never sooner than
 * [minShowMs] after it started, so a fast BACK can't turn the overlay into an unreadable
 * flash — or [hardTimeoutMs] after it started, whichever comes first, so the overlay can
 * never trap the user even if detection keeps matching (e.g. a persistent false positive).
 *
 * A hard-timeout dismissal while the screen still matches *suppresses* new episodes until a
 * poll sees the screen gone. Without that, the same poll that timed the overlay out would fall
 * through to a match and immediately start a new episode, so the "hard" timeout would only
 * restart its own timer.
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
    private var suppressed = false

    /** @return true if the overlay should be showing after this match (false while suppressed). */
    fun onMatch(): Boolean {
        if (suppressed) return false
        if (isShowing) {
            // Same episode: reset the clean streak but never extend the hard timeout.
            cleanPolls = 0
            return true
        }
        isShowing = true
        shownAtMs = nowMs()
        cleanPolls = 0
        return true
    }

    /** @return true if the overlay should remain visible after this poll. */
    fun onPoll(screenStillMatched: Boolean): Boolean {
        if (!isShowing) {
            // Screen finally gone: a later match is a genuinely new visit.
            if (suppressed && !screenStillMatched) suppressed = false
            return false
        }
        cleanPolls = if (screenStillMatched) 0 else cleanPolls + 1
        val shownForMs = nowMs() - shownAtMs
        val cleanLongEnough = cleanPolls >= cleanPollsToDismiss && shownForMs >= minShowMs
        val timedOut = shownForMs >= hardTimeoutMs
        if (cleanLongEnough || timedOut) {
            isShowing = false
            suppressed = timedOut && screenStillMatched
        }
        return isShowing
    }

    fun reset() {
        isShowing = false
        suppressed = false
        cleanPolls = 0
    }
}
