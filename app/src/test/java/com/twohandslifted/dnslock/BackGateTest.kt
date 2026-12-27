package com.twohandslifted.dnslock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackGateTest {

    private var now = 0L
    private val gate = BackGate(EventThrottle(500L) { now })
    private val settings = "com.android.settings"

    @Test fun polledScreenGetsOneBackPerCooldown() {
        assertTrue(gate.shouldSend(settings, polled = true))
        assertFalse(gate.shouldSend(settings, polled = true))
        now = 500L
        assertTrue(gate.shouldSend(settings, polled = true))
    }

    @Test fun unpolledScreenGetsBackOnEveryEvent() {
        // Nothing re-checks it, so a swallowed BACK can only be retried by the next event.
        assertTrue(gate.shouldSend(settings, polled = false))
        assertTrue(gate.shouldSend(settings, polled = false))
    }

    @Test fun unpolledBackDoesNotUseUpThePolledCooldown() {
        gate.shouldSend(settings, polled = false)
        assertTrue(gate.shouldSend(settings, polled = true))
    }
}
