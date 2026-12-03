# Lock Overlay — Design (short)

**Date:** 2026-12-03
**Project:** `com.twohandslifted.dnslock`
**Status:** Implemented (Firefox verified on-device via logcat; see Device verification)
**Size:** Small change

## Intent and why

Browser DNS screen blocking (Chrome "Use secure DNS", Firefox "DNS over HTTPS") is reactive: the service detects the screen *after* it is showing, then sends BACK and re-checks. Between arrival and BACK landing the user can tap a radio option. An overlay that covers the screen and swallows touches from the moment of a match until the screen is confirmed gone closes that window and makes the whole mechanism more robust against detection latency and a swallowed BACK.

## Goals

- On a Chrome or Firefox DNS-screen match, immediately show a full-screen translucent (80% black) overlay reading "DNS settings are locked" that consumes all touches.
- Keep it up until polls confirm the DNS screen is gone, then remove it — but never for less than a minimum of 1000ms, so a fast BACK can't leave an unreadable flash (added after first device test, at user request).
- Never trap the user: hard timeout, and removal on unlock / service teardown.

## Non-goals

- Styling beyond plain text on a translucent background (explicitly requested).
- The system Settings → Private DNS path (matches on a single state-changed event, has no tree walk to confirm dismissal; follow-up if wanted).
- Blocking system gestures / nav bar / Home / Recents (an accessibility overlay cannot; if the user leaves, detection re-fires on return).

## Anti-goals

- Overlay appearing during ordinary browsing or other Settings screens.
- Overlay that can persist when detection stops working or the lock is turned off.

## Constraints

- No new permission: use `TYPE_ACCESSIBILITY_OVERLAY` added via `WindowManager` from the service. minSdk 24 / targetSdk 36.
- Overlay must be non-focusable (`FLAG_NOT_FOCUSABLE`) so it does not steal window focus or the IME, and so `rootInActiveWindow` still resolves to the browser (dismissal depends on this — verify on device).
- All view operations on the main thread (the service's handler already is).
- Reuses existing `DeadlinePoller` and `browserShowsDnsScreen`.

## Approaches considered

1. **Service-owned `TYPE_ACCESSIBILITY_OVERLAY` window (chosen).** No permission, reuses poller, simplest. Trade-off: a false-positive match briefly flashes the overlay.
2. Overlay persistent for the whole time the browser is in Settings. Most robust against missed detection but blocks every legitimate Settings screen; defeats the app's purpose.
3. Launch a "locked" Activity over the browser. Slower, clutters recents, background-launch restrictions on Android 10+; no advantage.
4. `SYSTEM_ALERT_WINDOW` overlay. Needs a manual permission grant and is subject to untrusted-touch rules; no advantage.

## Design

**`OverlayVisibility`** (pure Kotlin, JVM-unit-tested, injected clock): owns the show/hide decision.
- `onMatch()` → marks showing, records show time, resets clean-poll count.
- `onPoll(screenStillMatched: Boolean)` → while showing: matched resets the clean count; unmatched increments it. Returns whether the overlay should remain visible: hidden once `cleanPollsToDismiss` (2) consecutive clean polls **and** at least `minShowMs` (1000) since show, or unconditionally once `hardTimeoutMs` (3000) since show.
- **Suppression after a hard timeout** (added from final review): if the hard timeout dismisses the overlay while the screen *still matches*, new episodes are suppressed (`onMatch()` returns false) until a poll sees the screen gone. Otherwise the same poll that timed out would fall through to a match and instantly re-add the overlay, so the timeout would only restart its own timer. BACK keeps being sent as before. Clean dismissals never suppress.
- `reset()` → hide unconditionally and clear suppression (unlock, destroy).

**`LockOverlay`** (thin Android wrapper): `show()` / `hide()`, idempotent. One full-screen `TextView` (80% black via alpha 204, white centred text from `strings.xml`, `isClickable = true`), `TYPE_ACCESSIBILITY_OVERLAY`, `FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN`, `PixelFormat.TRANSLUCENT`, `MATCH_PARENT`. Verified on device, not unit-tested.

**`DnsLockAccessibilityService`:**
- `blockWithBack` (browser packages only): call `overlayVisibility.onMatch()`, `lockOverlay.show()`, extend the poller to cover the hard timeout, *then* `performBack()` (BACK still cooldown-limited as today).
- `pollBrowser`: if the overlay is showing, feed `onPoll(browserShowsDnsScreen(pkg))`; hide when it says so. A poll while unlocked also hides it. An inactive/other-app window counts as "clean".
- `onDestroy` and lock-off (pref listener) call `reset()` + `hide()`.

## Left to the builder

Exact constants (clean-poll count, timeout), exact window flags/gravity for full coverage including the status bar, string resource name, file layout, test names.

## Risks to verify on the S24

- `rootInActiveWindow` still returns the browser (not our overlay) while the overlay is up; if not, dismissal fires early and the overlay needs `FLAG_NOT_TOUCH_MODAL`/window-type adjustments.
- Overlay covers the status bar and gesture-nav area adequately; Samsung One UI does not draw over it.

## Device verification (Galaxy S24, One UI, Firefox 159)

Verified from logcat of a real test session (temporary `diag:` logging, since removed):

- Overlay adds and removes cleanly: no `show failed` / `hide failed`, no crashes.
- **Risk 1 retired.** `rootInActiveWindow` stayed the Firefox window (same window id, 0 "root not browser" skips) while the overlay was up; the overlay does not become the active window, so dismissal does not fire early.
- BACK returned success on every attempt and the DNS screen left within 48–312ms (median 83ms). That gap is the exposure window the overlay covers.
- Overlay shown 0.97–1.11s with the 1000ms minimum (0.28–0.86s before the minimum was added, which was the "flash too short" complaint).
- Repeated show/hide bursts spaced ~0.5s apart were the tester tapping back into DNS over HTTPS after each dismissal, bounced each time — inferred from timing (BACK only goes up one level; nothing navigates forward on its own), not proven by the log.
- Minor: the first overlay of a session appears ~126ms after the match (first `addView`), later ones ~20ms. Pre-building the view in `onServiceConnected` would remove this; not done.

Not captured in logs (not claimed as verified): Chrome path, the Mozilla support-page spoof check, turning the lock off while the overlay is up, and status-bar coverage.
