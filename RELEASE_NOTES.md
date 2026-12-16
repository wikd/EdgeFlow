## EdgeFlow Pro 1.85

### What's New
- **Side-Aware Pointer Dismiss (`×`):** The `×` dismiss circle now appears in the lower-right when activated from the right edge/pie, lower-left when activated from the left edge/pie, and bottom-center from the bottom edge.
- **Instant Mode Swap & Faster Settings Apply:** Switching between Pointer Mode 1 and Mode 2 now updates the UI and live accessibility service immediately while saving settings in the background.
- **Disable Edge (5s):** Replaced **Disable Pie (5s)** with **Disable Edge (5s)** (`Edge Off 5s`), temporarily hiding all edge trigger zones for 5 seconds with a live countdown HUD so touches pass straight through to the screen.
- **Mode 2 Pointer & Cleaner Edges Tab:** Tightened Mode 2 (`Lift & Tap Pad`) so releasing after any drag or hold never auto-taps, and removed the redundant **Double-Tap Edge Disables Pie (5s)** toggle (assign **Disable Pie (5s)** directly to any gesture instead).
- **One-Handed Pointer Dismiss Circle (`×`):** Added a bottom-center `×` circle target when the cursor is active—drag your thumb onto it and release (or tap it directly) to cancel the tap and dismiss the cursor.
- **Unobstructed Ring Handles (`DirectPieEditorView`):** Moved the `⇄` Scale and Ring Gap handles to the clear start end of each arc (opposite the `+` slots) and gave slices first touch priority so handles never block tapping or dragging any slice.
- **Direct-Pie Icons & Scroll-to-Freeze Header:** The B1-C Pie editor now renders real app icons and action symbols inside each circle instead of text, and scrolling up smoothly tucks the top edge bar away until the Pie hits the top—freezing the Pie in place while you scroll Presets and Fine-Tune settings underneath.
- **Direct-Pie Drag & Drop Editor (B1-C) + Instant Classic Rollback:** Drag slices directly on the live Pie canvas to swap positions, move between Inner and Outer arcs, or drop on the trash zone; tap dashed `+` slots on either arc to add items; drag the cyan `⇄` ring handles to resize Scale and Ring Gap live; use corner `−` / `+` steppers and 1-tap Presets; or switch back to **Classic** anytime via the **Direct (B1-C) | Classic** toggle at the top of the **Pie** tab.
- **Redesigned Arc & Pie Menu Editor (Visual Arc Builder):** Replaced long vertical slice lists and count sliders with compact 4-column **Inner Arc** and **Outer Arc** icon trays, instant `−` / `+` steppers, a tap-to-select action bar (`◀`, `▶`, `→ Outer` / `→ Inner`, `Edit`, `Name`, `✕`), a collapsible live preview toggle, and 1-tap **Compact / Balanced / Large** size presets.
- **One-Handed Pointer Fixes:** Improved tap reliability when releasing your finger or tapping the touch pad, and made sure the cursor works smoothly whether launched from the Pie Menu or directly from an edge gesture.
- **Sticky Pie Editor Preview:** The live Pie Menu preview now stays pinned at the top while you scroll through your settings so you can see every change in real time.
- **Left-Edge Pie Preview Fix:** Fixed the Pie Menu editor preview to fan out properly on the left, right, or bottom edge just like it does on screen.
- **Independent Settings per Pie:** Scale, icon size, spacing, arc distance, touch padding, folder delay, hover labels, and cursor spawn offsets are now saved separately for each edge and zone.
- **Single-Tap Section Sliders:** Tapping a settings card now expands directly into its sliders and options without needing a second tap.
- **Cleaner Settings Layout:** Reorganized Settings into clearer sections with quick in-app search (`🔍`) and a version footer.
- **Smoother Performance & Lower Memory Use:** Faster icon loading and lighter memory usage across the Pie Menu, App Search, and background service.
- **Per-App Pies & Per-App Gestures (Beta):** Customize gestures, disable EdgeFlow, or build custom Pie Menus for individual apps under **Settings → Per-App Rules**. *(This feature is currently in Beta.)*
