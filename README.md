# EdgeFlow — Fast, Lightweight Android 10+ Edge Gestures

**EdgeFlow** is a pure-native Kotlin Android application (`minSdk = 29` / Android 10, `targetSdk = 35` / Android 15) built without heavy UI frameworks for instant response and minimal resource usage.

## Features
- **Custom Edge Trigger Zones:** Independently enable and configure **Right**, **Left**, and **Bottom** zones (thickness, length, position offset, handle opacity, haptic feedback, and a global **Hide Trigger Zones** toggle).
- **Rich Gesture Set:** Supports **Swipe Left/Right/Up/Down**, **Slide Down & Left/Right** (and **Slide Up & Left/Right**) L-gestures, **Swipe & Hold** (inward/up/down), **Tap**, **Double Tap**, and **Long Press**.
- **Two-Arc Floating Icon Menu:** Pure floating circular badges and real app icons arranged in two customizable arcs (**1–10** inner icons, **0–12** outer icons) with **Overall Scale**, **Icon Size**, **Icon Closeness**, **Arc-to-Arc Distance**, **Icon Touch Padding**, and a dynamic **Hover Label Pill** above your finger.
- **Pie Folders:** Add **Folder** entries with custom names and icons (built-in or app icons) containing up to 8 items; pausing on a Folder opens a vertical floating icon column with a top **Back** arrow.
- **Floating App Search:** Instant overlay search bar over any app with optional **Fuzzy App Search** (`ytm` → `YouTube Music`).
- **Flow Recents:** Optional compact floating recent-apps popup anchored where your finger lifts.
- **Edge Sliders:** Drag along an edge for **Media Volume** or **Screen Brightness** with a live floating HUD.
- **System & Power Actions:** Back, Home, Recent Apps, Previous App, Notifications, Quick Settings, Screenshot, Toggle Wi-Fi, Toggle Bluetooth, Toggle Flashlight, Set Media Volume, Switch Keyboard, Lock Screen, Power Menu, Split Screen, Kill Foreground App (automated Force Stop), EdgeFlow Settings, Launch App, Launch Activity, and App Shortcut.
- **Backup & Restore:** Export and restore your entire configuration as a versioned `.json` file under **Global**.

## Building & Releasing
- **Cloud APK Build:** Push to `main` to build `EdgeFlow-release-apk` in **GitHub Actions**.
- **Automatic GitHub Release:** Push a version tag (e.g., `git tag v1.2.0 && git push --tags`) to automatically publish a GitHub Release with `app-release.apk` attached.
- **Local Build:** Open the `EdgeFlow` folder in Android Studio or run `gradle assembleRelease` (JDK 17, Gradle 8.9).

## Device Setup
1. Install `app-release.apk` on Android 10 or higher.
2. Tap **Enable Service** in the top-right status pill and enable **EdgeFlow Gesture Service** in Accessibility settings.
3. *(Optional)* Grant **Modify system settings** under **Sliders** if using the Screen Brightness edge slider.
