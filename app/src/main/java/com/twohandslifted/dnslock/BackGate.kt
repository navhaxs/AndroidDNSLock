package com.twohandslifted.dnslock

/**
 * Decides whether a match sends BACK. Screens that are re-checked by polling are limited to one
 * BACK per cooldown, or the event and the poll would pop two levels for one screen. A screen
 * nothing re-checks sends on every event: a swallowed BACK has no other retry.
 */
class BackGate(private val throttle: EventThrottle) {
    fun shouldSend(key: String, polled: Boolean): Boolean = !polled || throttle.shouldProceed(key)
}
