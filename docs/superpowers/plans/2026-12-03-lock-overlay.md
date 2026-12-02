# Lock Overlay Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Cover Chrome/Firefox DNS screens with a touch-swallowing "DNS settings are locked" overlay from the moment of a match until the screen is confirmed gone.

**Architecture:** A pure-Kotlin `OverlayVisibility` state machine decides show/hide (clean-poll count + hard timeout). A thin `LockOverlay` wraps a single `TYPE_ACCESSIBILITY_OVERLAY` view. `DnsLockAccessibilityService` shows the overlay on a browser match (before BACK) and feeds each existing poll result into the state machine.

**Tech Stack:** Kotlin, Android `AccessibilityService` + `WindowManager`, JUnit4 (JVM unit tests), adb for on-device verification.

**Spec:** `docs/superpowers/specs/2026-12-03-lock-overlay-design.md` (builds on `docs/superpowers/specs/2026-11-12-browser-dns-lock-design.md`, finding 7)

## Global Constraints

- minSdk 24 / targetSdk 36; **no new permission** (no `SYSTEM_ALERT_WINDOW`).
- Window type `TYPE_ACCESSIBILITY_OVERLAY`, flags include `FLAG_NOT_FOCUSABLE`; view is clickable so it consumes touches.
- Text exactly: `DNS settings are locked`, from a string resource. Plain: translucent black background (alpha 204 of 255; changed from opaque at user request), white centred text, no other styling.
- Dismissal: `cleanPollsToDismiss = 2` consecutive clean polls, `hardTimeoutMs = 3000` from first show.
- Chrome and Firefox only. The `com.android.settings` path is untouched.
- Commit messages: conventional-commit style, ending with `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>`.

## Review Focus

1. Overlay must never persist past the hard timeout, even if every poll still matches (stuck detection / persistent false positive) — pinned in Task 1.
2. A re-match after dismissal starts a fresh episode with a fresh timeout — pinned in Task 1.
3. Unlocking (or service teardown) while the overlay is up must remove it immediately — `reset()` pinned in Task 1; wiring in Task 3.
4. A failure adding or removing the overlay window must not crash the service or stop BACK from being sent — Task 2 (swallow + log) and Task 3 (show happens before BACK; BACK unconditional).
5. User leaving the browser / Chrome gate closing mid-overlay counts as "clean" so the overlay dismisses — Task 3 (`matched = isGateOpen && browserShowsDnsScreen`).

---

### Task 1: `OverlayVisibility` state machine

**Files:**
- Create: `app/src/main/java/com/twohandslifted/dnslock/OverlayVisibility.kt`
- Test: `app/src/test/java/com/twohandslifted/dnslock/OverlayVisibilityTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  class OverlayVisibility(
      private val cleanPollsToDismiss: Int = 2,
      private val hardTimeoutMs: Long = 3000L,
      private val nowMs: () -> Long = { SystemClock.elapsedRealtime() }
  ) {
      val isShowing: Boolean
      fun onMatch()                              // start/continue an episode
      fun onPoll(screenStillMatched: Boolean): Boolean  // true = overlay should remain visible
      fun reset()                                // hide unconditionally
  }
  ```
  Semantics: `onMatch()` when not showing starts an episode (records show time, clean count 0); when already showing it only resets the clean count (does **not** extend the hard timeout). `onPoll` when not showing returns `false`. While showing: a matched poll resets the clean count; an unmatched poll increments it. If clean count reaches `cleanPollsToDismiss`, or `now - showTime >= hardTimeoutMs`, it sets `isShowing = false` and returns `false`; otherwise returns `true`.

- [ ] **Step 1: Write the failing tests** in `OverlayVisibilityTest` (fake clock `var time = 0L`, `OverlayVisibility(nowMs = { time })`). Each test name and its assertions:
  - `notShowingInitially`: `assertFalse(v.isShowing)`.
  - `onMatchStartsShowing`: after `v.onMatch()`, `assertTrue(v.isShowing)`.
  - `pollWhileNotShowingReturnsFalse`: `assertFalse(v.onPoll(false)); assertFalse(v.onPoll(true))`.
  - `oneCleanPollKeepsShowing`: after `onMatch()`, `assertTrue(v.onPoll(false)); assertTrue(v.isShowing)`.
  - `twoConsecutiveCleanPollsDismiss`: after `onMatch()`, `onPoll(false)` then `assertFalse(v.onPoll(false)); assertFalse(v.isShowing)`.
  - `matchedPollResetsCleanCount`: `onMatch()`; `onPoll(false)`; `onPoll(true)`; `assertTrue(v.onPoll(false))`; `assertFalse(v.onPoll(false))`.
  - `hardTimeoutDismissesEvenIfStillMatched` (Review Focus 1): `onMatch()` at `time = 0`; `time = 2999; assertTrue(v.onPoll(true))`; `time = 3000; assertFalse(v.onPoll(true)); assertFalse(v.isShowing)`.
  - `onMatchWhileShowingDoesNotExtendTimeout`: `onMatch()` at 0; `time = 2000; v.onMatch()`; `time = 3000; assertFalse(v.onPoll(true))`.
  - `onMatchWhileShowingResetsCleanCount`: `onMatch()`; `onPoll(false)`; `onMatch()`; `assertTrue(v.onPoll(false))`.
  - `matchAfterDismissalStartsFreshEpisode` (Review Focus 2): `onMatch()` at 0; `time = 3000; v.onPoll(true)` (dismisses); `v.onMatch()` at `time = 3000`; `assertTrue(v.isShowing)`; `time = 5999; assertTrue(v.onPoll(true))`; `time = 6000; assertFalse(v.onPoll(true))`.
  - `resetHidesImmediately` (Review Focus 3): `onMatch(); v.reset(); assertFalse(v.isShowing); assertFalse(v.onPoll(true))`.

- [ ] **Step 2: Run to verify failure**

  Run: `./gradlew.bat :app:testDebugUnitTest --tests "com.twohandslifted.dnslock.OverlayVisibilityTest" --console=plain`
  Expected: FAIL (compile error: `OverlayVisibility` unresolved).

- [ ] **Step 3: Implement `OverlayVisibility`** in `OverlayVisibility.kt` per the Interfaces block (fields: `isShowing` with private setter, `shownAtMs: Long`, `cleanPolls: Int`).

- [ ] **Step 4: Run to verify pass**

  Run: same command as Step 2. Expected: PASS, 11 tests.

- [ ] **Step 5: Commit**

  ```bash
  git add app/src/main/java/com/twohandslifted/dnslock/OverlayVisibility.kt app/src/test/java/com/twohandslifted/dnslock/OverlayVisibilityTest.kt
  git commit -m "feat: add OverlayVisibility show/dismiss state machine"
  ```

---

### Task 2: `LockOverlay` window wrapper + string

**Files:**
- Create: `app/src/main/java/com/twohandslifted/dnslock/LockOverlay.kt`
- Modify: `app/src/main/res/values/strings.xml` (add `lock_overlay_text` = `DNS settings are locked`)

**Interfaces:**
- Consumes: nothing from Task 1.
- Produces:
  ```kotlin
  class LockOverlay(private val context: Context) {
      fun show()   // idempotent; no-op if already attached
      fun hide()   // idempotent; no-op if not attached
  }
  ```
  Both swallow and log (`Log.w`) any `RuntimeException` from `WindowManager.addView/removeView` (Review Focus 4). Both log `Log.d("DnsLockService", "overlay show"/"overlay hide")` only when state actually changes, so device verification can read logcat.

- [ ] **Step 1: Add the string resource** `lock_overlay_text` to `strings.xml`.

- [ ] **Step 2: Implement `LockOverlay`.** One `TextView` created lazily on `show()` (text from `R.string.lock_overlay_text`, white, centred via `gravity = Gravity.CENTER`, `setBackgroundColor(Color.argb(204, 0, 0, 0))`, `isClickable = true`). `WindowManager.LayoutParams(MATCH_PARENT, MATCH_PARENT, TYPE_ACCESSIBILITY_OVERLAY, FLAG_NOT_FOCUSABLE or FLAG_LAYOUT_IN_SCREEN or FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT)`. WindowManager from `context.getSystemService(WindowManager::class.java)`. Track attachment in a private `attached: Boolean`; set it only after a successful `addView` / `removeView`.

- [ ] **Step 3: Verify it compiles**

  Run: `./gradlew.bat :app:compileDebugKotlin --console=plain`
  Expected: BUILD SUCCESSFUL. (No JVM unit test: behaviour needs a real window; verified on device in Task 3.)

- [ ] **Step 4: Commit**

  ```bash
  git add app/src/main/java/com/twohandslifted/dnslock/LockOverlay.kt app/src/main/res/values/strings.xml
  git commit -m "feat: add LockOverlay full-screen accessibility overlay window"
  ```

---

### Task 3: Wire into `DnsLockAccessibilityService` and verify on the S24

**Files:**
- Modify: `app/src/main/java/com/twohandslifted/dnslock/DnsLockAccessibilityService.kt` (`blockWithBack` ~L63-70, `pollBrowser` ~L89-93, `prefListener` ~L26, `onDestroy`, new fields)
- Modify: `docs/superpowers/specs/2026-12-03-lock-overlay-design.md` (Status → Implemented; record device-verification outcome)

**Interfaces:**
- Consumes: `OverlayVisibility` (Task 1), `LockOverlay` (Task 2), existing `poller`, `browserShowsDnsScreen(pkg)`, `isGateOpen(pkg)`, `backThrottle`.

- [ ] **Step 1: Add fields** `private val overlayVisibility = OverlayVisibility()` and `private val lockOverlay by lazy { LockOverlay(this) }`; add private fun `hideOverlay()` = `overlayVisibility.reset(); lockOverlay.hide()`.

- [ ] **Step 2: `blockWithBack` (browser-package branch only):** call `overlayVisibility.onMatch(); lockOverlay.show()` **before** `performBack()`, keeping `poller.extend(...)` and the `backThrottle` check. The non-browser early-return branch (system Settings) gets no overlay. BACK must be sent regardless of overlay success.

- [ ] **Step 3: Rewrite `pollBrowser(packageName: String)`:** if not locked → `hideOverlay()` and return. Else `val matched = isGateOpen(packageName) && browserShowsDnsScreen(packageName)`. If `overlayVisibility.isShowing`: `if (overlayVisibility.onPoll(matched)) poller.extend(packageName, RECHECK_INTERVAL_MS * 2) else lockOverlay.hide()` (Review Focus 5: gate closed / other app active ⇒ `matched = false`). Then `if (matched) blockWithBack(packageName)`.

- [ ] **Step 4: Teardown paths.** In `prefListener`, add `if (!lockRepository.isLocked()) hideOverlay()` alongside `updateNotification()`. In `onDestroy`, call `hideOverlay()` before `notifManager.cancel`.

- [ ] **Step 5: Run the full unit suite and build**

  Run: `./gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain`
  Expected: BUILD SUCCESSFUL, all tests pass (previous 31 + 11 new).

- [ ] **Step 6: Install on the S24 and start a logcat tail**

  Run: `./gradlew.bat :app:installDebug --console=plain` then `adb logcat -c` and `adb logcat -s DnsLockService:D`
  Then re-enable the service if installation dropped it (append `com.twohandslifted.dnslock/com.twohandslifted.dnslock.DnsLockAccessibilityService` to `enabled_accessibility_services`; do **not** force-stop afterwards, it removes the entry) and confirm `locked=true` in `dnslock_prefs.xml`.

- [ ] **Step 7: Manual verification on the S24** (record each result in the spec's status note):
  1. Firefox → Settings → DNS over HTTPS: logcat shows `overlay show`, screen shows "DNS settings are locked", taps do nothing, then `overlay hide` within ~1s and Firefox is back on the Settings list.
  2. Same in Chrome → Privacy and security → Use secure DNS.
  3. Overlay covers the status bar area; touch on the overlay does not reach the page underneath.
  4. Overlay hides on its own at ≤3s if the DNS screen cannot be left (hard timeout) — if hard to provoke, confirm from logcat timing on a slow back.
  5. `rootInActiveWindow` still resolves to the browser while the overlay is up (overlay hides after the screen is gone rather than immediately after showing; if it flashes and vanishes at once, dismissal is firing early — see spec Risks).
  6. Turn the lock off in the app while the overlay is showing (or kill the service): overlay disappears.
  7. Ordinary Firefox browsing, other Settings screens, and the Mozilla support-page spoof check show **no** overlay.

- [ ] **Step 8: Update the spec status** to "Implemented", add a 2–3 line device-verification note, and commit

  ```bash
  git add app/src/main/java/com/twohandslifted/dnslock/DnsLockAccessibilityService.kt docs/superpowers/specs/2026-12-03-lock-overlay-design.md
  git commit -m "feat: show lock overlay on browser DNS screen match until confirmed gone"
  ```
