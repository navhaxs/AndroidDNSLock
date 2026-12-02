package com.twohandslifted.dnslock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayVisibilityTest {

    private var time = 0L
    private val v = OverlayVisibility(nowMs = { time })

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
    fun matchAfterDismissalStartsFreshEpisode() {
        time = 0L
        v.onMatch()
        time = 3000L
        v.onPoll(true) // hard timeout dismisses
        v.onMatch()
        assertTrue(v.isShowing)
        time = 5999L
        assertTrue(v.onPoll(true))
        time = 6000L
        assertFalse(v.onPoll(true))
    }

    @Test
    fun resetHidesImmediately() {
        v.onMatch()
        v.reset()
        assertFalse(v.isShowing)
        assertFalse(v.onPoll(true))
    }
}
