# Uninstall guard — design

Status: implemented; verified on device except as listed under Device verification

## Intent

While the lock is on, the person holding the phone should not be able to casually force-stop,
uninstall or switch off DNS Lock. Turning the lock off with the PIN releases everything.

## Goals

- Show the lock overlay and send BACK on:
  1. DNS Lock's App Info screen.
  2. DNS Lock's own page under Settings → Accessibility (the on/off switch).
  3. The "uninstall DNS Lock?" confirmation, wherever it appears.
  4. DNS Lock's Storage screen, where Clear data would delete the PIN and the lock with it
     (added after review).
- App updates (Obtainium, `adb install -r`) keep working.
- Other apps' App Info, accessibility and uninstall screens are untouched.

## Non-goals

- Stopping a determined person. Safe mode and `adb uninstall` stay open on purpose: they are
  the way back in after a forgotten PIN.
- Play Store's own uninstall button, Developer options → Running services, factory reset.
- Non-English system language. Matching relies on the English system strings.

## Approaches

1. **Accessibility guard (chosen).** Recognise the three screens by their visible text, then
   overlay + BACK. Reuses what already works for DNS screens. Depends on vendor wording.
2. **Device admin.** Android itself disables Uninstall. But admin can be deactivated, so that
   screen would need guarding too, and it does not cover the accessibility switch.
3. **Both.** Strongest, most setup. Can be added later on top of 1.

## Behaviour

| Screen | Matches when the window shows |
|--------|-------------------------------|
| App Info, Storage | "DNS Lock" and a "Force stop", "Uninstall", "Clear data" or "Clear storage" button |
| Accessibility page | "DNS Lock shortcut", or DNS Lock's service description |
| Uninstall prompt | "DNS Lock" and uninstall wording (never the update prompt) |

- Overlay text: "DNS Lock is protected. Turn off the lock in the app first."
- Overlay timing is the existing one: at least 1 s, at most 3 s. BACK repeats (500 ms
  cooldown) while the screen is still matched.
- Screens load late, so these are re-checked on content changes and polled, as for browsers.
- Screen text is read in memory only, never stored or logged.

## Also included

Overlay on the Settings → Private DNS dismissal (today it sends BACK only).

## Consequence to accept

While locked you cannot open DNS Lock's App Info either, so changing its battery or
notification settings means unlocking first. A forgotten PIN means safe mode or `adb`.

## Device check before writing matchers

Capture the three screens on the S24 (Samsung Settings, the package installer, and One UI
Home if it shows its own uninstall dialog). Exact strings and package names come from that
capture and become unit-test fixtures.

## Verification

Unit tests for the matchers. On the S24: each of the three screens is bounced; unlock releases
them; another app's App Info opens normally; an update over the installed app succeeds.

## Device capture

S24 (SM-S921B), One UI, `en-AU`, default launcher One UI Home, captured 2026-12-28.

| Screen | Package | Matched text |
|--------|---------|--------------|
| App Info, at top | `com.android.settings` | `DNS Lock`, `Uninstall`, `Force stop` |
| App Info, scrolled to the bottom | `com.android.settings` | `Uninstall`, `Force stop` only: the `DNS Lock` header is gone |
| Accessibility → Installed apps | `com.android.settings` | list of names only, no switches |
| Accessibility → DNS Lock | `com.android.settings` | `DNS Lock`, `Off`, `DNS Lock shortcut`, `App info` |
| App Info → Storage | `com.android.settings` | `DNS Lock`, `Clear data`, `Clear cache` |
| Uninstall prompt (intent and One UI Home) | `com.google.android.packageinstaller` | `Uninstall this app?`, `DNS Lock`, `Cancel`, `Uninstall` |

- On App Info and Storage the buttons' label views are hidden from accessibility services:
  the service sees a `Button` with a description and no text. The capture tool shows both, so
  capture with `uiautomator dump --compressed` to see what the service sees.
- AOSP Settings (LineageOS 23 on an S10e) does the same for "Clear storage", but there the
  control is a clickable `LinearLayout`, so clickable controls are read too.
- One UI Home has no uninstall dialog of its own, so the launcher is not watched.
- Known gap: an App Info page left scrolled down while unlocked, then returned to via Recents
  after locking, is not recognised. Nothing left on screen identifies the app. Opening App Info
  afresh always starts at the top. Workaround: close Settings from Recents before locking.
- Not covered: Settings → Accessibility → shortcuts lists DNS Lock as a shortcut target, and a
  shortcut can switch the service off. Blocking that picker would block it for every app.

## Device verification

S24 (SM-S921B), 2026-12-28, release-signed build of commit `6d8852b`.

With the lock on:

| Check | Result |
|-------|--------|
| App Info (intent, and launcher long-press) | bounced; overlay shows 110-160 ms after the page draws |
| Storage page, returned to after locking | bounced |
| Uninstall prompt (intent, and launcher long-press) | bounced; app still installed |
| Accessibility → Installed apps, then DNS Lock | list opens; DNS Lock page bounced |
| Private DNS, Firefox DNS over HTTPS, Chrome secure DNS | bounced |
| Another app's App Info and uninstall prompt | open |
| Settings app list, and a search showing DNS Lock | open |
| Update prompt for DNS Lock | stays open, update succeeded (confirmed by the user) |

With the lock off: App Info, uninstall prompt, accessibility page and Private DNS all open with
no overlay.

Known gap, seen on device: returning from the bounced Storage page landed on an App Info page
left scrolled down from before the lock was on. It stayed open with Force stop available.

Not verified: accessibility page in landscape or at the largest font; a fast tap on Force stop
before the overlay appears; reaching the Storage page by any route other than a page left open.

### S10e (SM-G970F), LineageOS, Android 16, Lawnchair

Debug build of commit `1ce6619`, same day. Testing here found two bugs, both fixed:

- "Clear storage" is a clickable layout, not a button, so the Storage page was not recognised.
- With `notificationTimeout="100"`, Android delivered only the latest event of each type per
  100 ms. Lawnchair closing its popup replaced the uninstall prompt's own events, so the prompt
  opened from a long-press usually stayed usable. The timeout is now 0.

With the lock on, after both fixes: App Info (intent, long-press), uninstall prompt (intent,
long-press, three times each), Storage page, accessibility page, Private DNS, Firefox DNS over
HTTPS and Chrome secure DNS are bounced. The accessibility list, apps list and search, and
another app's App Info, Storage page and uninstall prompt open.

Not verified on the S10e: the update prompt (AOSP's installer refuses to be opened from `adb`)
and the lock-off release with the final build.

The S24 results above predate these two fixes; the S24 has not been retested with them.
