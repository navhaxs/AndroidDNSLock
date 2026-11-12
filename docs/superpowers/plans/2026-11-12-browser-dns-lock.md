# Browser DNS/DoH Lock Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Extend `DnsLockAccessibilityService` to also block Chrome Android's "Use secure DNS" screen and Firefox Android's "DNS over HTTPS" screen when the lock is enabled, the same way it already blocks the system Private DNS screen.

**Architecture:** Add two new text-anchor matchers to `DnsScreenMatcher` (no class-name signal exists in either browser), a small bounded `AccessibilityNodeInfo` tree-text collector (new — neither browser screen is identifiable from `event.text` alone), and a per-key time throttle (new — Firefox only signals screen changes via high-frequency `TYPE_WINDOW_CONTENT_CHANGED`, unlike Chrome's low-frequency `TYPE_WINDOW_STATE_CHANGED`). Wire all three into `DnsLockAccessibilityService.onAccessibilityEvent` via a per-package dispatch table. The existing `com.android.settings` path is untouched — same event type, same event-only matcher, same zero node-tree cost.

**Tech Stack:** Kotlin, Android `AccessibilityService` API, JUnit4 (plain unit tests), AndroidX instrumented tests (`androidTest`).

**Spec:** `docs/superpowers/specs/2026-11-12-browser-dns-lock-design.md` (and the original `docs/superpowers/specs/2026-06-22-accessibility-dns-lock-design.md` for the service this extends)

## Global Constraints

- minSdk 24, targetSdk 36, Kotlin only, no new Gradle dependencies.
- `android:canRetrieveWindowContent` flips to `"true"` in `accessibility_service_config.xml` — a real capability increase — but is exercised in code **only** when `event.packageName` is `com.android.chrome` or `org.mozilla.firefox`. The `com.android.settings` branch keeps using `event.className` + `event.text` exactly as today.
- Anchor strings, copied verbatim from live Chrome 157 / Firefox 159 UI (see spec §"Empirical findings"):
  - Chrome: `"Use your current service provider"`, `"Choose another provider"`
  - Firefox: `"Default Protection"`, `"Increased Protection"`, `"Max Protection"`
- Matching is `CharSequence.contains(anchor)`, case-sensitive, same style as the existing `DNS_TEXT` guard.
- Fail-safe philosophy (unchanged from original spec): a false negative (user briefly reaches the screen) is acceptable; a false positive (blocking an unrelated screen) is not.
- Firefox tree-walk checks are throttled to at most once per 250ms per throttle key — its trigger event (`TYPE_WINDOW_CONTENT_CHANGED`) fires continuously during ordinary scrolling, not just on screen entry.
- Dismissal mechanism is unchanged: `performGlobalAction(GLOBAL_ACTION_BACK)`.

## Review Focus

- **`rootInActiveWindow` is null** (window content not yet attached, or queried during a transition) — the collector must return an empty list and the service must not crash or fire a block.
- **Anchor strings must not match the parent list screen** — Chrome's "Privacy and security" row reads "Use secure DNS" / "Automatic" (no provider-choice text); Firefox's "Settings" row reads "DNS over HTTPS" / "Off" (no protection-level text). A test must assert both new matchers return `false` on exactly that parent-row text.
- **Throttle keys must not collide across packages** — Chrome and Firefox (and a future third package) must each get independent throttle timers; a shared/global timer would starve one package's checks because of the other's activity.
- **Collector must be bounded** — a deep or malformed node tree must not cause unbounded recursion/stack overflow; `maxNodes` must actually cap the walk.
- **Throttle must still let a real navigation through** — calling the throttle twice in immediate succession for the same key must suppress the second call, but a call after the interval has elapsed must proceed; this is the mechanism that keeps Firefox detection working despite high event frequency, so it needs its own direct test, not just exercise-via-service.

---

### Task 1: `DnsScreenMatcher` — browser anchor-text matchers

**Files:**
- Modify: `app/src/main/java/com/twohandslifted/dnslock/DnsScreenMatcher.kt`
- Test: `app/src/test/java/com/twohandslifted/dnslock/DnsScreenMatcherTest.kt`

**Interfaces:**
- Produces: `DnsScreenMatcher.isChromeSecureDnsScreen(texts: List<CharSequence>): Boolean`, `DnsScreenMatcher.isFirefoxDohScreen(texts: List<CharSequence>): Boolean` — both consumed by Task 4.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test
fun chromeSecureDnsScreenMatchesOnCurrentProviderOption() {
    assertTrue(
        DnsScreenMatcher.isChromeSecureDnsScreen(
            listOf("Use secure DNS", "Use your current service provider", "Secure DNS may not be available all the time")
        )
    )
}

@Test
fun chromeSecureDnsScreenMatchesOnChooseAnotherProviderOption() {
    assertTrue(
        DnsScreenMatcher.isChromeSecureDnsScreen(listOf("Choose another provider"))
    )
}

@Test
fun chromeParentPrivacyRowDoesNotMatch() {
    assertFalse(
        DnsScreenMatcher.isChromeSecureDnsScreen(listOf("Use secure DNS", "Automatic"))
    )
}

@Test
fun firefoxDohScreenMatchesOnAnyProtectionLevel() {
    assertTrue(DnsScreenMatcher.isFirefoxDohScreen(listOf("Increased Protection")))
    assertTrue(DnsScreenMatcher.isFirefoxDohScreen(listOf("Max Protection")))
    assertTrue(DnsScreenMatcher.isFirefoxDohScreen(listOf("Default Protection")))
}

@Test
fun firefoxParentSettingsRowDoesNotMatch() {
    assertFalse(
        DnsScreenMatcher.isFirefoxDohScreen(listOf("DNS over HTTPS", "Off"))
    )
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew.bat :app:testDebugUnitTest --tests "com.twohandslifted.dnslock.DnsScreenMatcherTest"`
Expected: FAIL with "unresolved reference" on `isChromeSecureDnsScreen` / `isFirefoxDohScreen`

- [ ] **Step 3: Implement the two functions in `DnsScreenMatcher.kt`**

Add two private `List<String>` constants (`CHROME_SECURE_DNS_ANCHORS`, `FIREFOX_DOH_ANCHORS`) holding the exact strings from Global Constraints, and two public functions that return `true` if any text in the input list `contains` any anchor in the corresponding constant. Keep the existing `isDnsScreen` untouched.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew.bat :app:testDebugUnitTest --tests "com.twohandslifted.dnslock.DnsScreenMatcherTest"`
Expected: PASS, all tests including pre-existing ones

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/twohandslifted/dnslock/DnsScreenMatcher.kt app/src/test/java/com/twohandslifted/dnslock/DnsScreenMatcherTest.kt
git commit -m "feat: add Chrome/Firefox DNS screen text matchers"
```

---

### Task 2: `EventThrottle` — per-key time-based throttle

**Files:**
- Create: `app/src/main/java/com/twohandslifted/dnslock/EventThrottle.kt`
- Test: `app/src/test/java/com/twohandslifted/dnslock/EventThrottleTest.kt`

**Interfaces:**
- Produces: `class EventThrottle(minIntervalMs: Long, private val nowMs: () -> Long = { android.os.SystemClock.elapsedRealtime() })` with `fun shouldProceed(key: String): Boolean` — consumed by Task 4 (one instance, `minIntervalMs = 250L`, keyed by package name).

- [ ] **Step 1: Write the failing tests**

```kotlin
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
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew.bat :app:testDebugUnitTest --tests "com.twohandslifted.dnslock.EventThrottleTest"`
Expected: FAIL — class does not exist

- [ ] **Step 3: Implement `EventThrottle`**

Store a `MutableMap<String, Long>` of last-proceed timestamps per key. `shouldProceed(key)` reads `nowMs()` once, compares against the stored timestamp for `key` (absent = proceed), updates the stored timestamp only when it proceeds, and returns the result. Not required to be thread-safe (called only from the single accessibility event callback thread).

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew.bat :app:testDebugUnitTest --tests "com.twohandslifted.dnslock.EventThrottleTest"`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/twohandslifted/dnslock/EventThrottle.kt app/src/test/java/com/twohandslifted/dnslock/EventThrottleTest.kt
git commit -m "feat: add per-key event throttle"
```

---

### Task 3: `AccessibilityNodeTextCollector` — bounded node-tree text walk

**Files:**
- Create: `app/src/main/java/com/twohandslifted/dnslock/AccessibilityNodeTextCollector.kt`
- Test: `app/src/androidTest/java/com/twohandslifted/dnslock/AccessibilityNodeTextCollectorTest.kt`

**Interfaces:**
- Consumes: nothing from earlier tasks.
- Produces: `object AccessibilityNodeTextCollector { fun collectVisibleText(root: AccessibilityNodeInfo?, maxNodes: Int = 500): List<CharSequence> }` — consumed by Task 4.

- [ ] **Step 1: Write the failing instrumented tests**

Build a small real view hierarchy in the test (e.g. a `LinearLayout` containing a couple of `TextView`s with distinct text, one nested inside the other), obtain its `AccessibilityNodeInfo` via `view.createAccessibilityNodeInfo()`, and assert:

```kotlin
@Test
fun collectsTextFromNestedViews() {
    // build LinearLayout(TextView("Alpha"), LinearLayout(TextView("Beta")))
    val root = rootView.createAccessibilityNodeInfo()
    val texts = AccessibilityNodeTextCollector.collectVisibleText(root)
    assertTrue(texts.any { it.contains("Alpha") })
    assertTrue(texts.any { it.contains("Beta") })
}

@Test
fun nullRootReturnsEmptyList() {
    assertTrue(AccessibilityNodeTextCollector.collectVisibleText(null).isEmpty())
}

@Test
fun maxNodesBoundsTheWalk() {
    // build a flat container with 10 child TextViews, each distinctly labelled "Item 0".."Item 9"
    val root = rootView.createAccessibilityNodeInfo()
    val texts = AccessibilityNodeTextCollector.collectVisibleText(root, maxNodes = 3)
    assertTrue(texts.size <= 3)
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew.bat :app:connectedDebugAndroidTest --tests "com.twohandslifted.dnslock.AccessibilityNodeTextCollectorTest"`
Expected: FAIL — class/object does not exist

- [ ] **Step 3: Implement `AccessibilityNodeTextCollector`**

Iterative (stack-based, not recursive, to avoid stack-overflow risk on deep real trees) traversal from `root`: for each visited node, if `node.text` or `node.contentDescription` is non-null and non-blank, add it to the result; push `node.getChild(i)` for each child onto the stack; call `node.recycle()` on each node after it and its children are queued (except don't recycle a node before reading its children). Stop once `maxNodes` nodes have been visited, or the stack is empty. Return `emptyList()` immediately if `root == null`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew.bat :app:connectedDebugAndroidTest --tests "com.twohandslifted.dnslock.AccessibilityNodeTextCollectorTest"`
Expected: PASS (requires a connected device/emulator — use the same device already set up for this project)

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/twohandslifted/dnslock/AccessibilityNodeTextCollector.kt app/src/androidTest/java/com/twohandslifted/dnslock/AccessibilityNodeTextCollectorTest.kt
git commit -m "feat: add bounded accessibility node-tree text collector"
```

---

### Task 4: Wire Chrome/Firefox detection into `DnsLockAccessibilityService`

**Files:**
- Modify: `app/src/main/res/xml/accessibility_service_config.xml`
- Modify: `app/src/main/java/com/twohandslifted/dnslock/DnsLockAccessibilityService.kt`

**Interfaces:**
- Consumes: `DnsScreenMatcher.isChromeSecureDnsScreen`/`isFirefoxDohScreen` (Task 1), `EventThrottle` (Task 2), `AccessibilityNodeTextCollector.collectVisibleText` (Task 3).
- Produces: updated `onAccessibilityEvent` behavior (no new public interface — this is the integration point).

This task has no automated test (the project does not unit-test `DnsLockAccessibilityService` itself — `AccessibilityService` requires a bound system service and isn't exercised by plain JUnit or standard instrumented tests; the original spec's own test plan for this class is manual-only). Its deliverable is verified against the manual checklist in Step 4.

- [ ] **Step 1: Update `accessibility_service_config.xml`**

```xml
<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
    android:packageNames="com.android.settings,com.android.chrome,org.mozilla.firefox"
    android:accessibilityEventTypes="typeWindowStateChanged|typeWindowContentChanged"
    android:accessibilityFeedbackType="feedbackGeneric"
    android:notificationTimeout="100"
    android:canRetrieveWindowContent="true"/>
```

- [ ] **Step 2: Implement the dispatch table in `onAccessibilityEvent`**

Add private constants `CHROME_PACKAGE = "com.android.chrome"`, `FIREFOX_PACKAGE = "org.mozilla.firefox"`, `FIREFOX_CHECK_THROTTLE_MS = 250L`, and a `private val throttle = EventThrottle(FIREFOX_CHECK_THROTTLE_MS)` field. Replace the body of `onAccessibilityEvent` with the routing in the Approach table from the spec:

- `event.packageName == "com.android.settings"` and `event.eventType == TYPE_WINDOW_STATE_CHANGED`: existing `DnsScreenMatcher.isDnsScreen(event.className?.toString(), event.text)` check, unchanged.
- `event.packageName == CHROME_PACKAGE` and `event.eventType == TYPE_WINDOW_STATE_CHANGED`: call `AccessibilityNodeTextCollector.collectVisibleText(rootInActiveWindow)`, pass the result to `DnsScreenMatcher.isChromeSecureDnsScreen`.
- `event.packageName == FIREFOX_PACKAGE` and `event.eventType == TYPE_WINDOW_CONTENT_CHANGED`: only proceed if `throttle.shouldProceed(FIREFOX_PACKAGE)`; then the same collect-and-match as Chrome, using `DnsScreenMatcher.isFirefoxDohScreen`.
- Any other combination: no match, no action.

In every branch, the existing `lockRepository.isLocked()` early-return and the existing `performGlobalAction(GLOBAL_ACTION_BACK)` / warning-log-on-failure stay exactly as today, applied uniformly to whichever branch matched.

- [ ] **Step 3: Build and install the debug APK**

Run: `./gradlew.bat :app:assembleDebug` then `adb install -r app/build/outputs/apk/debug/app-debug.apk`
Expected: BUILD SUCCESSFUL, install Success

- [ ] **Step 4: Manual verification on a real device**

Toggle the accessibility service off and back on first (required for the system to pick up the new `packageNames`/`accessibilityEventTypes`/`canRetrieveWindowContent` — confirmed necessary during exploration), then with the lock enabled:

1. Chrome → menu → Settings → Privacy and security → scroll to "Use secure DNS" → tap it → verify the screen is immediately dismissed (bounced back to Privacy and security).
2. Firefox → menu → Settings → scroll to "DNS over HTTPS" → tap it → verify the screen is immediately dismissed (bounced back to Settings).
3. With the lock disabled (correct PIN), repeat both — verify both screens now open and stay open.
4. Scroll around unrelated screens in both browsers (e.g. Chrome's Appearance, Firefox's General) with the lock enabled — verify nothing is dismissed (no false positives).
5. Confirm the existing system Private DNS lock (manual check 1 from the original spec) still works unchanged.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/res/xml/accessibility_service_config.xml app/src/main/java/com/twohandslifted/dnslock/DnsLockAccessibilityService.kt
git commit -m "feat: block Chrome secure DNS and Firefox DNS-over-HTTPS screens when locked"
```
