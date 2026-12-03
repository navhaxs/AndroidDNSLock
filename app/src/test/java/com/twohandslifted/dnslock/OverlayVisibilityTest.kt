package com.twohandslifted.dnslock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayVisibilityTest {

    private var time = 0L
    // minShowMs = 0 so the pre-existing dismissal/timeout tests isolate their own rule.
    private val v = OverlayVisibility(minShowMs = 0L, nowMs = { time })

    @Test
    fun notShowingInitially() {
        assertFalse(v.isShowing)
    }

    @Test
    fun onMatchStartsShowing() {
        v.onMatch()
        assertTrue(v.isShowing)
    }

    @Test
    fun pollWhileNotShowingReturnsFalse() {
        assertFalse(v.onPoll(false))
        assertFalse(v.onPoll(true))
    }

    @Test
    fun oneCleanPollKeepsShowing() {
        v.onMatch()
        assertTrue(v.onPoll(false))
        assertTrue(v.isShowing)
    }

    @Test
    fun twoConsecutiveCleanPollsDismiss() {
        v.onMatch()
        v.onPoll(false)
        assertFalse(v.onPoll(false))
        assertFalse(v.isShowing)
    }

    @Test
    fun matchedPollResetsCleanCount() {
        v.onMatch()
        v.onPoll(false)
        v.onPoll(true)
        assertTrue(v.onPoll(false))
        assertFalse(v.onPoll(false))
    }

    @Test
    fun hardTimeoutDismissesEvenIfStillMatched() {
        time = 0L
        v.onMatch()
        time = 2999L
        assertTrue(v.onPoll(true))
        time = 3000L
        assertFalse(v.onPoll(true))
        assertFalse(v.isShowing)
    }

    @Test
    fun onMatchWhileShowingDoesNotExtendTimeout() {
        time = 0L
        v.onMatch()
        time = 2000L
        v.onMatch()
        time = 3000L
        assertFalse(v.onPoll(true))
    }

    @Test
    fun onMatchWhileShowingResetsCleanCount() {
        v.onMatch()
        v.onPoll(false)
        v.onMatch()
        assertTrue(v.onPoll(false))
    }

    @Test
    fun matchAfterCleanDismissalStartsFreshEpisode() {
        v.onMatch()
        time = 100L
        v.onPoll(false)
        time = 200L
        v.onPoll(false) // clean dismissal (minShowMs = 0)
        time = 3000L
        assertTrue(v.onMatch())
        assertTrue(v.isShowing)
        time = 5999L
        assertTrue(v.onPoll(true))
        time = 6000L
        assertFalse(v.onPoll(true)) // fresh 3s timeout from the new episode
    }

    // --- Hard-timeout dismissal must stick while the screen keeps matching ---------------

    private fun timeOutWhileStillMatched() {
        time = 0L
        v.onMatch()
        time = 3000L
        v.onPoll(true) // hard timeout dismisses
    }

    @Test
    fun timeoutDismissalSuppressesImmediateRematch() {
        timeOutWhileStillMatched()
        assertFalse(v.onMatch()) // same poll falls through to a match: must not re-show
        assertFalse(v.isShowing)
    }

    @Test
    fun suppressionPersistsWhileScreenStillMatches() {
        timeOutWhileStillMatched()
        repeat(5) {
            time += 150L
            assertFalse(v.onPoll(true))
            assertFalse(v.onMatch())
        }
    }

    @Test
    fun cleanPollAfterTimeoutLiftsSuppression() {
        timeOutWhileStillMatched()
        time += 150L
        v.onPoll(false) // screen is finally gone
        assertTrue(v.onMatch())
        assertTrue(v.isShowing)
    }

    @Test
    fun cleanDismissalDoesNotSuppress() {
        v.onMatch()
        v.onPoll(false)
        v.onPoll(false) // dismissed by clean polls, not by timeout
        assertTrue(v.onMatch())
    }

    @Test
    fun resetClearsSuppression() {
        timeOutWhileStillMatched()
        v.reset()
        assertTrue(v.onMatch())
    }

    @Test
    fun resetHidesImmediately() {
        v.onMatch()
        v.reset()
        assertFalse(v.isShowing)
        assertFalse(v.onPoll(true))
    }

    @Test
    fun cleanPollsDoNotDismissBeforeMinimumDisplayTime() {
        val withMin = OverlayVisibility(minShowMs = 1000L, nowMs = { time })
        time = 0L
        withMin.onMatch()
        time = 100L
        withMin.onPoll(false)
        time = 200L
        assertTrue(withMin.onPoll(false)) // two clean polls, but too early
        assertTrue(withMin.isShowing)
    }

    @Test
    fun dismissesOnFirstCleanPollAfterMinimumDisplayTime() {
        val withMin = OverlayVisibility(minShowMs = 1000L, nowMs = { time })
        time = 0L
        withMin.onMatch()
        time = 100L
        withMin.onPoll(false)
        time = 200L
        withMin.onPoll(false)
        time = 999L
        assertTrue(withMin.onPoll(false))
        time = 1000L
        assertFalse(withMin.onPoll(false))
        assertFalse(withMin.isShowing)
    }

    @Test
    fun matchedPollAfterMinimumStillResetsCleanStreak() {
        val withMin = OverlayVisibility(minShowMs = 1000L, nowMs = { time })
        time = 0L
        withMin.onMatch()
        time = 1000L
        withMin.onPoll(false)
        withMin.onPoll(true)
        assertTrue(withMin.onPoll(false)) // streak restarted, one clean poll is not enough
    }

    @Test
    fun defaultMinimumDisplayTimeIsOneSecond() {
        val defaults = OverlayVisibility(nowMs = { time })
        time = 0L
        defaults.onMatch()
        time = 999L
        defaults.onPoll(false)
        assertTrue(defaults.onPoll(false))
        time = 1000L
        assertFalse(defaults.onPoll(false))
    }
}
