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
5. **Trigger event type differs per browser**, per finding 2 vs 3:
   - Chrome: `TYPE_WINDOW_STATE_CHANGED` fires reliably on entry to the DNS screen (low frequency — once per fragment swap). No throttling needed.
   - Firefox: only `TYPE_WINDOW_CONTENT_CHANGED` fires, and it fires continuously (scrolling, animations, unrelated UI churn), not just on screen entry. A tree walk on every such event would be wasteful; checks must be throttled (time-based, e.g. no more than once per 250ms per package).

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

Per-package, per-event-type routing (this table is the thing the empirical pass above determined — it is not derivable from the Android docs alone):

| `event.packageName` | event type that matters | check performed |
|---|---|---|
| `com.android.settings` | `TYPE_WINDOW_STATE_CHANGED` | `DnsScreenMatcher.isDnsScreen(className, event.text)` — unchanged |
| `com.android.chrome` | `TYPE_WINDOW_STATE_CHANGED` | walk `rootInActiveWindow`, `DnsScreenMatcher.isChromeSecureDnsScreen(texts)` |
| `org.mozilla.firefox` | `TYPE_WINDOW_CONTENT_CHANGED` | throttled (≥250ms since last check for this package) walk of `rootInActiveWindow`, `DnsScreenMatcher.isFirefoxDohScreen(texts)` |

Any match (while `lockRepository.isLocked()`) fires `performGlobalAction(GLOBAL_ACTION_BACK)`, exactly as today — blocking happens on arrival at the dedicated screen, before the user can interact with its radio options, so no deeper handling (e.g. Chrome's "Choose another provider" sub-screen) is needed.

### `DnsScreenMatcher` additions

Text-only, anchor-string matchers (same shape as the existing Samsung fallback — "safe because service is scoped" — just promoted from fallback to the primary strategy, since no class-name signal exists for either browser):

- `isChromeSecureDnsScreen(texts: List<CharSequence>): Boolean` — true if any text node contains `"Use your current service provider"` or `"Choose another provider"`.
- `isFirefoxDohScreen(texts: List<CharSequence>): Boolean` — true if any text node contains `"Default Protection"`, `"Increased Protection"`, or `"Max Protection"`.

### New: node-tree text collector

A small utility (new file) that walks an `AccessibilityNodeInfo` tree (bounded depth/node count) and returns the visible `text`/`contentDescription` strings, recycling nodes as it goes. This replaces `event.text` as the source list fed to the new matchers.

---

## Error handling (additions to existing table)

| Scenario | Behavior |
|---|---|
| `rootInActiveWindow` is null (window content not yet attached) | Tree walk yields empty list; matcher returns false; no crash, no block (fail-safe, matches existing "OEM class name not in table" philosophy) |
| Firefox throttle window active | Event ignored; next untthrottled content-changed event (there will be another within the 250ms window during any real navigation) re-evaluates |
| Chrome/Firefox updates change wording of the anchor strings | Matcher stops matching; screen is reachable again (false negative, acceptable); needs a follow-up matcher update, same as the existing OEM-class-name table being "expanded via testing on real devices" |

---

## Out of scope (unchanged from original, plus)

- Firefox "Built-in VPN" (its own DNS resolution is already subject to the forced DNS; see Problem section)
- Chrome's "Choose another provider" custom-hostname entry screen (never reached — blocked one screen earlier)
- Any OEM-specific browser variants (e.g. Samsung Internet) — not requested, not explored
