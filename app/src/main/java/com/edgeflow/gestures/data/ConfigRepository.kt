package com.edgeflow.gestures.data

import android.content.Context
import android.content.SharedPreferences
import com.edgeflow.gestures.model.ActionType
import com.edgeflow.gestures.model.AppConfig
import com.edgeflow.gestures.model.CursorMode
import com.edgeflow.gestures.model.EdgeSide
import com.edgeflow.gestures.model.EdgeSubZoneConfig
import com.edgeflow.gestures.model.EdgeZoneConfig
import com.edgeflow.gestures.model.GestureAction
import com.edgeflow.gestures.model.GestureType
import com.edgeflow.gestures.model.PerAppOverride
import com.edgeflow.gestures.model.PieSliceItem
import com.edgeflow.gestures.model.SliderMode
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class ConfigRepository private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var currentConfig: AppConfig = loadConfig()

    private val listeners = CopyOnWriteArrayList<(AppConfig) -> Unit>()
    private val saveExecutor = Executors.newSingleThreadExecutor()

    fun getConfig(): AppConfig = currentConfig

    fun addListener(listener: (AppConfig) -> Unit) {
        listeners.add(listener)
        listener(currentConfig)
    }

    fun removeListener(listener: (AppConfig) -> Unit) {
        listeners.remove(listener)
    }

    fun updateConfig(transform: (AppConfig) -> AppConfig) {
        val updated = transform(currentConfig)
        currentConfig = updated
        for (listener in listeners) {
            listener(updated)
        }
        saveConfig(updated)
    }

    fun updateConfigInMemory(transform: (AppConfig) -> AppConfig) {
        val updated = transform(currentConfig)
        currentConfig = updated
        for (listener in listeners) {
            listener(updated)
        }
    }

    fun persistConfig() {
        saveConfig(currentConfig)
    }

    fun resetToDefaults() {
        val defaults = AppConfig()
        currentConfig = defaults
        saveConfig(defaults)
        for (listener in listeners) {
            listener(defaults)
        }
    }

    fun exportJsonString(): String = toJsonObject(currentConfig).toString(2)

    fun importJsonString(raw: String): Boolean {
        val parsed = parseConfig(raw) ?: return false
        currentConfig = parsed
        saveConfig(parsed)
        for (listener in listeners) {
            listener(parsed)
        }
        return true
    }

    private fun toJsonObject(cfg: AppConfig): JSONObject = JSONObject().apply {
        put("schemaVersion", 1)
        put("leftZone", zoneToJson(cfg.leftZone))
        put("rightZone", zoneToJson(cfg.rightZone))
        put("bottomZone", zoneToJson(cfg.bottomZone))
        put("pieScale", cfg.pieScale.toDouble())
        put("pieIconSizeScale", cfg.pieIconSizeScale.toDouble())
        put("pieArcSpread", cfg.pieArcSpread.toDouble())
        put("pieRingGapScale", cfg.pieRingGapScale.toDouble())
        put("pieTouchPaddingDp", cfg.pieTouchPaddingDp)
        put("folderOpenDelayMs", cfg.folderOpenDelayMs)
        put("cursorSizeScale", cfg.cursorSizeScale.toDouble())
        put("cursorOpacity", cfg.cursorOpacity.toDouble())
        put("cursorSpeed", cfg.cursorSpeed.toDouble())
        put("cursorMode", cfg.cursorMode.name)
        put("cursorTimeoutMs", cfg.cursorTimeoutMs)
        put("cursorSecondFingerLongPress", cfg.cursorSecondFingerLongPress)
        put("cursorOffsetXdp", cfg.cursorOffsetXdp)
        put("cursorOffsetYdp", cfg.cursorOffsetYdp)
        put("pieShowLabels", cfg.pieShowLabels)
        put("pieUse8BitIcons", cfg.pieUse8BitIcons)
        put("piePixelateAppIcons", cfg.piePixelateAppIcons)
        put("hideTriggerZones", cfg.hideTriggerZones)
        put("fuzzyAppSearch", cfg.fuzzyAppSearch)
        put("flowRecentsEnabled", cfg.flowRecentsEnabled)
        put("keepAliveNotification", cfg.keepAliveNotification)
        put("pieDoubleTapDisableEnabled", cfg.pieDoubleTapDisableEnabled)
        put("swipeThresholdDp", cfg.swipeThresholdDp)
        put("longPressMs", cfg.longPressMs)
        put("sliderSensitivity", cfg.sliderSensitivity.toDouble())
        put("perAppActionsEnabled", cfg.perAppActionsEnabled)
        val ovObj = JSONObject()
        cfg.perAppOverrides.forEach { (pkg, ov) ->
            val gObj = JSONObject()
            ov.gestures.forEach { (g, a) -> gObj.put(g.name, actionToJson(a)) }
            ovObj.put(pkg, JSONObject().apply {
                ov.appLabel?.let { put("appLabel", it) }
                put("enabled", ov.enabled)
                put("pauseEdgeFlow", ov.pauseEdgeFlow)
                put("gestures", gObj)
                ov.pieSlices?.let { slices ->
                    val sArr = JSONArray()
                    slices.forEach { slice ->
                        sArr.put(JSONObject().apply {
                            put("id", slice.id)
                            put("action", actionToJson(slice.action))
                            slice.customLabel?.let { put("customLabel", it) }
                        })
                    }
                    put("pieSlices", sArr)
                }
                ov.innerArcCount?.let { put("innerArcCount", it) }
                ov.pieScale?.let { put("pieScale", it.toDouble()) }
                ov.pieIconSizeScale?.let { put("pieIconSizeScale", it.toDouble()) }
                ov.pieArcSpread?.let { put("pieArcSpread", it.toDouble()) }
                ov.pieRingGapScale?.let { put("pieRingGapScale", it.toDouble()) }
                ov.pieTouchPaddingDp?.let { put("pieTouchPaddingDp", it) }
                ov.folderOpenDelayMs?.let { put("folderOpenDelayMs", it) }
                ov.pieShowLabels?.let { put("pieShowLabels", it) }
            })
        }
        put("perAppOverrides", ovObj)
    }

    private fun saveConfig(cfg: AppConfig) {
        saveExecutor.execute {
            prefs.edit().putString(KEY_CONFIG_JSON, toJsonObject(cfg).toString()).commit()
        }
    }

    private fun loadConfig(): AppConfig {
        val raw = prefs.getString(KEY_CONFIG_JSON, null) ?: return AppConfig()
        return parseConfig(raw) ?: AppConfig()
    }

    private fun parseConfig(raw: String): AppConfig? {
        return try {
            val root = JSONObject(raw)
            val legacySlices = parseSlices(root.optJSONArray("pieSlices"))
            val legacyCursorOffsetXdp = root.optInt("cursorOffsetXdp", -80).coerceIn(-180, 180)
            val legacyCursorOffsetYdp = root.optInt("cursorOffsetYdp", 0).coerceIn(-220, 120)
            val pieScale = root.optDouble("pieScale", 1.0).toFloat().coerceIn(0.75f, 1.35f)
            val pieIconSizeScale = root.optDouble("pieIconSizeScale", 1.0).toFloat().coerceIn(0.65f, 1.50f)
            val pieArcSpread = root.optDouble("pieArcSpread", 1.0).toFloat().coerceIn(0.45f, 1.25f)
            val pieRingGapScale = root.optDouble("pieRingGapScale", 1.0).toFloat().coerceIn(0.50f, 1.60f)
            val pieTouchPaddingDp = root.optInt("pieTouchPaddingDp", 8).coerceIn(0, 24)
            val folderOpenDelayMs = root.optInt("folderOpenDelayMs", 180).coerceIn(50, 600)
            val pieShowLabels = root.optBoolean("pieShowLabels", true)
            val left = zoneFromJson(root.optJSONObject("leftZone"), EdgeSide.LEFT, legacySlices, legacyCursorOffsetXdp, legacyCursorOffsetYdp, pieScale, pieIconSizeScale, pieArcSpread, pieRingGapScale, pieTouchPaddingDp, folderOpenDelayMs, pieShowLabels)
            val right = zoneFromJson(root.optJSONObject("rightZone"), EdgeSide.RIGHT, legacySlices, legacyCursorOffsetXdp, legacyCursorOffsetYdp, pieScale, pieIconSizeScale, pieArcSpread, pieRingGapScale, pieTouchPaddingDp, folderOpenDelayMs, pieShowLabels)
            val bottom = zoneFromJson(root.optJSONObject("bottomZone"), EdgeSide.BOTTOM, legacySlices, legacyCursorOffsetXdp, legacyCursorOffsetYdp, pieScale, pieIconSizeScale, pieArcSpread, pieRingGapScale, pieTouchPaddingDp, folderOpenDelayMs, pieShowLabels)
            val cursorSizeScale = root.optDouble("cursorSizeScale", 1.0).toFloat().coerceIn(0.65f, 1.80f)
            val cursorOpacity = root.optDouble("cursorOpacity", 0.95).toFloat().coerceIn(0.30f, 1.0f)
            val cursorSpeed = root.optDouble("cursorSpeed", 2.2).toFloat().coerceIn(1.0f, 4.5f)
            val cursorMode = runCatching { CursorMode.valueOf(root.optString("cursorMode")) }.getOrDefault(CursorMode.RELEASE_TAP)
            val cursorTimeoutMs = root.optInt("cursorTimeoutMs", 3500).coerceIn(1000, 8000)
            val cursorSecondFingerLongPress = root.optBoolean("cursorSecondFingerLongPress", true)
            val cursorOffsetXdp = root.optInt("cursorOffsetXdp", -80).coerceIn(-180, 180)
            val cursorOffsetYdp = root.optInt("cursorOffsetYdp", 0).coerceIn(-220, 120)
            val pieUse8BitIcons = root.optBoolean("pieUse8BitIcons", false)
            val piePixelateAppIcons = root.optBoolean("piePixelateAppIcons", true)
            val hideTriggerZones = root.optBoolean("hideTriggerZones", false)
            val fuzzyAppSearch = root.optBoolean("fuzzyAppSearch", true)
            val flowRecentsEnabled = root.optBoolean("flowRecentsEnabled", false)
            val keepAliveNotification = root.optBoolean("keepAliveNotification", false)
            val pieDoubleTapDisableEnabled = root.optBoolean("pieDoubleTapDisableEnabled", true)
            val swipeThresholdDp = root.optInt("swipeThresholdDp", 24)
            val longPressMs = root.optInt("longPressMs", 300)
            val sliderSensitivity = root.optDouble("sliderSensitivity", 1.0).toFloat()
            val perAppActionsEnabled = root.optBoolean("perAppActionsEnabled", true)
            val perAppOverrides = mutableMapOf<String, PerAppOverride>()
            val ovObj = root.optJSONObject("perAppOverrides")
            if (ovObj != null) {
                val keys = ovObj.keys()
                while (keys.hasNext()) {
                    val pkg = keys.next()
                    val item = ovObj.optJSONObject(pkg) ?: continue
                    val gMap = mutableMapOf<GestureType, GestureAction>()
                    val gObj = item.optJSONObject("gestures")
                    if (gObj != null) {
                        GestureType.entries.forEach { g ->
                            gObj.optJSONObject(g.name)?.let { gMap[g] = actionFromJson(it) }
                        }
                    }
                    val ovSlices = parseSlices(item.optJSONArray("pieSlices"))
                    val ovInner = if (item.has("innerArcCount")) item.optInt("innerArcCount", 5).coerceIn(1, 10) else null
                    perAppOverrides[pkg] = PerAppOverride(
                        packageName = pkg,
                        appLabel = item.optString("appLabel", "").takeIf { it.isNotBlank() },
                        enabled = item.optBoolean("enabled", true),
                        pauseEdgeFlow = item.optBoolean("pauseEdgeFlow", false),
                        gestures = gMap,
                        pieSlices = ovSlices,
                        innerArcCount = ovInner,
                        pieScale = if (item.has("pieScale")) item.optDouble("pieScale", 1.0).toFloat().coerceIn(0.75f, 1.35f) else null,
                        pieIconSizeScale = if (item.has("pieIconSizeScale")) item.optDouble("pieIconSizeScale", 1.0).toFloat().coerceIn(0.65f, 1.50f) else null,
                        pieArcSpread = if (item.has("pieArcSpread")) item.optDouble("pieArcSpread", 1.0).toFloat().coerceIn(0.45f, 1.25f) else null,
                        pieRingGapScale = if (item.has("pieRingGapScale")) item.optDouble("pieRingGapScale", 1.0).toFloat().coerceIn(0.50f, 1.60f) else null,
                        pieTouchPaddingDp = if (item.has("pieTouchPaddingDp")) item.optInt("pieTouchPaddingDp", 8).coerceIn(0, 24) else null,
                        folderOpenDelayMs = if (item.has("folderOpenDelayMs")) item.optInt("folderOpenDelayMs", 180).coerceIn(50, 600) else null,
                        pieShowLabels = if (item.has("pieShowLabels")) item.optBoolean("pieShowLabels", true) else null
                    )
                }
            }

            AppConfig(
                leftZone = left,
                rightZone = right,
                bottomZone = bottom,
                pieScale = pieScale,
                pieIconSizeScale = pieIconSizeScale,
                pieArcSpread = pieArcSpread,
                pieRingGapScale = pieRingGapScale,
                pieTouchPaddingDp = pieTouchPaddingDp,
                folderOpenDelayMs = folderOpenDelayMs,
                cursorSizeScale = cursorSizeScale,
                cursorOpacity = cursorOpacity,
                cursorSpeed = cursorSpeed,
                cursorMode = cursorMode,
                cursorTimeoutMs = cursorTimeoutMs,
                cursorSecondFingerLongPress = cursorSecondFingerLongPress,
                cursorOffsetXdp = cursorOffsetXdp,
                cursorOffsetYdp = cursorOffsetYdp,
                pieShowLabels = pieShowLabels,
                pieUse8BitIcons = pieUse8BitIcons,
                piePixelateAppIcons = piePixelateAppIcons,
                hideTriggerZones = hideTriggerZones,
                fuzzyAppSearch = fuzzyAppSearch,
                flowRecentsEnabled = flowRecentsEnabled,
                keepAliveNotification = keepAliveNotification,
                pieDoubleTapDisableEnabled = pieDoubleTapDisableEnabled,
                swipeThresholdDp = swipeThresholdDp,
                longPressMs = longPressMs,
                sliderSensitivity = sliderSensitivity,
                perAppActionsEnabled = perAppActionsEnabled,
                perAppOverrides = perAppOverrides
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun parseSlices(slicesArr: JSONArray?): List<PieSliceItem>? {
        if (slicesArr == null) return null
        val slices = mutableListOf<PieSliceItem>()
        for (i in 0 until slicesArr.length()) {
            val obj = slicesArr.optJSONObject(i) ?: continue
            val id = obj.optString("id", (i + 1).toString())
            val action = actionFromJson(obj.optJSONObject("action"))
            val customLabel = obj.optString("customLabel", "").ifBlank { null }
            slices.add(PieSliceItem(id = id, action = action, customLabel = customLabel))
        }
        return if (slices.isNotEmpty()) slices else null
    }

    private fun zoneToJson(zone: EdgeZoneConfig): JSONObject {
        val gesturesObj = JSONObject()
        zone.gestures.forEach { (gesture, action) ->
            gesturesObj.put(gesture.name, actionToJson(action))
        }
        val slicesArr = JSONArray()
        zone.pieSlices.forEach { slice ->
            slicesArr.put(JSONObject().apply {
                put("id", slice.id)
                put("action", actionToJson(slice.action))
                if (!slice.customLabel.isNullOrBlank()) {
                    put("customLabel", slice.customLabel)
                }
            })
        }
        return JSONObject().apply {
            put("side", zone.side.name)
            put("enabled", zone.enabled)
            put("thicknessDp", zone.thicknessDp)
            put("lengthPercent", zone.lengthPercent)
            put("offsetPercent", zone.offsetPercent)
            put("indicatorOpacity", zone.indicatorOpacity.toDouble())
            put("hapticEnabled", zone.hapticEnabled)
            put("sliderMode", zone.sliderMode.name)
            put("gestures", gesturesObj)
            put("pieSlices", slicesArr)
            put("innerArcCount", zone.innerArcCount)
            put("multiZoneEnabled", zone.multiZoneEnabled)
            put("cursorOffsetXdp", zone.cursorOffsetXdp)
            put("cursorOffsetYdp", zone.cursorOffsetYdp)
            put("pieScale", zone.pieScale.toDouble())
            put("pieIconSizeScale", zone.pieIconSizeScale.toDouble())
            put("pieArcSpread", zone.pieArcSpread.toDouble())
            put("pieRingGapScale", zone.pieRingGapScale.toDouble())
            put("pieTouchPaddingDp", zone.pieTouchPaddingDp)
            put("folderOpenDelayMs", zone.folderOpenDelayMs)
            put("pieShowLabels", zone.pieShowLabels)
            zone.topSubZone?.let { put("topSubZone", subZoneToJson(it)) }
            zone.bottomSubZone?.let { put("bottomSubZone", subZoneToJson(it)) }
        }
    }

    private fun subZoneToJson(sub: EdgeSubZoneConfig): JSONObject = JSONObject().apply {
        put("enabled", sub.enabled)
        put("thicknessDp", sub.thicknessDp)
        put("lengthPercent", sub.lengthPercent)
        put("offsetPercent", sub.offsetPercent)
        put("indicatorOpacity", sub.indicatorOpacity.toDouble())
        put("hapticEnabled", sub.hapticEnabled)
        val gObj = JSONObject()
        sub.gestures.forEach { (k, v) -> gObj.put(k.name, actionToJson(v)) }
        put("gestures", gObj)
        val sArr = JSONArray()
        sub.pieSlices.forEach { slice ->
            sArr.put(JSONObject().apply {
                put("id", slice.id)
                put("action", actionToJson(slice.action))
                if (!slice.customLabel.isNullOrBlank()) put("customLabel", slice.customLabel)
            })
        }
        put("pieSlices", sArr)
        put("innerArcCount", sub.innerArcCount)
        put("cursorOffsetXdp", sub.cursorOffsetXdp)
        put("cursorOffsetYdp", sub.cursorOffsetYdp)
        put("pieScale", sub.pieScale.toDouble())
        put("pieIconSizeScale", sub.pieIconSizeScale.toDouble())
        put("pieArcSpread", sub.pieArcSpread.toDouble())
        put("pieRingGapScale", sub.pieRingGapScale.toDouble())
        put("pieTouchPaddingDp", sub.pieTouchPaddingDp)
        put("folderOpenDelayMs", sub.folderOpenDelayMs)
        put("pieShowLabels", sub.pieShowLabels)
    }

    private fun subZoneFromJson(
        obj: JSONObject?,
        side: EdgeSide,
        defaultOffset: Int,
        fallbackCursorX: Int,
        fallbackCursorY: Int,
        fallbackPieScale: Float,
        fallbackIconScale: Float,
        fallbackArcSpread: Float,
        fallbackRingGap: Float,
        fallbackTouchPad: Int,
        fallbackFolderDelay: Int,
        fallbackShowLabels: Boolean
    ): EdgeSubZoneConfig? {
        if (obj == null) return null
        val gMap = EdgeZoneConfig.defaultGesturesFor(side).toMutableMap()
        val gObj = obj.optJSONObject("gestures")
        if (gObj != null) {
            GestureType.entries.forEach { g ->
                gObj.optJSONObject(g.name)?.let { gMap[g] = actionFromJson(it) }
            }
        }
        val subSlices = parseSlices(obj.optJSONArray("pieSlices")) ?: EdgeZoneConfig.defaultPieSlices()
        return EdgeSubZoneConfig(
            enabled = obj.optBoolean("enabled", true),
            thicknessDp = obj.optInt("thicknessDp", 22).coerceIn(10, 48),
            lengthPercent = obj.optInt("lengthPercent", 30).coerceIn(15, 100),
            offsetPercent = obj.optInt("offsetPercent", defaultOffset).coerceIn(0, 100),
            indicatorOpacity = obj.optDouble("indicatorOpacity", 0.24).toFloat().coerceIn(0f, 0.75f),
            hapticEnabled = obj.optBoolean("hapticEnabled", true),
            gestures = gMap,
            pieSlices = subSlices,
            innerArcCount = obj.optInt("innerArcCount", if (subSlices.size <= 4) subSlices.size else 5).coerceIn(1, 10),
            cursorOffsetXdp = obj.optInt("cursorOffsetXdp", fallbackCursorX).coerceIn(-180, 180),
            cursorOffsetYdp = obj.optInt("cursorOffsetYdp", fallbackCursorY).coerceIn(-220, 120),
            pieScale = obj.optDouble("pieScale", fallbackPieScale.toDouble()).toFloat().coerceIn(0.75f, 1.35f),
            pieIconSizeScale = obj.optDouble("pieIconSizeScale", fallbackIconScale.toDouble()).toFloat().coerceIn(0.65f, 1.50f),
            pieArcSpread = obj.optDouble("pieArcSpread", fallbackArcSpread.toDouble()).toFloat().coerceIn(0.45f, 1.25f),
            pieRingGapScale = obj.optDouble("pieRingGapScale", fallbackRingGap.toDouble()).toFloat().coerceIn(0.50f, 1.60f),
            pieTouchPaddingDp = obj.optInt("pieTouchPaddingDp", fallbackTouchPad).coerceIn(0, 24),
            folderOpenDelayMs = obj.optInt("folderOpenDelayMs", fallbackFolderDelay).coerceIn(50, 600),
            pieShowLabels = obj.optBoolean("pieShowLabels", fallbackShowLabels)
        )
    }

    private fun zoneFromJson(
        obj: JSONObject?,
        fallbackSide: EdgeSide,
        legacySlices: List<PieSliceItem>?,
        legacyCursorX: Int,
        legacyCursorY: Int,
        legacyPieScale: Float,
        legacyIconScale: Float,
        legacyArcSpread: Float,
        legacyRingGap: Float,
        legacyTouchPad: Int,
        legacyFolderDelay: Int,
        legacyShowLabels: Boolean
    ): EdgeZoneConfig {
        if (obj == null) return EdgeZoneConfig(fallbackSide)
        val side = runCatching { EdgeSide.valueOf(obj.optString("side")) }.getOrDefault(fallbackSide)
        val defaults = EdgeZoneConfig.defaultGesturesFor(side).toMutableMap()
        val gesturesObj = obj.optJSONObject("gestures")
        if (gesturesObj != null) {
            GestureType.entries.forEach { type ->
                gesturesObj.optJSONObject(type.name)?.let { actionObj ->
                    defaults[type] = actionFromJson(actionObj)
                }
            }
        }
        val sliderMode = runCatching {
            SliderMode.valueOf(obj.optString("sliderMode"))
        }.getOrDefault(SliderMode.NONE)

        val zoneSlices = parseSlices(obj.optJSONArray("pieSlices"))
            ?: legacySlices
            ?: EdgeZoneConfig.defaultPieSlices()

        return EdgeZoneConfig(
            side = side,
            enabled = obj.optBoolean("enabled", true),
            thicknessDp = obj.optInt("thicknessDp", 22),
            lengthPercent = obj.optInt("lengthPercent", 55),
            offsetPercent = obj.optInt("offsetPercent", 50),
            indicatorOpacity = obj.optDouble("indicatorOpacity", 0.24).toFloat(),
            hapticEnabled = obj.optBoolean("hapticEnabled", true),
            sliderMode = sliderMode,
            gestures = defaults,
            pieSlices = zoneSlices,
            innerArcCount = obj.optInt("innerArcCount", if (zoneSlices.size <= 4) zoneSlices.size else 5).coerceIn(1, 10),
            multiZoneEnabled = obj.optBoolean("multiZoneEnabled", false) && side != EdgeSide.BOTTOM,
            cursorOffsetXdp = (if (obj.has("cursorOffsetXdp")) obj.optInt("cursorOffsetXdp") else if (side == EdgeSide.RIGHT) legacyCursorX else EdgeZoneConfig.defaultCursorOffsetX(side)).coerceIn(-180, 180),
            cursorOffsetYdp = (if (obj.has("cursorOffsetYdp")) obj.optInt("cursorOffsetYdp") else if (side == EdgeSide.RIGHT) legacyCursorY else EdgeZoneConfig.defaultCursorOffsetY(side)).coerceIn(-220, 120),
            pieScale = obj.optDouble("pieScale", legacyPieScale.toDouble()).toFloat().coerceIn(0.75f, 1.35f),
            pieIconSizeScale = obj.optDouble("pieIconSizeScale", legacyIconScale.toDouble()).toFloat().coerceIn(0.65f, 1.50f),
            pieArcSpread = obj.optDouble("pieArcSpread", legacyArcSpread.toDouble()).toFloat().coerceIn(0.45f, 1.25f),
            pieRingGapScale = obj.optDouble("pieRingGapScale", legacyRingGap.toDouble()).toFloat().coerceIn(0.50f, 1.60f),
            pieTouchPaddingDp = obj.optInt("pieTouchPaddingDp", legacyTouchPad).coerceIn(0, 24),
            folderOpenDelayMs = obj.optInt("folderOpenDelayMs", legacyFolderDelay).coerceIn(50, 600),
            pieShowLabels = obj.optBoolean("pieShowLabels", legacyShowLabels),
            topSubZone = subZoneFromJson(
                obj.optJSONObject("topSubZone"),
                side,
                0,
                if (side == EdgeSide.RIGHT) legacyCursorX else EdgeZoneConfig.defaultCursorOffsetX(side),
                if (side == EdgeSide.RIGHT) legacyCursorY else EdgeZoneConfig.defaultCursorOffsetY(side),
                legacyPieScale, legacyIconScale, legacyArcSpread, legacyRingGap, legacyTouchPad, legacyFolderDelay, legacyShowLabels
            ),
            bottomSubZone = subZoneFromJson(
                obj.optJSONObject("bottomSubZone"),
                side,
                100,
                if (side == EdgeSide.RIGHT) legacyCursorX else EdgeZoneConfig.defaultCursorOffsetX(side),
                if (side == EdgeSide.RIGHT) legacyCursorY else EdgeZoneConfig.defaultCursorOffsetY(side),
                legacyPieScale, legacyIconScale, legacyArcSpread, legacyRingGap, legacyTouchPad, legacyFolderDelay, legacyShowLabels
            )
        )
    }

    private fun actionToJson(action: GestureAction): JSONObject = JSONObject().apply {
        put("type", action.type.name)
        if (action.packageName != null) put("packageName", action.packageName)
        if (action.appLabel != null) put("appLabel", action.appLabel)
        if (action.activityName != null) put("activityName", action.activityName)
        if (action.shortcutUri != null) put("shortcutUri", action.shortcutUri)
        if (action.intValue != null) put("intValue", action.intValue)
        if (action.folderItems.isNotEmpty()) {
            val arr = JSONArray()
            action.folderItems.forEach { item ->
                arr.put(JSONObject().apply {
                    put("id", item.id)
                    put("action", actionToJson(item.action))
                    if (!item.customLabel.isNullOrBlank()) put("customLabel", item.customLabel)
                })
            }
            put("folderItems", arr)
        }
    }

    private fun actionFromJson(obj: JSONObject?): GestureAction {
        if (obj == null) return GestureAction(ActionType.NONE)
        val type = runCatching { ActionType.valueOf(obj.optString("type")) }
            .getOrDefault(ActionType.NONE)
        val pkg = obj.optString("packageName", "").ifBlank { null }
        val label = obj.optString("appLabel", "").ifBlank { null }
        val act = obj.optString("activityName", "").ifBlank { null }
        val uri = obj.optString("shortcutUri", "").ifBlank { null }
        val intVal = if (obj.has("intValue")) obj.optInt("intValue") else null
        val folderItems = parseSlices(obj.optJSONArray("folderItems")) ?: emptyList()
        return GestureAction(
            type = type,
            packageName = pkg,
            appLabel = label,
            activityName = act,
            shortcutUri = uri,
            intValue = intVal,
            folderItems = folderItems
        )
    }

    companion object {
        private const val PREFS_NAME = "edgeflow_prefs"
        private const val KEY_CONFIG_JSON = "config_json"

        @Volatile
        private var instance: ConfigRepository? = null

        fun getInstance(context: Context): ConfigRepository {
            return instance ?: synchronized(this) {
                instance ?: ConfigRepository(context).also { instance = it }
            }
        }
    }
}
