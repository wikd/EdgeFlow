package com.edgeflow.gestures.model

enum class EdgeSide(val displayName: String) {
    LEFT("Left Edge"),
    RIGHT("Right Edge"),
    BOTTOM("Bottom Edge")
}

enum class EdgeSlot(val displayName: String, val shortName: String) {
    TOP("Top", "Top"),
    MIDDLE("Middle", "Mid"),
    BOTTOM("Bottom", "Bot")
}

enum class GestureType(val displayName: String, val description: String) {
    TAP("Tap", "Single tap on the edge zone"),
    DOUBLE_TAP("Double Tap", "Two quick taps (adds tap delay when enabled)"),
    LONG_PRESS("Long Press", "Press and hold on the edge zone"),
    SWIPE_IN("Swipe In", "Swipe inward from the edge (supports slide-to-pie)"),
    SWIPE_UP("Swipe Up", "Swipe upward along or from the edge"),
    SWIPE_DOWN("Swipe Down", "Swipe downward along or from the edge"),
    SWIPE_DOWN_IN("Swipe Down & In", "Slide down then inward (L-gesture)"),
    SWIPE_UP_IN("Swipe Up & In", "Slide up then inward (L-gesture)"),
    SWIPE_HOLD("Swipe & Hold", "Swipe inward and hold"),
    SWIPE_UP_HOLD("Swipe Up & Hold", "Swipe upward and hold"),
    SWIPE_DOWN_HOLD("Swipe Down & Hold", "Swipe downward and hold")
}

enum class ActionType(val displayName: String) {
    NONE("None"),
    BACK("Back"),
    HOME("Home"),
    RECENTS("Recent Apps"),
    PREVIOUS_APP("Previous App"),
    NOTIFICATIONS("Notifications"),
    QUICK_SETTINGS("Quick Settings"),
    LOCK_SCREEN("Lock Screen"),
    POWER_DIALOG("Power Menu"),
    SPLIT_SCREEN("Split Screen"),
    TOGGLE_FLASHLIGHT("Toggle Flashlight"),
    TAKE_SCREENSHOT("Screenshot"),
    TOGGLE_WIFI("Toggle Wi-Fi"),
    TOGGLE_BLUETOOTH("Toggle Bluetooth"),
    SET_MEDIA_VOLUME("Set Media Volume"),
    KILL_FOREGROUND_APP("Kill Foreground App"),
    APP_SEARCH("App Search"),
    SWITCH_KEYBOARD("Switch Keyboard"),
    OPEN_EDGEFLOW("EdgeFlow Settings"),
    OPEN_PIE_MENU("Open Pie Menu"),
    FOLDER("Folder"),
    POINTER("One-Handed Pointer"),
    DISABLE_PIE_5S("Disable Edge (5s)"),
    SCROLL_UP("Scroll Up"),
    SCROLL_DOWN("Scroll Down"),
    SCROLL_TOP("Scroll Top"),
    SCROLL_BOTTOM("Scroll Bottom"),
    CLIPBOARD_COPY("Copy"),
    CLIPBOARD_PASTE("Paste"),
    CLIPBOARD_CUT("Cut"),
    CLIPBOARD_SELECT_ALL("Select All"),
    LAUNCH_APP("Launch App"),
    LAUNCH_ACTIVITY("Launch Activity"),
    LAUNCH_SHORTCUT("App Shortcut")
}

enum class CursorMode(val displayName: String) {
    RELEASE_TAP("Mode 1: Release to Tap"),
    PAD_TAP("Mode 2: Lift & Tap Pad")
}

enum class SliderMode(val displayName: String) {
    NONE("Disabled"),
    MEDIA_VOLUME("Media Volume"),
    BRIGHTNESS("Screen Brightness")
}

data class GestureAction(
    val type: ActionType = ActionType.NONE,
    val packageName: String? = null,
    val appLabel: String? = null,
    val activityName: String? = null,
    val shortcutUri: String? = null,
    val intValue: Int? = null,
    val folderItems: List<PieSliceItem> = emptyList()
) {
    fun summary(): String = when (type) {
        ActionType.LAUNCH_APP -> appLabel?.let { "Open $it" } ?: "Launch App"
        ActionType.LAUNCH_ACTIVITY -> appLabel?.let { "Activity: $it" } ?: "Launch Activity"
        ActionType.LAUNCH_SHORTCUT -> appLabel?.let { "Shortcut: $it" } ?: "App Shortcut"
        ActionType.SET_MEDIA_VOLUME -> "Media Vol ${intValue ?: 50}%"
        ActionType.FOLDER -> {
            val name = appLabel?.takeIf { it.isNotBlank() } ?: "Folder"
            "$name (${folderItems.size})"
        }
        else -> type.displayName
    }
}

data class PieSliceItem(
    val id: String,
    val action: GestureAction,
    val customLabel: String? = null
) {
    fun displayLabel(): String {
        val custom = customLabel?.trim()
        if (!custom.isNullOrEmpty()) return custom
        return when (action.type) {
            ActionType.LAUNCH_APP,
            ActionType.LAUNCH_ACTIVITY,
            ActionType.LAUNCH_SHORTCUT -> action.appLabel ?: "App"
            ActionType.SET_MEDIA_VOLUME -> "Vol ${action.intValue ?: 50}%"
            ActionType.APP_SEARCH -> "Search"
            ActionType.SWITCH_KEYBOARD -> "Keyboard"
            ActionType.OPEN_EDGEFLOW -> "EdgeFlow"
            ActionType.FOLDER -> action.appLabel?.takeIf { it.isNotBlank() } ?: "Folder"
            ActionType.POINTER -> "Pointer"
            ActionType.DISABLE_PIE_5S -> "Edge Off 5s"
            ActionType.QUICK_SETTINGS -> "Settings"
            ActionType.TOGGLE_FLASHLIGHT -> "Flashlight"
            ActionType.TAKE_SCREENSHOT -> "Screenshot"
            ActionType.TOGGLE_WIFI -> "Wi-Fi"
            ActionType.TOGGLE_BLUETOOTH -> "Bluetooth"
            ActionType.KILL_FOREGROUND_APP -> "Kill App"
            ActionType.NOTIFICATIONS -> "Notify"
            ActionType.PREVIOUS_APP -> "Prev App"
            ActionType.RECENTS -> "Recents"
            else -> action.type.displayName
        }
    }
}

data class EdgeSubZoneConfig(
    val enabled: Boolean = true,
    val thicknessDp: Int = 22,
    val lengthPercent: Int = 30,
    val offsetPercent: Int = 0,
    val indicatorOpacity: Float = 0.24f,
    val hapticEnabled: Boolean = true,
    val gestures: Map<GestureType, GestureAction> = emptyMap(),
    val pieSlices: List<PieSliceItem> = emptyList(),
    val innerArcCount: Int = 5,
    val cursorOffsetXdp: Int = -80,
    val cursorOffsetYdp: Int = 0,
    val pieScale: Float = 1.0f,
    val pieIconSizeScale: Float = 1.0f,
    val pieArcSpread: Float = 1.0f,
    val pieRingGapScale: Float = 1.0f,
    val pieTouchPaddingDp: Int = 8,
    val folderOpenDelayMs: Int = 180,
    val pieShowLabels: Boolean = true
)

data class EdgeZoneConfig(
    val side: EdgeSide,
    val enabled: Boolean = true,
    val thicknessDp: Int = 22,
    val lengthPercent: Int = 55,
    val offsetPercent: Int = 50,
    val indicatorOpacity: Float = 0.24f,
    val hapticEnabled: Boolean = true,
    val sliderMode: SliderMode = SliderMode.NONE,
    val gestures: Map<GestureType, GestureAction> = defaultGesturesFor(side),
    val pieSlices: List<PieSliceItem> = defaultPieSlices(),
    val innerArcCount: Int = 5,
    val multiZoneEnabled: Boolean = false,
    val topSubZone: EdgeSubZoneConfig? = null,
    val bottomSubZone: EdgeSubZoneConfig? = null,
    val cursorOffsetXdp: Int = defaultCursorOffsetX(side),
    val cursorOffsetYdp: Int = defaultCursorOffsetY(side),
    val pieScale: Float = 1.0f,
    val pieIconSizeScale: Float = 1.0f,
    val pieArcSpread: Float = 1.0f,
    val pieRingGapScale: Float = 1.0f,
    val pieTouchPaddingDp: Int = 8,
    val folderOpenDelayMs: Int = 180,
    val pieShowLabels: Boolean = true
) {
    fun defaultSubZone(slot: EdgeSlot): EdgeSubZoneConfig = when (slot) {
        EdgeSlot.TOP -> EdgeSubZoneConfig(
            enabled = true,
            thicknessDp = thicknessDp,
            lengthPercent = 30,
            offsetPercent = 0,
            indicatorOpacity = indicatorOpacity,
            hapticEnabled = hapticEnabled,
            gestures = defaultGesturesFor(side),
            pieSlices = defaultPieSlices(),
            innerArcCount = 5,
            cursorOffsetXdp = defaultCursorOffsetX(side),
            cursorOffsetYdp = defaultCursorOffsetY(side),
            pieScale = pieScale,
            pieIconSizeScale = pieIconSizeScale,
            pieArcSpread = pieArcSpread,
            pieRingGapScale = pieRingGapScale,
            pieTouchPaddingDp = pieTouchPaddingDp,
            folderOpenDelayMs = folderOpenDelayMs,
            pieShowLabels = pieShowLabels
        )
        EdgeSlot.MIDDLE -> EdgeSubZoneConfig(
            enabled = enabled,
            thicknessDp = thicknessDp,
            lengthPercent = lengthPercent,
            offsetPercent = offsetPercent,
            indicatorOpacity = indicatorOpacity,
            hapticEnabled = hapticEnabled,
            gestures = gestures,
            pieSlices = pieSlices,
            innerArcCount = innerArcCount,
            cursorOffsetXdp = cursorOffsetXdp,
            cursorOffsetYdp = cursorOffsetYdp,
            pieScale = pieScale,
            pieIconSizeScale = pieIconSizeScale,
            pieArcSpread = pieArcSpread,
            pieRingGapScale = pieRingGapScale,
            pieTouchPaddingDp = pieTouchPaddingDp,
            folderOpenDelayMs = folderOpenDelayMs,
            pieShowLabels = pieShowLabels
        )
        EdgeSlot.BOTTOM -> EdgeSubZoneConfig(
            enabled = true,
            thicknessDp = thicknessDp,
            lengthPercent = 30,
            offsetPercent = 100,
            indicatorOpacity = indicatorOpacity,
            hapticEnabled = hapticEnabled,
            gestures = defaultGesturesFor(side),
            pieSlices = defaultPieSlices(),
            innerArcCount = 5,
            cursorOffsetXdp = defaultCursorOffsetX(side),
            cursorOffsetYdp = defaultCursorOffsetY(side),
            pieScale = pieScale,
            pieIconSizeScale = pieIconSizeScale,
            pieArcSpread = pieArcSpread,
            pieRingGapScale = pieRingGapScale,
            pieTouchPaddingDp = pieTouchPaddingDp,
            folderOpenDelayMs = folderOpenDelayMs,
            pieShowLabels = pieShowLabels
        )
    }

    fun subZoneFor(slot: EdgeSlot): EdgeSubZoneConfig = when (slot) {
        EdgeSlot.TOP -> (topSubZone ?: defaultSubZone(EdgeSlot.TOP)).let {
            if (it.pieSlices.isEmpty()) it.copy(pieSlices = defaultPieSlices()) else it
        }
        EdgeSlot.MIDDLE -> defaultSubZone(EdgeSlot.MIDDLE)
        EdgeSlot.BOTTOM -> (bottomSubZone ?: defaultSubZone(EdgeSlot.BOTTOM)).let {
            if (it.pieSlices.isEmpty()) it.copy(pieSlices = defaultPieSlices()) else it
        }
    }

    fun withSubZone(slot: EdgeSlot, sub: EdgeSubZoneConfig): EdgeZoneConfig = when (slot) {
        EdgeSlot.TOP -> copy(topSubZone = sub)
        EdgeSlot.MIDDLE -> copy(
            enabled = sub.enabled,
            thicknessDp = sub.thicknessDp,
            lengthPercent = sub.lengthPercent,
            offsetPercent = sub.offsetPercent,
            indicatorOpacity = sub.indicatorOpacity,
            hapticEnabled = sub.hapticEnabled,
            gestures = sub.gestures,
            pieSlices = sub.pieSlices.ifEmpty { pieSlices },
            innerArcCount = sub.innerArcCount.coerceIn(1, 10),
            cursorOffsetXdp = sub.cursorOffsetXdp.coerceIn(-180, 180),
            cursorOffsetYdp = sub.cursorOffsetYdp.coerceIn(-220, 120),
            pieScale = sub.pieScale.coerceIn(0.75f, 1.35f),
            pieIconSizeScale = sub.pieIconSizeScale.coerceIn(0.65f, 1.50f),
            pieArcSpread = sub.pieArcSpread.coerceIn(0.45f, 1.25f),
            pieRingGapScale = sub.pieRingGapScale.coerceIn(0.50f, 1.60f),
            pieTouchPaddingDp = sub.pieTouchPaddingDp.coerceIn(0, 24),
            folderOpenDelayMs = sub.folderOpenDelayMs.coerceIn(50, 600),
            pieShowLabels = sub.pieShowLabels
        )
        EdgeSlot.BOTTOM -> copy(bottomSubZone = sub)
    }

    fun effectiveZone(slot: EdgeSlot): EdgeZoneConfig {
        if (!multiZoneEnabled || side == EdgeSide.BOTTOM || slot == EdgeSlot.MIDDLE) return this
        val sub = subZoneFor(slot)
        return copy(
            enabled = sub.enabled,
            thicknessDp = sub.thicknessDp,
            lengthPercent = sub.lengthPercent,
            offsetPercent = sub.offsetPercent,
            indicatorOpacity = sub.indicatorOpacity,
            hapticEnabled = sub.hapticEnabled,
            gestures = sub.gestures,
            pieSlices = sub.pieSlices.ifEmpty { defaultPieSlices() },
            innerArcCount = sub.innerArcCount.coerceIn(1, 10),
            cursorOffsetXdp = sub.cursorOffsetXdp.coerceIn(-180, 180),
            cursorOffsetYdp = sub.cursorOffsetYdp.coerceIn(-220, 120),
            pieScale = sub.pieScale.coerceIn(0.75f, 1.35f),
            pieIconSizeScale = sub.pieIconSizeScale.coerceIn(0.65f, 1.50f),
            pieArcSpread = sub.pieArcSpread.coerceIn(0.45f, 1.25f),
            pieRingGapScale = sub.pieRingGapScale.coerceIn(0.50f, 1.60f),
            pieTouchPaddingDp = sub.pieTouchPaddingDp.coerceIn(0, 24),
            folderOpenDelayMs = sub.folderOpenDelayMs.coerceIn(50, 600),
            pieShowLabels = sub.pieShowLabels
        )
    }

    fun autoFitThreeZones(): EdgeZoneConfig {
        val top = subZoneFor(EdgeSlot.TOP).copy(enabled = true, lengthPercent = 30, offsetPercent = 0)
        val bot = subZoneFor(EdgeSlot.BOTTOM).copy(enabled = true, lengthPercent = 30, offsetPercent = 100)
        return copy(
            multiZoneEnabled = true,
            enabled = true,
            lengthPercent = 30,
            offsetPercent = 50,
            topSubZone = top,
            bottomSubZone = bot
        )
    }
    companion object {
        fun defaultCursorOffsetX(side: EdgeSide): Int = when (side) {
            EdgeSide.RIGHT -> -80
            EdgeSide.LEFT -> 80
            EdgeSide.BOTTOM -> 0
        }

        fun defaultCursorOffsetY(side: EdgeSide): Int = when (side) {
            EdgeSide.RIGHT -> 0
            EdgeSide.LEFT -> 0
            EdgeSide.BOTTOM -> -110
        }

        fun defaultPieSlices(): List<PieSliceItem> = listOf(
            PieSliceItem("1", GestureAction(ActionType.BACK)),
            PieSliceItem("2", GestureAction(ActionType.HOME)),
            PieSliceItem("3", GestureAction(ActionType.RECENTS)),
            PieSliceItem("4", GestureAction(ActionType.NOTIFICATIONS)),
            PieSliceItem("5", GestureAction(ActionType.QUICK_SETTINGS)),
            PieSliceItem("6", GestureAction(ActionType.TOGGLE_FLASHLIGHT)),
            PieSliceItem("7", GestureAction(ActionType.APP_SEARCH)),
            PieSliceItem("8", GestureAction(ActionType.TAKE_SCREENSHOT)),
            PieSliceItem("9", GestureAction(ActionType.SET_MEDIA_VOLUME, intValue = 50)),
            PieSliceItem("10", GestureAction(ActionType.TOGGLE_WIFI)),
            PieSliceItem("11", GestureAction(ActionType.PREVIOUS_APP)),
            PieSliceItem("12", GestureAction(ActionType.KILL_FOREGROUND_APP))
        )

        fun defaultGesturesFor(side: EdgeSide): Map<GestureType, GestureAction> = when (side) {
            EdgeSide.LEFT -> mapOf(
                GestureType.TAP to GestureAction(ActionType.NONE),
                GestureType.DOUBLE_TAP to GestureAction(ActionType.NONE),
                GestureType.LONG_PRESS to GestureAction(ActionType.BACK),
                GestureType.SWIPE_IN to GestureAction(ActionType.OPEN_PIE_MENU),
                GestureType.SWIPE_UP to GestureAction(ActionType.RECENTS),
                GestureType.SWIPE_DOWN to GestureAction(ActionType.NOTIFICATIONS),
                GestureType.SWIPE_DOWN_IN to GestureAction(ActionType.NONE),
                GestureType.SWIPE_UP_IN to GestureAction(ActionType.NONE),
                GestureType.SWIPE_HOLD to GestureAction(ActionType.NONE),
                GestureType.SWIPE_UP_HOLD to GestureAction(ActionType.NONE),
                GestureType.SWIPE_DOWN_HOLD to GestureAction(ActionType.NONE)
            )
            EdgeSide.RIGHT -> mapOf(
                GestureType.TAP to GestureAction(ActionType.NONE),
                GestureType.DOUBLE_TAP to GestureAction(ActionType.NONE),
                GestureType.LONG_PRESS to GestureAction(ActionType.BACK),
                GestureType.SWIPE_IN to GestureAction(ActionType.OPEN_PIE_MENU),
                GestureType.SWIPE_UP to GestureAction(ActionType.QUICK_SETTINGS),
                GestureType.SWIPE_DOWN to GestureAction(ActionType.NOTIFICATIONS),
                GestureType.SWIPE_DOWN_IN to GestureAction(ActionType.NONE),
                GestureType.SWIPE_UP_IN to GestureAction(ActionType.NONE),
                GestureType.SWIPE_HOLD to GestureAction(ActionType.NONE),
                GestureType.SWIPE_UP_HOLD to GestureAction(ActionType.NONE),
                GestureType.SWIPE_DOWN_HOLD to GestureAction(ActionType.NONE)
            )
            EdgeSide.BOTTOM -> mapOf(
                GestureType.TAP to GestureAction(ActionType.NONE),
                GestureType.DOUBLE_TAP to GestureAction(ActionType.NONE),
                GestureType.LONG_PRESS to GestureAction(ActionType.OPEN_PIE_MENU),
                GestureType.SWIPE_IN to GestureAction(ActionType.HOME),
                GestureType.SWIPE_UP to GestureAction(ActionType.HOME),
                GestureType.SWIPE_DOWN to GestureAction(ActionType.NONE),
                GestureType.SWIPE_DOWN_IN to GestureAction(ActionType.NONE),
                GestureType.SWIPE_UP_IN to GestureAction(ActionType.NONE),
                GestureType.SWIPE_HOLD to GestureAction(ActionType.NONE),
                GestureType.SWIPE_UP_HOLD to GestureAction(ActionType.NONE),
                GestureType.SWIPE_DOWN_HOLD to GestureAction(ActionType.NONE)
            )
        }
    }
}

data class PerAppOverride(
    val packageName: String,
    val appLabel: String? = null,
    val enabled: Boolean = true,
    val pauseEdgeFlow: Boolean = false,
    val gestures: Map<GestureType, GestureAction> = emptyMap(),
    val pieSlices: List<PieSliceItem>? = null,
    val innerArcCount: Int? = null,
    val pieScale: Float? = null,
    val pieIconSizeScale: Float? = null,
    val pieArcSpread: Float? = null,
    val pieRingGapScale: Float? = null,
    val pieTouchPaddingDp: Int? = null,
    val folderOpenDelayMs: Int? = null,
    val pieShowLabels: Boolean? = null
)

data class AppConfig(
    val leftZone: EdgeZoneConfig = EdgeZoneConfig(EdgeSide.LEFT, sliderMode = SliderMode.BRIGHTNESS),
    val rightZone: EdgeZoneConfig = EdgeZoneConfig(EdgeSide.RIGHT, sliderMode = SliderMode.MEDIA_VOLUME),
    val bottomZone: EdgeZoneConfig = EdgeZoneConfig(
        side = EdgeSide.BOTTOM,
        enabled = false,
        thicknessDp = 18,
        lengthPercent = 50,
        offsetPercent = 50
    ),
    val pieScale: Float = 1.0f,
    val pieIconSizeScale: Float = 1.0f,
    val pieArcSpread: Float = 1.0f,
    val pieRingGapScale: Float = 1.0f,
    val pieTouchPaddingDp: Int = 8,
    val folderOpenDelayMs: Int = 180,
    val cursorSizeScale: Float = 1.0f,
    val cursorOpacity: Float = 0.95f,
    val cursorSpeed: Float = 2.2f,
    val cursorMode: CursorMode = CursorMode.RELEASE_TAP,
    val cursorTimeoutMs: Int = 3500,
    val cursorSecondFingerLongPress: Boolean = true,
    val cursorOffsetXdp: Int = -80,
    val cursorOffsetYdp: Int = 0,
    val pieShowLabels: Boolean = true,
    val pieUse8BitIcons: Boolean = false,
    val piePixelateAppIcons: Boolean = true,
    val hideTriggerZones: Boolean = false,
    val fuzzyAppSearch: Boolean = true,
    val flowRecentsEnabled: Boolean = false,
    val keepAliveNotification: Boolean = false,
    val pieDoubleTapDisableEnabled: Boolean = true,
    val swipeThresholdDp: Int = 24,
    val longPressMs: Int = 300,
    val sliderSensitivity: Float = 1.0f,
    val perAppActionsEnabled: Boolean = true,
    val perAppOverrides: Map<String, PerAppOverride> = emptyMap()
) {
    fun zoneFor(side: EdgeSide): EdgeZoneConfig = when (side) {
        EdgeSide.LEFT -> leftZone
        EdgeSide.RIGHT -> rightZone
        EdgeSide.BOTTOM -> bottomZone
    }

    fun withZone(zone: EdgeZoneConfig): AppConfig = when (zone.side) {
        EdgeSide.LEFT -> copy(leftZone = zone)
        EdgeSide.RIGHT -> copy(rightZone = zone)
        EdgeSide.BOTTOM -> copy(bottomZone = zone)
    }

    fun effectiveZoneForApp(side: EdgeSide, slot: EdgeSlot, foregroundPkg: String?): EdgeZoneConfig {
        val base = zoneFor(side).effectiveZone(slot)
        if (!perAppActionsEnabled || foregroundPkg.isNullOrBlank()) return base
        val ov = perAppOverrides[foregroundPkg]?.takeIf { it.enabled } ?: return base
        if (ov.pauseEdgeFlow) return base.copy(enabled = false)
        val mergedGestures = if (ov.gestures.isEmpty()) base.gestures else base.gestures + ov.gestures
        val customSlices = ov.pieSlices?.takeIf { it.isNotEmpty() }
        return base.copy(
            gestures = mergedGestures,
            pieSlices = customSlices ?: base.pieSlices,
            innerArcCount = if (customSlices != null) (ov.innerArcCount ?: base.innerArcCount).coerceIn(1, 10) else base.innerArcCount,
            pieScale = (ov.pieScale ?: base.pieScale).coerceIn(0.75f, 1.35f),
            pieIconSizeScale = (ov.pieIconSizeScale ?: base.pieIconSizeScale).coerceIn(0.65f, 1.50f),
            pieArcSpread = (ov.pieArcSpread ?: base.pieArcSpread).coerceIn(0.45f, 1.25f),
            pieRingGapScale = (ov.pieRingGapScale ?: base.pieRingGapScale).coerceIn(0.50f, 1.60f),
            pieTouchPaddingDp = (ov.pieTouchPaddingDp ?: base.pieTouchPaddingDp).coerceIn(0, 24),
            folderOpenDelayMs = (ov.folderOpenDelayMs ?: base.folderOpenDelayMs).coerceIn(50, 600),
            pieShowLabels = ov.pieShowLabels ?: base.pieShowLabels
        )
    }
}
