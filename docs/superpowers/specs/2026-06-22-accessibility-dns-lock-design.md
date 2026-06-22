# DNS Lock — Accessibility Service Design

**Date:** 2026-06-22  
**Project:** `com.twohandslifted.dnslock`  
**Status:** Approved

---

## Problem

Android allows any user to navigate to Settings → More connection settings → Private DNS and change or clear the DNS-over-TLS hostname. This app prevents that by detecting the Private DNS screen and immediately dismissing it when the lock is enabled.

Target users: family members (parental control) and the device owner themselves (self-accountability).

---

## Approach

Use Android's `AccessibilityService` API to listen for `TYPE_WINDOW_STATE_CHANGED` events scoped to `com.android.settings`. When the event matches a known Private DNS screen class name and the lock is enabled, fire `GLOBAL_ACTION_BACK` to dismiss the screen.

No root required. No MDM/Device Owner provisioning required. Works on Android 7+ (minSdk 24).

---

## Components

### `DnsLockAccessibilityService`

Extends `AccessibilityService`. Registered in manifest:

```xml
<service
    android:name=".DnsLockAccessibilityService"
    android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"
    android:exported="true">
    <intent-filter>
        <action android:name="android.accessibilityservice.AccessibilityService"/>
    </intent-filter>
    <meta-data
        android:name="android.accessibilityservice"
        android:resource="@xml/accessibility_service_config"/>
</service>
```

`res/xml/accessibility_service_config.xml`:

```xml
<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
    android:packageNames="com.android.settings"
    android:accessibilityEventTypes="typeWindowStateChanged"
    android:accessibilityFeedbackType="feedbackGeneric"
    android:notificationTimeout="100"
    android:canRetrieveWindowContent="false"/>
```

Key attributes:
- `packageNames="com.android.settings"` — scoped; service only fires for Settings app
- `canRetrieveWindowContent="false"` — minimizes battery/privacy impact

**Logic:**

```
onAccessibilityEvent(event):
  if event.type != TYPE_WINDOW_STATE_CHANGED → return
  if !lockRepository.isLocked() → return
  if !isDnsScreen(event) → return
  performGlobalAction(GLOBAL_ACTION_BACK)
```

**`isDnsScreen()` — OEM class name table (initial):**

| OEM | Class fragment to match |
|-----|------------------------|
| OEM | Class fragment | Extra guard |
|-----|---------------|-------------|
| Stock Android / Pixel | `PrivateDnsModeDialogPreference` | none needed |
| Samsung One UI | `NetworkingSettingsActivity` | AND `event.text.any { it.contains("Private DNS") }` |
| Fallback | any | `event.text.any { it.contains("Private DNS") }` |

`event.getText()` returns `List<CharSequence>` — use `.any { it.contains("Private DNS") }`.

Samsung class `NetworkingSettingsActivity` is broad (covers multiple networking screens). The extra text guard prevents false-positives on unrelated Samsung settings screens.

Fail-safe: if no class matches and text guard fails, do NOT fire BACK. False-negative (user slips through) is acceptable. False-positive (closing unrelated screens) is not.

---

### `LockRepository`

Single source of truth for lock state and PIN.

**Interface:**
- `isLocked(): Boolean`
- `setLocked(locked: Boolean)`
- `isPinSet(): Boolean`
- `setPin(rawPin: String)`
- `verifyPin(rawPin: String): Boolean`

**Storage:** `SharedPreferences` (unencrypted for now).

**PIN storage:** SHA-256 hash + random 16-byte salt. Both stored as Base64 strings. Raw PIN never persisted.

---

### `MainActivity`

Single-screen UI:

- **Lock toggle** (`Switch`) — disabled until PIN is set
- **Accessibility permission status** — green check or yellow warning banner
- **"Enable in Accessibility Settings" button** — opens `Settings.ACTION_ACCESSIBILITY_SETTINGS` when not enabled
- **PIN setup prompt** — shown on first launch before toggle is available. Flow: enter PIN → confirm PIN → if match, `lockRepository.setPin(pin)` → toggle becomes enabled. User cannot enable lock without completing PIN setup.

**Accessibility check:**
```kotlin
Settings.Secure.getString(contentResolver, ENABLED_ACCESSIBILITY_SERVICES)
    .contains(packageName)
```

Polled in `onResume()` so status updates after user returns from Settings.

---

### `PinEntryDialog`

Modal dialog (or `DialogFragment`) shown when user attempts to disable the lock.

- PIN input field (numeric, masked)
- Confirm button → `lockRepository.verifyPin()` → if correct, `setLocked(false)`
- Wrong PIN → show inline error, stay locked
- Cancel → stay locked

---

## Data Flow

```
[User opens Settings → Private DNS]
        │
        ▼
DnsLockAccessibilityService.onAccessibilityEvent()
        │
        ├─ lockRepository.isLocked() == false → do nothing
        │
        └─ isLocked() == true
                │
                ├─ isDnsScreen() == false → do nothing
                │
                └─ isDnsScreen() == true
                        │
                        ▼
               performGlobalAction(GLOBAL_ACTION_BACK)
                        │
                        ▼
                [Dialog dismissed]
```

---

## Error Handling

| Scenario | Behavior |
|----------|----------|
| Accessibility service not enabled | MainActivity shows warning banner; no crash |
| PIN not set | Lock toggle disabled until PIN configured |
| `performGlobalAction` returns false | Log warning; no crash; service may have unbound transiently |
| OEM class name not in table | BACK not fired; user can access DNS screen (safe fail) |
| App force-stopped | Lock state persists in prefs; service re-binds automatically on next Settings open |

---

## Testing

**Unit tests:**
- `isDnsScreen()` with known class name strings for each OEM row
- `LockRepository`: set/get lock state, PIN hash round-trip, wrong PIN rejection

**Manual (real device required):**
1. Enable lock → open Settings → Private DNS → verify screen dismissed immediately
2. Disable lock with correct PIN → open Private DNS → verify screen stays open
3. Attempt disable with wrong PIN → verify lock stays engaged
4. Force-stop app → open Settings → Private DNS → verify lock still active (service re-binds)
5. Revoke Accessibility permission → verify MainActivity shows warning

---

## Out of Scope

- Encrypted storage for PIN/lock state
- Bypass timer / temporary unlock
- Specific DNS hostname enforcement (app only blocks the screen; does not read or set the hostname)
- Multi-user / work profile support
- OEM class names beyond initial table (to be expanded via testing on real devices)
