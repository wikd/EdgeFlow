## EdgeFlow Pro 1.50

### What's New
- **8-Bit Icon Pack & Pixel-Octagon Tiles:** Added crisp 8-bit Monochrome Cyan pixel sprites for all built-in system actions and folder presets, paired with stepped pixel-octagon button backgrounds—plus a toggle under **Global Settings → Icon Style & Visuals** to switch back to the default vector icons anytime.
- **Collapsible Accordion Settings:** All settings cards across **Edges**, **Pie**, **Sliders**, and **Global** now start collapsed with live status summary pills. On the **Pie** tab, the interactive Pie editor stays open at the top and tapping a slice auto-expands **Arc Counts, Size & Labels** while keeping Inner/Outer Arc lists collapsed until tapped.
- **Pie Arc Remove Confirmation:** Added a confirmation dialog when removing items from the Inner or Outer Arc lists.
- **One-Handed Pointer Improvements:**
  - Cursor now stays active after clicks until the circle timer expires or you tap anywhere outside the circle (in both Mode 1 and Mode 2).
  - Added **Cursor Spawn Offset** defaulting to **left of the thumb** (`-80dp, 0dp`) with a live draggable preview box, quick presets (**Left**, **Up-Left**, **Above**, **Right**), and X/Y `dp` sliders.
  - Simplified pointer controls by removing the 2nd-finger tap option.
- **Android 7.0+ Support & Faster Wake:** Lowered `minSdk` to **24 (Android 7.0 Nougat)** with `SDK_INT` fallbacks, added an `ACTION_SCREEN_ON` / `ACTION_USER_PRESENT` wake receiver, and added the live version number (`EdgeFlow Pro 1.50`) to the main header.
