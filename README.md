# EdgeFlow — Android 10+ Edge Gestures App

**EdgeFlow** is a native Kotlin + Jetpack Compose Android application (`minSdk = 29` / Android 10, `targetSdk = 35` / Android 15) inspired by Edge Gestures.

## Features
- **Custom Edge Trigger Zones:** Independently enable and configure **Left**, **Right**, and **Bottom** screen-edge zones (thickness in `dp`, length `%`, position offset `%`, visual indicator opacity, and haptic feedback).
- **Multi-Gesture Recognition:** Supports **Tap**, **Double Tap**, **Long Press**, **Swipe In**, **Swipe Up**, **Swipe Down**, and **Swipe & Hold**.
- **System & Navigation Actions:** Back, Home, Recent Apps, Previous App, Notifications, Quick Settings, Lock Screen, Power Menu, Split Screen, Toggle Flashlight, Open Pie Menu, and Launch Any Installed App.
- **Edge Sliders:** Drag along an enabled edge to adjust **Media Volume** or **Screen Brightness** with a live floating HUD.
- **Radial Pie Menu:** Up to 8 customizable slices for instant one-handed access to system actions or favorite apps.

## Building & Running
1. Open the `EdgeFlow` folder in **Android Studio** (Ladybug / 2024.2+ recommended).
2. Let Gradle sync (uses AGP `8.7.2`, Kotlin `2.0.21`, Gradle `8.9`).
3. Run on any physical device or emulator running **Android 10 (API 29) or higher**.
4. In the app:
   - Tap **Enable** on the **Accessibility Service Required** card and enable **EdgeFlow Gesture Service** in Android's Accessibility settings.
   - *(Optional)* If using the **Screen Brightness** edge slider, tap **Grant** to allow **Modify system settings** (`WRITE_SETTINGS`).
