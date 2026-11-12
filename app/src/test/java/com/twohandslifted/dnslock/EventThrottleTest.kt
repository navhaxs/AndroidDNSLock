package com.twohandslifted.dnslock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventThrottleTest {

    @Test
    fun firstCallForKeyProceeds() {
        val throttle = EventThrottle(minIntervalMs = 250L, nowMs = { 0L })
        assertTrue(throttle.shouldProceed("chrome"))
    }

    @Test
    fun secondImmediateCallForSameKeyIsSuppressed() {
        var time = 0L
        val throttle = EventThrottle(minIntervalMs = 250L, nowMs = { time })
        assertTrue(throttle.shouldProceed("firefox"))
        assertFalse(throttle.shouldProceed("firefox"))
    }

    @Test
    fun callAfterIntervalElapsedProceeds() {
        var time = 0L
        val throttle = EventThrottle(minIntervalMs = 250L, nowMs = { time })
        assertTrue(throttle.shouldProceed("firefox"))
        time = 251L
        assertTrue(throttle.shouldProceed("firefox"))
    }

    @Test
    fun differentKeysAreIndependent() {
        var time = 0L
        val throttle = EventThrottle(minIntervalMs = 250L, nowMs = { time })
        assertTrue(throttle.shouldProceed("chrome"))
        assertTrue(throttle.shouldProceed("firefox"))
    }
}
