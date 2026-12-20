# Penway

Air Command–style power tool for the S Pen on the **Galaxy Tab S9 FE+**. The Tab S9 FE+ pen has no Bluetooth, so Penway puts its own handle on the screen edge for the pen to hit.

**v0.1**
- **Pen Dock:** a thin handle on the screen edge.
  - Hover the pen over it to open a radial menu.
  - Hold the side button and tap it for an instant action.
  - Drag it with a finger to move it.
- **Radial menu:** Screenshot, Screen Write, Back, Home, Recents, Split screen, Notifications, Settings.
- **Silent screenshots:** saved to `Pictures/Penway`, with a floating preview you tap to edit or share.
- **Screen Write:** freezes the screen and lets you write on it.
  - Pressure-sensitive pen, highlighter and eraser. Hold the side button to erase.
  - Undo and redo, then copy, share or save.
- **Quick Settings tiles:** Pen screenshot, Screen Write, and Dock on/off.
- **Pen test pad:** shows pressure, tilt and side-button state live.

See [PLAN.md](PLAN.md) for the full feature plan and roadmap.

## Install

1. Open **Releases** and download the latest `Penway-*.apk` onto the tablet. Install it, allowing installs from your browser or file manager if asked.
2. Open Penway and follow the four setup steps. The key one is **App info → ⋮ → Allow restricted settings**. Without it, Android won't let you turn on Penway's Accessibility service.

## Build

GitHub Actions builds the APK on every push to `main` (download it from the run's artifacts) and runs the end-to-end suite on an Android 14 tablet emulator.

To release: bump the number in `VERSION` and update `RELEASE_NOTES.md`, then push to `main`. CI creates the `vX.Y.Z` tag and a GitHub Release with the APK attached.

Locally: `./gradlew assembleRelease` (JDK 17 and the Android SDK are required).

### Signing

Until you add a real key, CI signs every build with one cached debug key, so updates install over each other. It's fine for personal use. For a permanent key, add these repository secrets:
- `PENWAY_KEYSTORE_B64`: the base64-encoded `.jks` file
- `PENWAY_KEYSTORE_PASSWORD`
- `PENWAY_KEY_ALIAS`
- `PENWAY_KEY_PASSWORD`

Switching keys means uninstalling once.

## Stack

Kotlin, Jetpack Compose (app UI), custom Views (ink and overlays), and an AccessibilityService for silent `takeScreenshot` and global actions. minSdk 30, targetSdk 35.
