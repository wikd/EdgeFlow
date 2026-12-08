## EdgeFlow Pro 1.62

### What's New
- **Redesigned 4-Tab Settings UI (`Edges | Pie | Pointer | Settings`):**
  - **Edges:** Absorbed per-edge **Slide Control** (`Disabled | Media Volume | Screen Brightness`) and the `Modify System Settings` permission banner, grouped **Swipe & Gestures** into **Swipes** and **Taps & Holds**, added dependent dimming on **Geometry & Feedback** (including a **Hide Trigger Zones** indicator), and kept **Double-Tap Edge Disables Pie (5s)** in the Edge & Zone card.
  - **Pie:** Separated **Per-Edge Pie Slices** (`Inner Arc` / `Outer Arc` counts, live preview, and slice list) from **Global Pie Appearance (All Edges)** (`Overall Scale`, `Icon Size`, `Icon Closeness`, `Arc-to-Arc Distance`, `Icon Touch Padding`, `Folder Open Delay`, `Show Hover Label Pill`).
  - **Pointer:** Dedicated tab for **One-Handed Pointer** mode selection (`Mode 1 | Mode 2`), live **Spawn Offset** preview/presets/sliders, and **Cursor Tuning**.
  - **Settings:** Organized **Appearance & Icons**, **Gestures & Sensitivity** (including **Edge Slider Sensitivity**), **App Behavior**, and **Backup & Reset** (with a reset confirmation dialog).
- **In-App Settings Search:** Added a `🔍` quick-filter dialog in the header to jump directly to any setting across all four tabs.
- **Resource & Memory Optimizations:**
  - Lazy-initialized overlays and background executors in `EdgeAccessibilityService`, removed `FLAG_HARDWARE_ACCELERATED` from static `EdgeTriggerView` windows, and tuned `CursorOverlay` to a 50ms tick.
  - Auto-recycles `PieMenuOverlay.cachedBitmap` after 15s of inactivity and hoisted 8-bit pixel sprites to the companion object.
- **UI Polish & Bug Fixes:**
  - Standardized `48dp` minimum touch targets, hairline dividers, and `onSaveInstanceState` preservation across rotation.
  - Restored the `use8BitIcons` guard in `PieMenuOverlay.drawActionIcon` so vector and 8-bit icon styles render cleanly.
- **Compound Slide Gestures (`SWIPE_DOWN_IN` / `SWIPE_UP_IN`):** Deferred vertical swipe & hold triggers until the sequential horizontal turn completes, anchored horizontal turn detection to the end of the vertical stroke (`downTurnOriginInward` / `upTurnOriginInward`) so straight vertical swipes never misfire as L-gestures, raised slider entry threshold when L-gestures are active, and fixed bottom-edge axis collision.
