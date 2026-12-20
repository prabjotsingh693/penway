# Penway — plan

An Air Command–style power tool for the S Pen on the **Galaxy Tab S9 FE+**.
Native Android app: Kotlin, Jetpack Compose for the UI, a custom low-latency canvas for ink.

---

## 0. Hardware reality check (this shapes everything)

The Tab S9 FE+ S Pen is a **passive pen with no Bluetooth**. That means:

| Works | Does not work |
|---|---|
| Pen tip touch, pressure, tilt, hover (pen ~1 cm above screen) | Air actions (wave/flick gestures in the air) |
| Side button **while touching or hovering** | Side button as a remote from across the room |
| Telling pen from finger (`TOOL_TYPE_STYLUS`) for palm rejection | Samsung S Pen Remote SDK (needs a BLE pen) |
| | Pen detach/attach events (the FE pen attaches magnetically) |

Android also lets a normal app see pen events **only inside its own windows**. So Penway doesn't try to
listen to the pen everywhere. Instead it puts small windows of its own on screen that the pen can hit:

1. **Pen Dock**: a thin handle on the screen edge. Hovering the pen over it (or tapping it) opens the menu.
   Fingers can still use the rest of the screen normally.
2. **Overlay modes**: full-screen layers that only exist while you're using a tool (Screen Write, Smart Select…).
3. **Quick Settings tiles**: one-tap launch from the notification shade.

System actions (screenshot, back, home, split screen…) go through an **Accessibility Service**, which is also
what lets Penway take silent screenshots (`AccessibilityService.takeScreenshot`, Android 11+) with no
"start recording?" prompt every time.

---

## 1. Features

### Triggers: how you call Penway
- **Hover the edge handle** → radial menu opens under the pen (the Air Command replacement).
- **Side button + tap on the handle** → your chosen instant action (default: screenshot).
- **Pen gestures on the handle**: hold the side button and draw a shape on the gesture pad:
  `V` screenshot · `○` Smart Select · `↑` home · `←` back · `Z` quick note (all remappable).
- **Quick Settings tiles**: Screenshot, Screen Write, Quick Note, Smart Select.
- Handle position, size, opacity, side and auto-hide are all adjustable. It can stay on top of full-screen apps or hide in them.

### Capture
- **Instant screenshot**: silent capture, saved to `Pictures/Penway`, with a small preview you can tap to edit.
- **Screen Write**: freezes the screen and lets you write on it with pressure-sensitive pen, highlighter and eraser, then crop, save, share or copy.
- **Smart Select**: draw a rectangle, lasso or oval with the pen and act on the selection:
  - save, share, or copy to the clipboard
  - **Pin to screen**: a floating, movable sticky image that stays on top
  - **Extract text** (OCR, on-device) → copy
  - **Translate** the selected text (on-device)
- **Scroll capture** (long screenshot): auto-scrolls and stitches the frames.
- **Screen recording with live drawing** (uses MediaProjection; the one feature that asks permission each time).

### Write and draw
- **Quick Note**: a floating note window over any app with pressure ink, palm rejection, side button = eraser, undo/redo and lasso move. Notes save automatically.
- **Write Anywhere**: write in a floating pad and it turns into text typed into whatever text field is focused. Uses on-device handwriting recognition, English plus Hindi.
- **Screen-off / lock-screen memo**: a tile on the lock screen opens a black canvas, like Samsung's screen-off memo.
- **Notes library**: list, search the recognized text, export to PNG or PDF, share.

### Pen utilities
- **Magnifier**: a lens that follows the pen hover over a frozen screen, from 2× to 6×.
- **Color picker**: hover over any pixel to copy its HEX/RGB. Built for design and front-end work.
- **Ruler / straight-line snap** in every canvas: hold the pen still at the end of a stroke and it straightens.
- **Glance**: shrink the current app to a thumbnail and hover over it to peek (stretch goal).

### Settings
- Remap the radial menu, the button actions and the gesture → action table.
- Pressure curve, stroke smoothing, default colors and widths.
- Save location, file name pattern, auto-copy after capture.
- Backup/restore settings as JSON.

---

## 2. Architecture

```
app/
 ├─ ui/              Compose screens: onboarding, settings, notes library, editor
 ├─ service/
 │   ├─ PenwayAccessibilityService   ← screenshots, global actions, text insertion, owns the overlays
 │   └─ tiles/                       ← Quick Settings tiles
 ├─ overlay/         Pen Dock handle, radial menu, gesture pad, pin-to-screen windows
 ├─ ink/             InkCanvasView: stylus-only input, pressure → width, motion prediction,
 │                   button-as-eraser, undo stack, stroke model (serializable)
 ├─ capture/         screenshot, crop/lasso, scroll stitching, MediaProjection recorder
 ├─ ml/              ML Kit: text recognition, translation, digital ink recognition (all on-device)
 ├─ gesture/         $1 unistroke recognizer for pen-gesture shapes
 └─ data/            Room (notes, captures index), DataStore (settings)
```

- **minSdk 30** (silent screenshot API), **targetSdk 35**. The Tab S9 FE+ runs Android 14 or newer.
- Strokes are drawn on a custom `View` with `MotionEvent` history and prediction, so ink stays low-latency.
- No network permission is needed for core features. ML models are bundled or downloaded once by ML Kit.

## 3. Build and deploy

- Repo: `prabjotsingh693/penway`.
- **GitHub Actions** builds the APK on every push to `main`. Each tagged version (`v0.1.0`…) becomes a
  **GitHub Release with a signed APK attached**, so you download and install it on the tablet.
  Tip: install [Obtainium](https://github.com/ImranR98/Obtainium) on the tablet and point it at the repo to get updates automatically.
- Signing: until a real key is added as GitHub Actions secrets, CI signs with one cached debug key so updates
  install over each other. The key never goes in the repo. See README.

## 4. One-time setup on the tablet

1. Install the APK.
2. **Allow restricted settings**: Android blocks Accessibility for sideloaded apps until you do this:
   Settings → Apps → Penway → ⋮ → *Allow restricted settings*.
3. Turn on Penway in Settings → Accessibility → Installed apps.
4. Exclude Penway from battery optimization (Samsung kills background services aggressively).
5. Optional: in Settings → Advanced features → S Pen, turn off Samsung's **Air command** floating icon so the two menus don't fight over the side button.

Penway's onboarding screen walks through all of this with deep links.

## 5. Roadmap

| Version | Scope |
|---|---|
| **v0.1** | Project skeleton, CI → APK release, onboarding/permissions, Accessibility Service, Pen Dock + radial menu, instant screenshot, Screen Write, Quick Settings tiles |
| **v0.2** | Smart Select (rect/lasso) + save/share/copy/pin, Quick Note + notes library, ink engine polish (pressure curve, eraser button, undo) |
| **v0.3** | Pen gestures on the gesture pad, magnifier, color picker, OCR text extract |
| **v0.4** | Write Anywhere (handwriting → text in any field), translate, lock-screen memo |
| **v0.5** | Scroll capture, screen recording with drawing, PDF export, Glance |

## 6. Known limits

- Penway can't react to the pen everywhere on screen. It reacts only on its own handle and windows (an Android security rule).
- Some apps block screenshots (banking, Netflix…). Captures there come out black, the same as with Samsung's tools.
- Samsung's own Air command may also open on a side-button press while hovering. Turn it off if it gets in the way.
