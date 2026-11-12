package com.twohandslifted.dnslock

import android.os.SystemClock

class EventThrottle(
    private val minIntervalMs: Long,
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() }
) {
    private val lastProceedMs = mutableMapOf<String, Long>()

    fun shouldProceed(key: String): Boolean {
        val now = nowMs()
        val last = lastProceedMs[key]
        val proceed = last == null || now - last >= minIntervalMs
        if (proceed) lastProceedMs[key] = now
        return proceed
    }
}
