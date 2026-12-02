# Browser DNS/DoH Lock — Design

**Date:** 2026-11-12
**Project:** `com.twohandslifted.dnslock`
**Status:** Approved

---

## Problem

The existing `DnsLockAccessibilityService` blocks the system Settings → Private DNS screen. It does not stop a user from reaching the same outcome (overriding the device's forced DNS) through a browser:

- Chrome Android: Settings → Privacy and security → **Use secure DNS**, which can be switched to "Choose another provider" and pointed at an arbitrary DoH resolver.
- Firefox Android: Settings → **DNS over HTTPS**, which can be set to "Increased Protection" / "Max Protection" with a custom provider, or "Off".

Firefox's "Built-in VPN" is explicitly out of scope: the VPN's own DNS resolution is itself subject to the device's forced DNS, so it does not provide a bypass and needs no lock.

---

## Empirical findings (live device, Chrome 157 / Firefox 159, Samsung One UI, 2026-11-12)

Both browsers' settings screens were navigated on-device with `adb`, using a temporarily instrumented build of `DnsLockAccessibilityService` that logged every `AccessibilityEvent` (type, class, `contentChangeTypes`, `text`) regardless of lock state, to see what the production event-only approach would actually receive. Findings:

1. **No per-screen activity class.** Chrome uses one `SettingsActivity` for every settings screen. Firefox uses one `HomeActivity`/Compose host for the entire app. Neither browser offers a class-name discriminator like `PrivateDnsModeDialogPreference` in the system Settings app.
2. **`event.text` is empty or useless on the actual target screens.** Chrome's settings panes sit in a `SlidingPaneLayout`; navigating into "Privacy and security" and then into "Use secure DNS" each fire a `TYPE_WINDOW_STATE_CHANGED` event, but both carry the identical generic class name and an **empty** text list — nothing distinguishes one fragment from another at the event level.
3. **Firefox fires no window-level event at all for in-app settings navigation.** Its settings screens are Jetpack Compose, hosted in one Activity. Opening "DNS over HTTPS" (or any sub-screen) produces no `TYPE_WINDOW_STATE_CHANGED` event whatsoever — only a stream of `TYPE_WINDOW_CONTENT_CHANGED` events with `contentChangeTypes=1` (subtree) and empty text, indistinguishable from ordinary list scrolling.
4. **Conclusion: event metadata alone (`className` + `event.text`) cannot identify either target screen.** The current design's `canRetrieveWindowContent="false"` — chosen for System Settings, where class name alone was sufficient — does not carry over. Detecting these two browser screens requires walking the actual window content tree (`getRootInActiveWindow()`) and searching rendered text for anchor strings that are unique to the real target screen (confirmed not to appear on the parent settings list row for either browser):
   - Chrome: **"Use your current service provider"** / **"Choose another provider"** (radio option labels, dedicated "Use secure DNS" screen only — the parent Privacy-and-security row shows only "Use secure DNS" / "Automatic", never these strings).
   - Firefox: **"Default Protection"** / **"Increased Protection"** / **"Max Protection"** (radio option labels, dedicated "DNS over HTTPS" screen only — the parent Settings row shows only "DNS over HTTPS" / its current state).
5. **Trigger event type differs per browser, and Chrome needs both.** Chrome's *first* entry into a settings screen fires `TYPE_WINDOW_STATE_CHANGED` (low frequency). But navigating further within Chrome's settings (e.g. Privacy and security → Use secure DNS) reports the pane-swap via `TYPE_WINDOW_STATE_CHANGED` too, with the *same* generic `SlidingPaneLayout` class each time — confirmed live only after the first implementation shipped: checking `TYPE_WINDOW_STATE_CHANGED` alone for Chrome missed this revisit case entirely (a back-then-forward navigation bypassed the lock). Firefox never fires `TYPE_WINDOW_STATE_CHANGED` for in-app navigation at all — only a continuous stream of `TYPE_WINDOW_CONTENT_CHANGED` (scrolling, animations, unrelated UI churn). Both browsers are therefore checked on **either** event type; the content-changed stream is throttled per package (≥250ms), but `TYPE_WINDOW_STATE_CHANGED` is never throttled — it's the one event most likely to be the single signal for a transition, and throttling it risked suppressing the one check that would have caught the screen.
6. **Text-anchor matching alone is not enough to tell "on the detail screen" from "the row is merely present."** Two further false-positive paths were found and fixed only after a full implementation was reviewed and re-tested live:
   - **Ordinary web page content.** Once `canRetrieveWindowContent=true`, the collector walks whatever is in `rootInActiveWindow` — including a rendered web page's own accessibility tree if the active window happens to be a browsing tab containing the exact anchor text (e.g. a page that literally says "Choose another provider"). Fix: track, per package, whether the browser's *last* `TYPE_WINDOW_STATE_CHANGED` indicated its settings surface at all (Chrome: class is `SettingsActivity` or the `SlidingPaneLayout` pane container; Firefox: event text is exactly `"Settings"`) — content-changed events are only matched while that flag is true. Also closes a second path: the currently active window might belong to a different app entirely (split-screen, PiP) — checked by comparing `rootInActiveWindow.packageName` to the event's package.
   - **Hidden `contentDescription` enumerating all preference values.** Firefox's "DNS over HTTPS" preference row carries a `contentDescription` listing its possible values (including the literal string `"Max Protection"`) for screen readers — present even while the row shows "Off" and the row is sitting on the parent Settings *list*, not its detail screen. The collector originally gathered both `node.text` and `node.contentDescription`; dropping `contentDescription` entirely (visible `text` only) closes this without losing the real detail screen's match, since Compose `Text()` composables expose their string via `text`, not `contentDescription`.
   - **A single anchor is not enough, even after the settings-surface gate.** Firefox's "DNS over HTTPS" row summary on the parent Settings *list* reads one of the three anchor words — "Default Protection" is the literal summary on an untouched install, not just a user's deliberate choice — so matching on any single anchor still falsely bounced the parent list, trapping the user on Settings and blocking every other screen, found live after merge. Fix: `isFirefoxDohScreen` requires **two or more distinct** anchors present simultaneously. The real detail screen renders all protection levels at once as a radio group (closer to all four, including "Off"); the parent list row shows only the one currently-selected value, so it can never supply more than one.
   - **The 2+-anchor fix introduced its own race, found live immediately after:** Firefox's DoH detail screen is Compose, and on slower devices its radio group can take several hundred ms to fully recompose. The `TYPE_WINDOW_CONTENT_CHANGED` events driving that recomposition kept arriving throughout, but — observed directly via temporary diagnostic logging — they *stopped arriving before every anchor was actually attached to the tree*. An immediate, per-event check (even un-throttled) can therefore watch the entire burst and never see 2+ anchors at once, so the screen never blocks. Fix: a debounced **trailing recheck** — `DnsLockAccessibilityService.scheduleTrailingRecheckIfCandidate`/`runTrailingRecheck` — reschedules a re-walk of `rootInActiveWindow` 300ms after the *last* content-changed event for that package (while still gated by the same settings-surface + window-package checks), so the screen's actual settled state gets one more look regardless of how the immediate per-event checks fared. `BROWSER_CHECK_THROTTLE_MS` was also reduced 250ms → 50ms (the settings-surface gate, not this throttle, is now what bounds walk frequency to "only while inside the browser's own settings UI"). Verified live, repeatedly, on a second (slower) test device: 3/3 clean trials blocked the DoH detail screen; scrolling the parent Settings list and Chrome's "Use secure DNS" flow were re-verified unaffected.
7. **Intermittent Firefox bypass — stale settings-surface flag, one-shot recheck, unverified BACK** (code-analysis; not yet reproduced live). Firefox's flag was written only by `TYPE_WINDOW_STATE_CHANGED` and was `true` only for the exact title `"Settings"`. Firefox fires no such event for in-app navigation, so any *other* Firefox state-changed event (resume from recents, dialog, popup, rotation) set it `false` while the user was still inside Settings, and nothing set it back — silently disabling both the immediate and trailing checks. Fixes:
   - **Firefox is no longer flag-gated.** Detection relies on the 2+ anchor matcher, and rendered web content is excluded structurally: `AccessibilityNodeTextCollector.collectVisibleText(..., skipSubtreeClassNameFragments)` neither reads nor descends into nodes whose class contains `"GeckoView"`. **Assumption to verify on-device:** Gecko's page nodes are descendants of a node whose className contains `GeckoView`. If not, a web page literally showing 2+ anchors (e.g. a Mozilla support article) would be bounced while locked. Chrome keeps its flag (it does fire distinguishable state events).
   - **Bounded poll replaces the one-shot trailing recheck.** `DeadlinePoller`: after any qualifying content-changed event, re-walk every 150ms for 2s (deadline only ever extends).
   - **BACK is verified and retried.** A match extends polling 1.5s; if the screen is still matched, BACK is re-sent, but at most once per 500ms per package (also prevents immediate + polled checks double-popping out of Settings).

---

## Approach

Scope the existing `AccessibilityService` to also cover the two browser packages, but keep the System Settings path byte-for-byte unchanged (same event type, same event-only matcher, same zero node-tree cost).

### Config changes (`res/xml/accessibility_service_config.xml`)

```xml
<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
    android:packageNames="com.android.settings,com.android.chrome,org.mozilla.firefox"
    android:accessibilityEventTypes="typeWindowStateChanged|typeWindowContentChanged"
    android:accessibilityFeedbackType="feedbackGeneric"
    android:notificationTimeout="100"
    android:canRetrieveWindowContent="true"/>
```

`canRetrieveWindowContent` flips to `true` — this is a real increase in the service's capability surface (it can now read on-screen text, not just event metadata) and is required by finding 4 above. It is deliberately **not** used for the `com.android.settings` path: that branch keeps using `event.className` + `event.text` exactly as today, so its behavior and cost are unchanged. The capability is exercised only when `event.packageName` is Chrome or Firefox.

### `DnsLockAccessibilityService` dispatch

Both browsers are checked on **either** event type, gated by a settings-surface tracker (finding 6) and a package/window match check, with the noisy content-changed stream throttled per package (≥50ms) — `TYPE_WINDOW_STATE_CHANGED` is never throttled:

| `event.packageName` | event type(s) checked | gate | check performed |
|---|---|---|---|
| `com.android.settings` | `TYPE_WINDOW_STATE_CHANGED` | none (unchanged) | `DnsScreenMatcher.isDnsScreen(className, event.text)` |
| `com.android.chrome` | `TYPE_WINDOW_STATE_CHANGED` or `TYPE_WINDOW_CONTENT_CHANGED` | package's settings-surface flag is true, active window's package matches; content-changed also throttled (≥50ms) | walk `rootInActiveWindow`, `DnsScreenMatcher.isChromeSecureDnsScreen(texts)` |
| `org.mozilla.firefox` | `TYPE_WINDOW_STATE_CHANGED` or `TYPE_WINDOW_CONTENT_CHANGED` | same as Chrome | walk `rootInActiveWindow`, `DnsScreenMatcher.isFirefoxDohScreen(texts)` |

The settings-surface flag is updated on every `TYPE_WINDOW_STATE_CHANGED` for a tracked browser package, unconditionally (even while unlocked, so it's accurate the instant a lock is re-enabled): Chrome's flag is `DnsScreenMatcher.isChromeSettingsActivity(className)` (true for the `SettingsActivity` root *or* the generic `SlidingPaneLayout` pane container Chrome reuses for every settings sub-screen); Firefox's is `DnsScreenMatcher.isFirefoxSettingsSurface(texts)` (true only when the event's text is exactly `"Settings"`).

**Trailing recheck (finding 6, second bullet):** every `TYPE_WINDOW_CONTENT_CHANGED` for a browser package that passes the settings-surface + window-package gate (regardless of the throttle's own verdict) also (re)schedules a debounced check 300ms out — cancelling and re-posting on each new qualifying event, so it only actually fires once that package's events go quiet. That check re-walks `rootInActiveWindow` and blocks on a match exactly like the immediate path. This exists because the immediate per-event checks, even frequent ones, can watch a whole Compose recomposition burst and still never catch a moment where 2+ anchors are simultaneously attached — the trailing check guarantees one more look at the screen's actual settled state.

Any match (while `lockRepository.isLocked()`) fires `performGlobalAction(GLOBAL_ACTION_BACK)`, exactly as today — blocking happens on arrival at the dedicated screen, before the user can interact with its radio options, so no deeper handling (e.g. Chrome's "Choose another provider" sub-screen) is needed.

### `DnsScreenMatcher` additions

Text-only, anchor-string matchers (same shape as the existing Samsung fallback — "safe because service is scoped" — just promoted from fallback to the primary strategy, since no class-name signal exists for either browser):

- `isChromeSecureDnsScreen(texts: List<CharSequence>): Boolean` — true if any text node contains `"Use your current service provider"` or `"Choose another provider"`.
- `isFirefoxDohScreen(texts: List<CharSequence>): Boolean` — true if **two or more** of `"Default Protection"`, `"Increased Protection"`, `"Max Protection"` are each matched by some text node (not one alone — see finding 6).
- `isChromeSettingsActivity(className: String?): Boolean` — the settings-surface gate signal for Chrome (see dispatch table above).
- `isFirefoxSettingsSurface(texts: List<CharSequence>): Boolean` — the settings-surface gate signal for Firefox.

### New: node-tree text collector

A small utility (new file) that walks an `AccessibilityNodeInfo` tree (bounded depth/node count) and returns the visible `text` strings, recycling nodes as it goes. **Deliberately collects only `node.text`, not `node.contentDescription`** (finding 6) — some preference rows attach a `contentDescription` enumerating every possible value for screen readers, even while collapsed on the parent list, which would otherwise match a settings list screen that merely contains the row. This replaces `event.text` as the source list fed to the new matchers.

---

## Error handling (additions to existing table)

| Scenario | Behavior |
|---|---|
| `rootInActiveWindow` is null (window content not yet attached) | Tree walk yields empty list; matcher returns false; no crash, no block (fail-safe, matches existing "OEM class name not in table" philosophy) |
| Firefox/Chrome content-changed throttle window active | Event ignored; the settings-surface flag is unaffected, so the next content-changed event (or the next state-changed event, never throttled) re-evaluates |
| Browser window active but its settings-surface flag is false (ordinary browsing, including web page content matching an anchor string) | No tree walk at all — gated out before `collectVisibleText` runs |
| Active window belongs to a different app than the event's package (split-screen, PiP) | No match — `rootInActiveWindow.packageName` is checked against the event's package before trusting the collected text |
| Chrome/Firefox updates change wording of the anchor strings, or the settings-surface signal (class name / "Settings" title) | Matcher/gate stops matching; screen is reachable again (false negative, acceptable); needs a follow-up update, same as the existing OEM-class-name table being "expanded via testing on real devices" |
| Parent Settings list row's DoH summary matches a single anchor word (true on every untouched install, whose default summary is "Default Protection") | No match — `isFirefoxDohScreen` requires 2+ distinct anchors, which only the detail screen's radio group can supply |

---

## Out of scope (unchanged from original, plus)

- Firefox "Built-in VPN" (its own DNS resolution is already subject to the forced DNS; see Problem section)
- Chrome's "Choose another provider" custom-hostname entry screen (never reached — blocked one screen earlier)
- Any OEM-specific browser variants (e.g. Samsung Internet) — not requested, not explored
