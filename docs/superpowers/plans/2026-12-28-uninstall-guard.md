# Uninstall Guard Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** While the lock is on, bounce DNS Lock's App Info, its accessibility switch page and its uninstall prompt with the overlay and BACK; add the overlay to the Private DNS dismissal too.

**Architecture:** A new pure matcher decides from a window's package and visible text whether it is a protected screen. The accessibility service feeds it through the machinery browsers already use (event check, poll, BACK cooldown, `OverlayVisibility`), with the overlay text chosen per screen.

**Tech Stack:** Kotlin, `AccessibilityService`, JUnit 4, Gradle, adb.

**Spec:** `docs/superpowers/specs/2026-12-28-uninstall-guard-design.md`

All paths are relative to the repo root. Code lives in `app/src/main/java/com/twohandslifted/dnslock/`, tests in `app/src/test/java/com/twohandslifted/dnslock/` (abbreviated `main/` and `test/` below).

## Global Constraints

- Guard acts only while `LockRepository.isLocked()`.
- Overlay text for protected screens, verbatim: `DNS Lock is protected. Turn off the lock in the app first.` DNS screens keep `DNS settings are locked`.
- Overlay timing unchanged: minimum 1 s, maximum 3 s; BACK cooldown 500 ms.
- Screen text is read in memory only, never stored or logged.
- English system strings only.
- No string we add may contain `Private DNS` (the Settings DNS matcher fires on that text).
- App updates and other apps' App Info, accessibility and uninstall screens stay untouched.
- Commit per task, local only. Do not push.

## Review Focus

1. Another app named like ours ("DNS Locker") — its App Info and uninstall prompt stay open. (Task 2)
2. Android's update prompt for DNS Lock (Obtainium) — stays open. (Tasks 2, 5)
3. Settings app list or search showing "DNS Lock" next to prose mentioning uninstall — stays open. (Task 2)
4. Launcher long-press menu for another app while the DNS Lock icon is on screen — stays open. (Task 2)
5. Our App Info scrolled so the header is off screen — still bounced. (Task 5)

---

### Task 1: Capture the real screens from the S24

**Files:**
- Modify: `docs/superpowers/specs/2026-12-28-uninstall-guard-design.md` (append `## Device capture`)

**Interfaces:**
- Produces: the package name and exact `text` strings of each screen, used as fixtures in Task 2 and the package list in Task 4.

Needs the S24 on adb. Save dumps in the session scratchpad, not the repo: they can list other installed apps. In Git Bash prefix adb commands that name `/sdcard` with `MSYS_NO_PATHCONV=1`. `uiautomator dump` pauses accessibility services for a moment; they come back by themselves.

- [ ] **Step 1: Check which signature is installed**

Run: `adb shell dumpsys package com.twohandslifted.dnslock` and compare `signatures`/`versionName` with a local debug build.
If the installed app is the release-signed one, `installDebug` will fail with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. STOP and ask whether to uninstall (loses PIN and the accessibility grant) or to build release-signed (the user types the keystore password).

- [ ] **Step 2: Dump App Info**

```bash
adb shell am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:com.twohandslifted.dnslock
MSYS_NO_PATHCONV=1 adb shell uiautomator dump /sdcard/w.xml
MSYS_NO_PATHCONV=1 adb exec-out cat /sdcard/w.xml
adb shell dumpsys window | grep mCurrentFocus
```

Expected: a node with text `DNS Lock` and nodes with text `Uninstall` and `Force stop`. Also dump once scrolled to the bottom and note whether `DNS Lock` is still present.

- [ ] **Step 3: Dump the accessibility screens**

Open `adb shell am start -a android.settings.ACCESSIBILITY_SETTINGS`, go to Installed apps (dump), then DNS Lock (dump).
STOP and ask if the list itself has an on/off switch for DNS Lock: the spec only guards the detail page.

- [ ] **Step 4: Dump the uninstall prompts**

Run `adb shell am start -a android.intent.action.DELETE -d package:com.twohandslifted.dnslock`, dump, then press **Cancel**.
Then ask the user to long-press the DNS Lock icon in One UI Home, tap Uninstall, leave the dialog up; dump, then Cancel. Note whether One UI Home shows its own dialog, and whether one text node holds both `uninstall` and `DNS Lock`.

- [ ] **Step 5: Record findings and commit**

Append `## Device capture` to the spec: per screen, package name and the matched strings. If any screen does not fit the rules in Task 2, STOP and show the difference before going on.

```bash
git add docs/superpowers/specs/2026-12-28-uninstall-guard-design.md docs/superpowers/plans/2026-12-28-uninstall-guard.md
git commit -m "docs: uninstall guard design, plan and device capture"
```

---

### Task 2: Protected screen matcher

**Files:**
- Create: `main/ProtectedScreenMatcher.kt`
- Test: `test/ProtectedScreenMatcherTest.kt`

**Interfaces:**
- Produces:
  - `object ProtectedScreenMatcher`
  - `val PACKAGES: Set<String>` = `com.android.settings`, `com.android.packageinstaller`, `com.google.android.packageinstaller`, `com.samsung.android.packageinstaller`, `com.sec.android.app.launcher` (leave the launcher out, with its rule and test, if Task 1 found no dialog of its own)
  - `fun isProtectedScreen(packageName: String, texts: List<CharSequence>, appLabel: String, serviceDescription: String): Boolean`

Rules by package (`ignoreCase` for `Force stop`, `Uninstall`, `uninstall`; `appLabel` is case-sensitive):

| Package | Matches when |
|---------|--------------|
| Settings | (a text equals `appLabel` AND a text equals `Force stop` or `Uninstall`) OR a text contains `serviceDescription` |
| Package installers | a text equals `appLabel` AND a text contains `uninstall` |
| One UI Home | one single text contains both `uninstall` and `appLabel` as whole words |
| anything else | never |

"Equals" means after `trim()`.

- [ ] **Step 1: Write the failing tests** (replace fixture strings with captured ones where Task 1 differs)

```kotlin
package com.twohandslifted.dnslock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtectedScreenMatcherTest {

    private val label = "DNS Lock"
    private val description = "Keeps DNS settings locked while protection is on."
    private val settings = "com.android.settings"
    private val installer = "com.google.android.packageinstaller"
    private val launcher = "com.sec.android.app.launcher"

    private fun matches(packageName: String, vararg texts: String) =
        ProtectedScreenMatcher.isProtectedScreen(packageName, texts.toList(), label, description)

    @Test fun ownAppInfoMatches() {
        assertTrue(matches(settings, "App info", "DNS Lock", "Uninstall", "Force stop"))
    }

    @Test fun otherAppInfoDoesNotMatch() {
        assertFalse(matches(settings, "App info", "Maps", "Uninstall", "Force stop"))
    }

    @Test fun similarlyNamedAppDoesNotMatch() {
        assertFalse(matches(settings, "DNS Locker", "Uninstall", "Force stop"))
        assertFalse(matches(installer, "DNS Locker", "Do you want to uninstall this app?"))
        assertFalse(matches(launcher, "Uninstall DNS Locker?"))
    }

    @Test fun appListWithUninstallProseDoesNotMatch() {
        assertFalse(matches(settings, "Apps", "DNS Lock", "Uninstall apps you no longer use"))
    }

    @Test fun ownAccessibilityPageMatches() {
        assertTrue(matches(settings, "DNS Lock", "Off", description))
    }

    @Test fun accessibilityListDoesNotMatch() {
        assertFalse(matches(settings, "Installed apps", "DNS Lock", "On"))
    }

    @Test fun ownUninstallPromptMatches() {
        assertTrue(matches(installer, "DNS Lock", "Do you want to uninstall this app?", "Cancel", "OK"))
    }

    @Test fun ownUpdatePromptDoesNotMatch() {
        assertFalse(matches(installer, "DNS Lock", "Do you want to update this app?", "Cancel", "Update"))
    }

    @Test fun launcherUninstallDialogMatches() {
        assertTrue(matches(launcher, "Uninstall DNS Lock?", "Cancel", "OK"))
    }

    @Test fun launcherMenuForAnotherAppDoesNotMatch() {
        assertFalse(matches(launcher, "DNS Lock", "Maps", "Uninstall", "App info"))
    }

    @Test fun unwatchedPackageNeverMatches() {
        assertFalse(matches("com.example.other", "DNS Lock", "Uninstall", "Force stop"))
    }
}
```

- [ ] **Step 2: Run to verify failure**

Run: `./gradlew :app:testDebugUnitTest --tests "*ProtectedScreenMatcherTest"`
Expected: FAIL, `Unresolved reference: ProtectedScreenMatcher`

- [ ] **Step 3: Implement `ProtectedScreenMatcher` in `main/ProtectedScreenMatcher.kt`** per the table.

- [ ] **Step 4: Run to verify pass**

Run: `./gradlew :app:testDebugUnitTest`
Expected: BUILD SUCCESSFUL

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/twohandslifted/dnslock/ProtectedScreenMatcher.kt app/src/test/java/com/twohandslifted/dnslock/ProtectedScreenMatcherTest.kt
git commit -m "feat: recognise DNS Lock's own app info, accessibility and uninstall screens"
```

---

### Task 3: Per-screen overlay text, overlay on Private DNS

**Files:**
- Modify: `main/LockOverlay.kt`
- Modify: `main/DnsLockAccessibilityService.kt` (`onAccessibilityEvent`, `blockWithBack`, `pollBrowser`)

**Interfaces:**
- Produces:
  - `LockOverlay.show(@StringRes textRes: Int)` — sets the text even when already attached; still idempotent and never throws
  - `private fun blockWithBack(packageName: String, overlayText: Int)`

- [ ] **Step 1: Change `LockOverlay.show`** to take `textRes`.

- [ ] **Step 2: Route every block through the overlay**

Drop the early `performBack()` branch in `blockWithBack`: all packages get overlay, poll, BACK cooldown. Browser and Settings DNS matches pass `R.string.lock_overlay_text`. An event with a null package name is ignored.

Settings DNS detection stays event-based. Do NOT re-check it from the node tree: the screen behind the dialog also shows a "Private DNS" row, so a tree check would BACK out repeatedly. Its poll therefore reads as clean and the overlay drops after the 1 s minimum.

- [ ] **Step 3: Verify**

Run: `./gradlew :app:testDebugUnitTest :app:assembleDebug`
Expected: BUILD SUCCESSFUL

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/twohandslifted/dnslock
git commit -m "feat: show lock overlay when dismissing the Private DNS dialog"
```

---

### Task 4: Wire the guard into the service

**Files:**
- Modify: `main/DnsLockAccessibilityService.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Modify: `app/src/main/res/xml/accessibility_service_config.xml`

**Interfaces:**
- Consumes: `ProtectedScreenMatcher.PACKAGES`, `.isProtectedScreen(...)` (Task 2); `blockWithBack(packageName, overlayText)` (Task 3)

- [ ] **Step 1: Add strings and config**

`strings.xml`:

```xml
<string name="protected_overlay_text">DNS Lock is protected. Turn off the lock in the app first.</string>
<string name="accessibility_service_description">Keeps your DNS settings, and DNS Lock itself, locked while protection is on. Screen text is checked only to recognise the screens it guards, and is never stored.</string>
```

Config: add `android:description="@string/accessibility_service_description"` and add the `ProtectedScreenMatcher.PACKAGES` entries to `android:packageNames` (Settings is already there).

- [ ] **Step 2: Extend the service**

- `isGateOpen`: true for every package in `ProtectedScreenMatcher.PACKAGES`.
- One "does the active window show a blocked screen" function for browsers and protected packages, keeping the existing check that the root's package equals the one asked about. Protected packages use `collectVisibleText(root)` with `appLabel = getString(R.string.app_name)`.
- Event path: protected packages are candidates on the same terms as browsers (state change always, content change throttled, and content change extends the poller by `RECHECK_WINDOW_MS`). A Settings DNS event match is tried first and keeps `lock_overlay_text`; guard matches use `protected_overlay_text`.
- Poll path (rename `pollBrowser` to `pollScreen`): evaluate the **foreground** window's package, not the poll key, so that pollers for two packages cannot disagree and drop each other's overlay early. Re-arm under the poll key.
- Rename `keepWatchingBrowserAfterContentChange` and `browserShowsDnsScreen` to match their wider job.

- [ ] **Step 3: Verify**

Run: `./gradlew :app:testDebugUnitTest :app:assembleDebug`
Expected: BUILD SUCCESSFUL

- [ ] **Step 4: Commit**

```bash
git add app/src/main
git commit -m "feat: guard app info, accessibility switch and uninstall while locked"
```

---

### Task 5: Verify on the S24

**Files:**
- Modify: `docs/superpowers/specs/2026-12-28-uninstall-guard-design.md` (status, `## Device verification`)

- [ ] **Step 1: Install and turn the lock on**

Run: `./gradlew :app:installDebug`. Check DNS Lock is still in `adb shell settings get secure enabled_accessibility_services`; the user turns the lock on (PIN typed by them).
Do not `force-stop` the app: it removes the accessibility grant. If the guard misbehaves and traps a screen, `adb uninstall com.twohandslifted.dnslock` is the way out.

- [ ] **Step 2: Check each row, watching `adb logcat -s DnsLockService`**

| Action, lock on | Expected |
|-----------------|----------|
| Open our App Info (also from launcher long-press) | overlay, back out |
| Lock off: open our App Info, scroll to the bottom, go Home. Lock on: return via Recents | known gap (see spec): stays open |
| App Info → Storage, and Settings → Storage → DNS Lock | overlay, back out; Clear data unreachable |
| Accessibility → DNS Lock in landscape and at the largest font | overlay, back out |
| Settings → Accessibility → Installed apps | list opens |
| …then DNS Lock | overlay, back out |
| Uninstall prompt (intent, launcher) | overlay, prompt closed, app still installed |
| App Info and uninstall prompt of another app | open normally |
| Push the APK to Download, open it in My Files | update prompt stays; update succeeds |
| Private DNS dialog | overlay, back out once |
| Chrome and Firefox DNS screens | as before |
| Turn lock off with PIN, repeat the first four | everything opens |

- [ ] **Step 3: Record results and commit**

Write only what was actually run; mark anything skipped as not verified. Set the spec status to Implemented only if every row passed.

```bash
git add docs/superpowers/specs/2026-12-28-uninstall-guard-design.md
git commit -m "docs: record uninstall guard device verification"
```
