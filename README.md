# DNS Lock

Android app that keeps the device's Private DNS settings (and Chrome / Firefox secure DNS) locked behind a PIN.

## Install and update with Obtainium

Add `https://github.com/navhaxs/AndroidDNSLock` as an app source in [Obtainium](https://obtainium.imranr.dev/).

A release build cannot be installed over a debug build (different signing key). Uninstall the debug build first; this clears the PIN.

If the accessibility toggle is greyed out after installing, open App info > menu > Allow restricted settings.

## Releasing

One-time: run `pwsh scripts/setup-signing.ps1` to create the signing key and set the repository secrets.

Then push a version tag:

```
git tag v1.0
git push origin v1.0
```

GitHub Actions runs the unit tests, builds the signed APK and attaches it to a release. A manual run of the
workflow builds a `-dev` APK as an artifact without creating a release.
