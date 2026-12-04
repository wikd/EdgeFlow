# EdgeFlow Pro — Fast, Lightweight Android 7.0+ Edge Gestures

**EdgeFlow** is a pure-native Kotlin Android application (`minSdk = 24` / Android 7.0 Nougat, `targetSdk = 35` / Android 15) built without heavy UI frameworks for instant response and minimal resource usage.

## Features
- **Custom Edge Trigger Zones & 3-Zone Split:** Independently enable and configure **Right**, **Left**, and **Bottom** zones (thickness, length, position offset, handle opacity, haptic feedback, global **Hide Trigger Zones**, and keyboard-aware hiding/clamping). Toggle **3-Zone Split** on **Right** or **Left** to divide the edge into **Top**, **Middle**, and **Bottom** sub-zones with a proportional `0%–100%` **Edge Track**, **Auto-Space**, independent gestures, and independent Pie Menus.
- **Rich Gesture Set:** Supports **Swipe Left/Right/Up/Down**, **Slide Down & Left/Right** (and **Slide Up & Left/Right**) L-gestures, **Swipe & Hold** (with neutral-return reset and Pie-Menu priority), **Tap**, **Double Tap**, and **Long Press**.
- **Two-Arc Floating Icon Menu:** Pure floating icons with **Default Vector** system icons (or optional **8-Bit Monochrome Cyan** pixel sprites, **Stepped Pixel-Octagon** tiles, and **Cyan Duotone 8-Bit App Icons** under **Global → Icon Style & Visuals**), default **5 inner / 7 outer** layout (**1–10** inner, **0–12** outer), **Overall Scale**, **Icon Size**, **Icon Closeness**, **Arc-to-Arc Distance**, **Icon Touch Padding**, and a dynamic **Hover Label Pill** above your finger.
- **Collapsible Accordion UI:** Clean expandable cards with summary pills and high-contrast switches across **Edges**, **Pie**, **Sliders**, and **Global** tabs (with the Pie editor open at top, auto-expanding Arc Counts on slice tap, and remove confirmation on Pie arc items).
- **One-Handed Pointer:** 8-bit cyan pixel arrow cursor for one-handed reach across large screens, featuring:
  - **Mode 1 (Release to Tap)** & **Mode 2 (Lift & Tap Pad)** with a configurable **Circle Timer** (`1000–8000ms`).
  - **Persistent Cursor:** Stays active after clicks so you can keep tapping or dragging the circle until it times out or you tap outside the circle.
  - **Cursor Spawn Offset:** Defaults to **left of your thumb** (`-80dp, 0dp`) with a live draggable preview box, quick presets (**Left**, **Up-Left**, **Above**, **Right**), and X/Y `dp` sliders.
  - Adjustable **Cursor Size**, **Opacity**, and screen-diagonal-normalized **Speed**.
- **Pie Folders:** Add **Folder** entries with custom names, **Folder Open Delay** (`50–600ms`), and custom built-in or app icons containing up to 8 items; pausing on a Folder opens a vertical floating icon column with a top **Back** arrow.
- **Floating App Search & Flow Recents:** Instant overlay search bar over any app with optional **Fuzzy App Search** (`ytm` → `YouTube Music`), plus optional floating **Flow Recents** popup anchored where your finger lifts.
- **Edge Sliders:** Drag along an edge for **Media Volume** or **Screen Brightness** with a live floating HUD.
- **System & Power Actions:** Back, Home, Recent Apps, Previous App, Notifications, Quick Settings, Screenshot (Android 9+), Toggle Wi-Fi, Toggle Bluetooth, Toggle Flashlight, Set Media Volume, Switch Keyboard, Lock Screen (Android 9+), Power Menu, Split Screen, Kill Foreground App (automated Force Stop), One-Handed Pointer, EdgeFlow Settings, Launch App, Launch Activity, and App Shortcut.
- **Keep Alive, Fast Wake & Backup/Restore:** Optional **Keep Alive Notification** (silent foreground service protection against Low Memory Killer), automatic background icon cache trimming, `ACTION_SCREEN_ON` / `ACTION_USER_PRESENT` wake receiver, live version header (`EdgeFlow Pro 1.54`), and versioned `.json` **Export / Restore Backup**.

## Building & Releasing
- **Cloud APK Build:** Push to `main` to build `EdgeFlow-release-apk` in **GitHub Actions**.
- **Automatic GitHub Release:** Push a version tag (e.g., `git tag v1.5.4 && git push origin v1.5.4`) to automatically publish a GitHub Release with `app-release.apk` and the contents of `RELEASE_NOTES.md` embedded directly in the release post.
- **Local Build:** Run `gradle assembleRelease` (JDK 17, Gradle 8.9, Android SDK API 35).

## Device Setup
1. Install `app-release.apk` on Android 7.0 or higher.
2. Tap **Enable Service** in the top-right status pill and enable **EdgeFlow Gesture Service** in Accessibility settings.
3. *(Optional)* Grant **Modify system settings** under **Sliders** if using the Screen Brightness edge slider, enable **Keep Alive Notification** under **Global → Behavior & Search** if needed, and set Battery Usage to **Unrestricted**.
