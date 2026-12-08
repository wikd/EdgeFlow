# EdgeFlow Pro — Fast, Lightweight Android 7.0+ Edge Gestures

**EdgeFlow** is a pure-native Kotlin Android application (`minSdk = 24` / Android 7.0 Nougat, `targetSdk = 35` / Android 15) built without heavy UI frameworks for instant response and minimal resource usage.

## Features
- **Custom Edge Trigger Zones & 3-Zone Split:** Independently enable and configure **Right**, **Left**, and **Bottom** zones (thickness, length, position offset, handle opacity, haptic feedback, global **Hide Trigger Zones**, and keyboard-aware hiding/clamping). Toggle **3-Zone Split** on **Right** or **Left** to divide the edge into **Top**, **Middle**, and **Bottom** sub-zones with a proportional `0%–100%` **Edge Track**, **Auto-Space**, independent gestures, and independent Pie Menus.
- **Rich Gesture Set & 5s Pie Disable:** Supports **Swipe Left/Right/Up/Down**, **Slide Down & Left/Right** (and **Slide Up & Left/Right**) L-gestures, **Swipe & Hold** (with neutral-return reset and Pie-Menu priority), **Tap**, **Double Tap**, and **Long Press**—plus **Disable Pie (5s)** (assignable in Quick Actions or via the **Double-Tap Edge Disables Pie (5s)** toggle on the **Edges** tab) with a live countdown HUD bar.
- **Two-Arc Floating Icon Menu:** Pure floating icons with **Default Vector** system icons (or optional **8-Bit Monochrome Cyan** pixel sprites, **Stepped Pixel-Octagon** tiles, and **Cyan Duotone 8-Bit App Icons** under **Settings → Appearance & Icons**), default **5 inner / 7 outer** layout (**1–10** inner, **0–12** outer), **Overall Scale**, **Icon Size**, **Icon Closeness**, **Arc-to-Arc Distance**, **Icon Touch Padding**, and a dynamic **Hover Label Pill** above your finger.
- **Collapsible Accordion UI:** Clean expandable cards with summary pills and high-contrast switches across **Edges**, **Pie**, **Pointer**, and **Settings** tabs, plus a header **🔍 Settings Search** dialog, clear **Per-Edge vs. Global** Pie separation, and remove/reset confirmation dialogs.
- **One-Handed Pointer:** 8-bit cyan pixel arrow cursor for one-handed reach across large screens, featuring **Mode 1 (Release to Tap)** & **Mode 2 (Lift & Tap Pad)**, a configurable **Circle Timer** (`1000–8000ms`), persistent click mode until timeout or outside-circle tap, and **Cursor Spawn Offset** (defaulting to left of thumb with a live draggable preview box, quick presets, and X/Y `dp` sliders).
- **Pie Folders:** Add **Folder** entries with custom names, **Folder Open Delay** (`50–600ms`), and custom built-in or app icons containing up to 8 items; pausing on a Folder opens a vertical floating icon column with a top **Back** arrow.
- **Floating App Search & Flow Recents:** Instant overlay search bar over any app with optional **Fuzzy App Search** (`ytm` → `YouTube Music`), plus optional floating **Flow Recents** popup anchored where your finger lifts.
- **Edge Sliders:** Drag along an edge for **Media Volume** or **Screen Brightness** with a live floating HUD.
- **System & Power Actions:** Back, Home, Recent Apps, Previous App, Notifications, Quick Settings, Screenshot (Android 9+), Toggle Wi-Fi, Toggle Bluetooth, Toggle Flashlight, Set Media Volume, Switch Keyboard, Lock Screen (Android 9+), Power Menu, Split Screen, **Kill Foreground App** (instant `su` force-stop if rooted, automated App Info Force Stop otherwise), Disable Pie (5s), One-Handed Pointer, EdgeFlow Settings, Launch App, Launch Activity, and App Shortcut.
- **Low-Memory Protection & Backup/Restore:** Lazy icon loading, `onTrimMemory` cache trimming, optional **Keep Alive Notification** (silent foreground service protection), `ACTION_SCREEN_ON` / `ACTION_USER_PRESENT` wake receiver, live version header (`EdgeFlow Pro 1.62`), and versioned `.json` **Export / Restore Backup**.

## Building & Releasing
- **Cloud APK Build:** Push to `main` to build `EdgeFlow-release-apk` in **GitHub Actions**.
- **Automatic GitHub Release:** Push a version tag (e.g., `git tag v1.6.2 && git push origin v1.6.2`) to automatically publish a GitHub Release with `app-release.apk` and the contents of `RELEASE_NOTES.md` embedded directly in the release post.
- **Local Build & Tests:** Run `gradle test assembleRelease` (JDK 17, Gradle 8.9, Android SDK API 35).

## Device Setup
1. Install `app-release.apk` on Android 7.0 or higher.
2. Tap **Enable Service** in the top-right status pill and enable **EdgeFlow Gesture Service** in Accessibility settings.
3. *(Optional)* Grant **Modify system settings** under **Edges → Slide Control** if using the Screen Brightness edge slider, enable **Keep Alive Notification** under **Settings → App Behavior** if needed, and set Battery Usage to **Unrestricted**.
