## EdgeFlow Pro 1.59

### What's New
- **Temporary Pie Disable (5s):** Added `Disable Pie (5s)` to the **Quick Actions** picker and a **Double-Tap Edge Disables Pie (5s)** toggle on the **Edges** tab, complete with a `"Pie disabled for 5s"` toast, live countdown HUD bar, and unit tests (`PieControllerTest`).
- **Root-First Kill Foreground App:** Automatically uses `su -c "am force-stop <pkg>"` for an instant silent kill on rooted devices, falling back seamlessly to the automated App Info → Force Stop sequence on non-rooted devices.
- **Resource & Memory Audit Optimizations:**
  - Lazy-loads **App Search** icons only when opened and releases cached bitmaps/views via `onTrimMemory(TRIM_MEMORY_BACKGROUND)` (`PieMenuOverlay`, `AppSearchOverlay`, `FlowRecentsOverlay`).
  - Debounced IME window IPC checks (`onAccessibilityEvent`) and deferred `SeekBar` JSON persistence to `onStopTrackingTouch` for zero-churn slider drags.
  - Added ViewHolder recycling + icon caching in `AppSearchActivity` and cleared all Android API deprecation warnings.
