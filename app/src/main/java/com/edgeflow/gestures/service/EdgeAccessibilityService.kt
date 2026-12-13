package com.edgeflow.gestures.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.app.ActivityManager
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.pm.ServiceInfo
import com.edgeflow.gestures.R
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import android.view.inputmethod.InputMethodManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.edgeflow.gestures.data.ConfigRepository
import com.edgeflow.gestures.model.ActionType
import com.edgeflow.gestures.model.AppConfig
import com.edgeflow.gestures.model.EdgeSide
import com.edgeflow.gestures.model.EdgeSlot
import com.edgeflow.gestures.model.EdgeZoneConfig
import com.edgeflow.gestures.model.GestureAction
import com.edgeflow.gestures.model.GestureType
import com.edgeflow.gestures.model.SliderMode
import com.edgeflow.gestures.overlay.EdgeTriggerView
import com.edgeflow.gestures.overlay.AppSearchOverlay
import com.edgeflow.gestures.overlay.CursorOverlay
import com.edgeflow.gestures.overlay.FlowRecentsOverlay
import com.edgeflow.gestures.overlay.PieMenuOverlay
import com.edgeflow.gestures.ui.MainActivity
import com.edgeflow.gestures.overlay.SliderHudOverlay
import kotlin.math.abs
import kotlin.math.roundToInt

class EdgeAccessibilityService : AccessibilityService() {

    private lateinit var windowManager: WindowManager
    private lateinit var audioManager: AudioManager
    private lateinit var activityManager: ActivityManager
    private lateinit var cameraManager: CameraManager
    private lateinit var vibrator: Vibrator
    private lateinit var configRepository: ConfigRepository
    private lateinit var pieController: PieController
    private val sliderHudOverlayLazy = lazy(LazyThreadSafetyMode.NONE) { SliderHudOverlay(this, windowManager) }
    private val sliderHudOverlay: SliderHudOverlay by sliderHudOverlayLazy
    private val flowRecentsOverlayLazy = lazy(LazyThreadSafetyMode.NONE) { FlowRecentsOverlay(this, windowManager) }
    private val flowRecentsOverlay: FlowRecentsOverlay by flowRecentsOverlayLazy
    private val appSearchOverlayLazy = lazy(LazyThreadSafetyMode.NONE) { AppSearchOverlay(this, windowManager) }
    private val appSearchOverlay: AppSearchOverlay by appSearchOverlayLazy
    private val cursorOverlayLazy = lazy(LazyThreadSafetyMode.NONE) {
        CursorOverlay(this, windowManager) { tx, ty, isLong ->
            handler.postDelayed({ dispatchCursorTap(tx, ty, isLong) }, 65L)
        }
    }
    private val cursorOverlay: CursorOverlay by cursorOverlayLazy
    private val pieMenuOverlayLazy = lazy(LazyThreadSafetyMode.NONE) {
        PieMenuOverlay(
            context = this,
            windowManager = windowManager,
            onActionSelected = { action, slotIdx, rx, ry ->
                if (currentConfig.zoneFor(activePieSide).hapticEnabled) {
                    vibrateHaptic()
                }
                if ((action.type == ActionType.NONE || action.type == ActionType.FOLDER) && slotIdx >= 0) {
                    val intent = Intent(this, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        putExtra("open_pie_edge", activePieSide.name)
                        putExtra("open_pie_slot", activePieSlot.name)
                        putExtra("edit_pie_index", slotIdx)
                    }
                    runCatching { startActivity(intent) }
                } else {
                    lastPointerTriggerDown = false
                    executeAction(activePieSide, action, rx, ry)
                }
            },
            onPointerActivated = { rx, ry ->
                activateCursorFromPie(activePieSide, rx, ry, fingerStillDown = true)
            }
        )
    }
    private val pieMenuOverlay: PieMenuOverlay by pieMenuOverlayLazy
    private var cursorLongPressArmed = false
    private var lastPointerTriggerDown = false

    private val hapticEffectObj: Any? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            VibrationEffect.createOneShot(14L, VibrationEffect.DEFAULT_AMPLITUDE)
        } else {
            null
        }
    }

    private fun vibrateHaptic() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            (hapticEffectObj as? VibrationEffect)?.let { vibrator.vibrate(it) }
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(14L)
        }
    }

    private var screenReceiverRegistered = false
    private val screenWakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_SCREEN_ON || action == Intent.ACTION_USER_PRESENT) {
                handler.post { updateImeBounds() }
            }
        }
    }
    private val edgeViews = mutableMapOf<Pair<EdgeSide, EdgeSlot>, EdgeTriggerView>()
    private var activeOverridePkg: String? = null
    private var activePieSlot: EdgeSlot = EdgeSlot.MIDDLE
    private var currentConfig = AppConfig()
    private var torchCameraId: String? = null
    private var isTorchOn = false
    private var sliderAccumulator = 0f
    private var maxMediaVolume = 15
    private var lastForegroundPackage: String? = null
    private val recentPackages = ArrayDeque<String>()
    private var pendingForceStopPkg: String? = null
    private var forceStopStage: Int = 0
    private var forceStopExpireAt: Long = 0L
    private var activePieSide: EdgeSide = EdgeSide.RIGHT
    private var imeActive: Boolean = false
    private var isForegroundActive: Boolean = false
    private val rootKillExecutorLazy = lazy(LazyThreadSafetyMode.NONE) { Executors.newSingleThreadExecutor() }
    private val rootKillExecutor by rootKillExecutorLazy
    private var imeTopPx: Int = -1
    private val imeBounds = Rect()

    private val handler = Handler(Looper.getMainLooper())
    private val secondRecentsRunnable = Runnable { performGlobalAction(GLOBAL_ACTION_RECENTS) }
    private val imeRecheckRunnable = Runnable { updateImeBounds() }

    private val configListener: (AppConfig) -> Unit = { cfg ->
        currentConfig = cfg
        syncOverlays(cfg)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        activityManager = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        maxMediaVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        cameraManager = getSystemService(CAMERA_SERVICE) as CameraManager
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(VIBRATOR_SERVICE) as Vibrator
        }
        torchCameraId = runCatching {
            cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()

        configRepository = ConfigRepository.getInstance(this)
        pieController = PieController(MainHandlerScheduler(handler)) { enabled, remainingSec ->
            if (!enabled && remainingSec > 0) {
                sliderHudOverlay.showNotice("Pie disabled • ${remainingSec}s", 1100L, ((remainingSec / 5f) * 100).roundToInt())
            } else if (enabled && sliderHudOverlayLazy.isInitialized()) {
                sliderHudOverlay.hide()
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenWakeReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenWakeReceiver, filter)
        }
        screenReceiverRegistered = true

        configRepository.addListener(configListener)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val type = event?.eventType ?: return
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            if (!pkg.isNullOrBlank() && pkg != packageName && pkg != "com.android.systemui" && forceStopStage == 0) {
                lastForegroundPackage = pkg
                if (currentConfig.perAppActionsEnabled && currentConfig.perAppOverrides.isNotEmpty()) {
                    applyPerAppOverride(pkg)
                } else if (activeOverridePkg != null) {
                    applyPerAppOverride(null)
                }
                if (!pkg.contains("launcher", ignoreCase = true) && !pkg.contains("settings", ignoreCase = true)) {
                    recentPackages.remove(pkg)
                    recentPackages.addFirst(pkg)
                    while (recentPackages.size > 10) recentPackages.removeLast()
                }
            }
        }
        if (forceStopStage > 0 && (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED)) {
            handleForceStopAutomation()
        }
        if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
            type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            handler.removeCallbacks(imeRecheckRunnable)
            handler.postDelayed(imeRecheckRunnable, 60L)
        } else if (type == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
            handler.removeCallbacks(imeRecheckRunnable)
            handler.postDelayed(imeRecheckRunnable, 120L)
        }
    }

    private fun handleForceStopAutomation() {
        if (SystemClock.uptimeMillis() > forceStopExpireAt) {
            forceStopStage = 0
            pendingForceStopPkg = null
            return
        }
        val root = rootInActiveWindow ?: return
        val rootPkg = root.packageName?.toString() ?: return
        if (!rootPkg.contains("settings", ignoreCase = true)) return

        if (forceStopStage == 1) {
            val nodes = root.findAccessibilityNodeInfosByText("Force stop")
            val btn = nodes?.firstOrNull { it.isClickable }
            if (btn != null) {
                if (btn.isEnabled) {
                    forceStopStage = 2
                    btn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                } else {
                    // Already stopped
                    forceStopStage = 0
                    pendingForceStopPkg = null
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
            }
        } else if (forceStopStage == 2) {
            val okBtn = root.findAccessibilityNodeInfosByViewId("android:id/button1")
                ?.firstOrNull { it.isClickable && it.isEnabled }
                ?: root.findAccessibilityNodeInfosByText("OK")
                    ?.firstOrNull { it.isClickable && it.isEnabled }
                ?: root.findAccessibilityNodeInfosByText("Force stop")
                    ?.firstOrNull { it.isClickable && it.isEnabled }
            if (okBtn != null) {
                okBtn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                forceStopStage = 0
                pendingForceStopPkg = null
                handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_HOME) }, 140L)
            }
        }
    }

    private fun updateImeBounds() {
        val minImeHeight = dpToPx(80).roundToInt()
        val imeWindow = runCatching {
            windows?.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        }.getOrNull()

        var nextActive = false
        var nextImeTop = -1
        if (imeWindow != null) {
            imeWindow.getBoundsInScreen(imeBounds)
            if (imeBounds.height() >= minImeHeight) {
                nextActive = true
                nextImeTop = imeBounds.top
            }
        }

        if (nextActive != imeActive || nextImeTop != imeTopPx) {
            imeActive = nextActive
            imeTopPx = nextImeTop
            if (imeActive && pieMenuOverlayLazy.isInitialized()) {
                pieMenuOverlay.dismiss()
            }
            syncOverlays(currentConfig)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            if (pieMenuOverlayLazy.isInitialized()) pieMenuOverlay.trimMemory()
            if (appSearchOverlayLazy.isInitialized()) appSearchOverlay.trimMemory()
            if (flowRecentsOverlayLazy.isInitialized()) flowRecentsOverlay.trimMemory()
        }
    }

    override fun onInterrupt() {
        if (rootKillExecutorLazy.isInitialized()) rootKillExecutor.shutdownNow()
        syncForegroundState(false)
        removeAllOverlays()
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        handler.removeCallbacksAndMessages(null)
        if (screenReceiverRegistered) {
            runCatching { unregisterReceiver(screenWakeReceiver) }
            screenReceiverRegistered = false
        }
        configRepository.removeListener(configListener)
        if (rootKillExecutorLazy.isInitialized()) rootKillExecutor.shutdownNow()
        syncForegroundState(false)
        removeAllOverlays()
        pieController.destroy()
        if (sliderHudOverlayLazy.isInitialized()) sliderHudOverlay.hide()
        if (pieMenuOverlayLazy.isInitialized()) pieMenuOverlay.destroy()
        if (flowRecentsOverlayLazy.isInitialized()) flowRecentsOverlay.destroy()
        if (appSearchOverlayLazy.isInitialized()) appSearchOverlay.destroy()
        if (cursorOverlayLazy.isInitialized()) cursorOverlay.destroy()
    }

    private fun syncForegroundState(enable: Boolean) {
        if (enable == isForegroundActive) return
        if (enable) {
            val channelId = "edgeflow_keep_alive"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(channelId) == null) {
                    val ch = NotificationChannel(channelId, "EdgeFlow Keep Alive", NotificationManager.IMPORTANCE_MIN).apply {
                        description = "Keeps EdgeFlow protected from low-memory termination"
                        setShowBadge(false)
                    }
                    nm.createNotificationChannel(ch)
                }
            }
            val openIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pi = PendingIntent.getActivity(
                this,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, channelId)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }
            val notif = builder
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("EdgeFlow Active")
                .setContentText("Gesture service protected")
                .setOngoing(true)
                .setContentIntent(pi)
                .apply {
                    @Suppress("DEPRECATION")
                    setPriority(Notification.PRIORITY_MIN)
                }
                .build()
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(101, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } else {
                    startForeground(101, notif)
                }
                isForegroundActive = true
            }
        } else {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            isForegroundActive = false
        }
    }

    private fun syncOverlays(cfg: AppConfig) {
        syncForegroundState(cfg.keepAliveNotification)
        val (screenW, screenH) = getScreenSize()
        val swipeThresholdPx = dpToPx(cfg.swipeThresholdDp)
        val longPressMs = cfg.longPressMs.toLong()
        val clearancePx = dpToPx(40).roundToInt()
        val minRemainingHeight = dpToPx(120).roundToInt()
        val isLandscape = screenW > screenH

        if (!cfg.perAppActionsEnabled || cfg.perAppOverrides.isEmpty()) {
            activeOverridePkg = null
        } else if (activeOverridePkg != null && cfg.perAppOverrides[activeOverridePkg]?.enabled != true) {
            activeOverridePkg = null
        }

        val desiredZones = mutableListOf<Triple<EdgeSide, EdgeSlot, EdgeZoneConfig>>()
        listOf(cfg.leftZone, cfg.rightZone, cfg.bottomZone).forEach { rootZone ->
            if (rootZone.side != EdgeSide.BOTTOM && rootZone.multiZoneEnabled) {
                EdgeSlot.entries.forEach { slot ->
                    desiredZones.add(Triple(rootZone.side, slot, cfg.effectiveZoneForApp(rootZone.side, slot, activeOverridePkg)))
                }
            } else {
                desiredZones.add(Triple(rootZone.side, EdgeSlot.MIDDLE, cfg.effectiveZoneForApp(rootZone.side, EdgeSlot.MIDDLE, activeOverridePkg)))
            }
        }

        val desiredKeys = desiredZones.map { it.first to it.second }.toSet()
        edgeViews.keys.filter { it !in desiredKeys }.forEach { staleKey ->
            edgeViews.remove(staleKey)?.let { view ->
                runCatching { windowManager.removeViewImmediate(view) }
            }
        }

        desiredZones.forEach { (side, slot, zone) ->
            val key = side to slot
            if (!zone.enabled) {
                edgeViews.remove(key)?.let { view ->
                    runCatching { windowManager.removeViewImmediate(view) }
                }
            } else {
                val safeTopLimit = if (imeActive && imeTopPx > clearancePx) imeTopPx - clearancePx else -1
                val hideForKeyboard = imeActive && (
                    zone.side == EdgeSide.BOTTOM ||
                        isLandscape ||
                        imeTopPx <= clearancePx ||
                        safeTopLimit < minRemainingHeight ||
                        safeTopLimit < (screenH * 0.45f).roundToInt()
                    )
                val effectiveScreenH = if (imeActive && safeTopLimit > 0) safeTopLimit else screenH
                val layoutParams = buildLayoutParams(zone, screenW, effectiveScreenH)
                val existing = edgeViews[key]

                if (existing == null) {
                    val triggerView = EdgeTriggerView(
                        context = this,
                        zoneConfig = zone,
                        swipeThresholdPx = swipeThresholdPx,
                        longPressMs = longPressMs,
                        hideZones = cfg.hideTriggerZones,
                        onGestureDetected = { gSide, gesture, rawX, rawY ->
                            handleGesture(gSide, slot, gesture, rawX, rawY)
                        },
                        onEdgeSlideDelta = { _, mode, deltaPx ->
                            handleEdgeSlide(mode, deltaPx)
                        },
                        onPieMove = { rawX, rawY ->
                            pieMenuOverlay.updatePointer(rawX, rawY)
                        },
                        onPieRelease = {
                            pieMenuOverlay.releasePointer()
                        },
                        onPieCancel = {
                            pieMenuOverlay.dismiss()
                        },
                        onCursorMove = { rawX, rawY ->
                            cursorOverlay.updateThumb(rawX, rawY)
                        },
                        onCursorSecondFinger = { },
                        onCursorRelease = {
                            val isLong = cursorLongPressArmed
                            cursorLongPressArmed = false
                            cursorOverlay.onInitialFingerReleased(isLong)
                        },
                        onCursorCancel = {
                            cursorLongPressArmed = false
                            cursorOverlay.dismiss()
                        },
                        canOpenPie = { pieController.isEnabled() },
                        onPieDoubleTapDisable = {
                            if (currentConfig.pieDoubleTapDisableEnabled) {
                                pieMenuOverlay.dismiss()
                                pieController.disableTemporarily(PieController.DEFAULT_DISABLE_MS)
                                Toast.makeText(this, "Pie disabled for 5s", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                    triggerView.visibility = if (hideForKeyboard) View.GONE else View.VISIBLE
                    runCatching {
                        windowManager.addView(triggerView, layoutParams)
                        edgeViews[key] = triggerView
                    }
                } else {
                    existing.updateConfig(zone, swipeThresholdPx, longPressMs, cfg.hideTriggerZones)
                    existing.visibility = if (hideForKeyboard) View.GONE else View.VISIBLE
                    runCatching { windowManager.updateViewLayout(existing, layoutParams) }
                }
            }
        }
    }

    private fun buildLayoutParams(
        zone: EdgeZoneConfig,
        screenW: Int,
        availableH: Int
    ): WindowManager.LayoutParams {
        val thicknessPx = dpToPx(zone.thicknessDp).roundToInt().coerceAtLeast(12)
        val widthPx: Int
        val heightPx: Int
        val gravity: Int
        var xOffset = 0
        var yOffset = 0

        when (zone.side) {
            EdgeSide.LEFT, EdgeSide.RIGHT -> {
                widthPx = thicknessPx
                heightPx = (availableH * (zone.lengthPercent / 100f)).roundToInt().coerceIn(60, availableH.coerceAtLeast(60))
                gravity = (if (zone.side == EdgeSide.LEFT) Gravity.START else Gravity.END) or Gravity.TOP
                val maxTop = (availableH - heightPx).coerceAtLeast(0)
                yOffset = (maxTop * (zone.offsetPercent / 100f)).roundToInt()
            }
            EdgeSide.BOTTOM -> {
                widthPx = (screenW * (zone.lengthPercent / 100f)).roundToInt().coerceAtLeast(120)
                heightPx = thicknessPx
                gravity = Gravity.BOTTOM or Gravity.START
                val maxLeft = (screenW - widthPx).coerceAtLeast(0)
                xOffset = (maxLeft * (zone.offsetPercent / 100f)).roundToInt()
            }
        }

        return WindowManager.LayoutParams(
            widthPx,
            heightPx,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.gravity = gravity
            this.x = xOffset
            this.y = yOffset
        }
    }

    private fun applyPerAppOverride(pkg: String?) {
        val cfg = currentConfig
        val nextOverride = if (cfg.perAppActionsEnabled && pkg != null) {
            cfg.perAppOverrides[pkg]?.takeIf { it.enabled }
        } else null
        val nextPkg = if (nextOverride != null) pkg else null
        if (nextPkg == activeOverridePkg) return

        activeOverridePkg = nextPkg
        val swipeThresholdPx = dpToPx(cfg.swipeThresholdDp)
        val longPressMs = cfg.longPressMs.toLong()
        edgeViews.forEach { (key, view) ->
            val effective = cfg.effectiveZoneForApp(key.first, key.second, activeOverridePkg)
            view.updateConfig(effective, swipeThresholdPx, longPressMs, cfg.hideTriggerZones)
            val targetVis = if (effective.enabled) View.VISIBLE else View.GONE
            if (view.visibility != targetVis) {
                view.visibility = targetVis
            }
        }
    }

    private fun handleGesture(side: EdgeSide, slot: EdgeSlot, gesture: GestureType, rawX: Float, rawY: Float) {
        val zone = currentConfig.effectiveZoneForApp(side, slot, activeOverridePkg)
        val action = zone.gestures[gesture] ?: return
        if (action.type == ActionType.NONE) return
        if (action.type == ActionType.OPEN_PIE_MENU && !pieController.isEnabled()) return

        if (zone.hapticEnabled) {
            vibrateHaptic()
        }
        if (action.type == ActionType.OPEN_PIE_MENU || action.type == ActionType.POINTER) {
            activePieSlot = slot
        }
        lastPointerTriggerDown = (gesture != GestureType.TAP && gesture != GestureType.DOUBLE_TAP)
        executeAction(side, action, rawX, rawY)
    }

    private fun handleEdgeSlide(mode: SliderMode, deltaPx: Float) {
        sliderAccumulator += deltaPx * currentConfig.sliderSensitivity

        when (mode) {
            SliderMode.MEDIA_VOLUME -> {
                val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                val stepPx = dpToPx(16)
                if (abs(sliderAccumulator) >= stepPx) {
                    val steps = (sliderAccumulator / stepPx).toInt()
                    sliderAccumulator -= steps * stepPx
                    val nextVol = (currentVol + steps).coerceIn(0, maxMediaVolume)
                    if (nextVol != currentVol) {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                    }
                    sliderHudOverlay.showOrUpdate(
                        SliderMode.MEDIA_VOLUME,
                        ((nextVol.toFloat() / maxMediaVolume) * 100).roundToInt()
                    )
                } else {
                    sliderHudOverlay.showOrUpdate(
                        SliderMode.MEDIA_VOLUME,
                        ((currentVol.toFloat() / maxMediaVolume) * 100).roundToInt()
                    )
                }
            }
            SliderMode.BRIGHTNESS -> {
                if (!Settings.System.canWrite(this)) {
                    sliderHudOverlay.showOrUpdate(SliderMode.BRIGHTNESS, 0, permissionMissing = true)
                    return
                }
                val resolver = contentResolver
                val current = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128)
                val stepPx = dpToPx(3)
                val deltaVal = (sliderAccumulator / stepPx).toInt()
                if (deltaVal != 0) {
                    sliderAccumulator -= deltaVal * stepPx
                    val next = (current + deltaVal * 3).coerceIn(5, 255)
                    if (next != current) {
                        Settings.System.putInt(
                            resolver,
                            Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                        )
                        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, next)
                    }
                    sliderHudOverlay.showOrUpdate(
                        SliderMode.BRIGHTNESS,
                        ((next / 255f) * 100).roundToInt()
                    )
                } else {
                    sliderHudOverlay.showOrUpdate(
                        SliderMode.BRIGHTNESS,
                        ((current / 255f) * 100).roundToInt()
                    )
                }
            }
            SliderMode.NONE -> Unit
        }
    }

    private fun tryRootKill(pkg: String): Boolean {
        if (!PKG_REGEX.matches(pkg)) return false
        return runCatching {
            val proc = ProcessBuilder("su", "-c", "am force-stop $pkg")
                .redirectErrorStream(true)
                .start()
            val finished = proc.waitFor(900L, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                false
            } else {
                proc.exitValue() == 0
            }
        }.getOrDefault(false)
    }

    private fun launchForceStopSettingsFlow(targetPkg: String) {
        pendingForceStopPkg = targetPkg
        forceStopStage = 1
        forceStopExpireAt = SystemClock.uptimeMillis() + 3500L
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$targetPkg")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }
        runCatching { startActivity(intent) }.onFailure {
            forceStopStage = 0
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    private fun executeAction(side: EdgeSide, action: GestureAction, rawX: Float, rawY: Float) {
        when (action.type) {
            ActionType.NONE, ActionType.FOLDER -> Unit
            ActionType.POINTER -> activateCursorFromPie(side, rawX, rawY, fingerStillDown = lastPointerTriggerDown)
            ActionType.DISABLE_PIE_5S -> {
                pieMenuOverlay.dismiss()
                pieController.disableTemporarily(PieController.DEFAULT_DISABLE_MS)
                Toast.makeText(this, "Pie disabled for 5s", Toast.LENGTH_SHORT).show()
            }
            ActionType.SCROLL_UP -> performScrollAction(forward = false, toEnd = false)
            ActionType.SCROLL_DOWN -> performScrollAction(forward = true, toEnd = false)
            ActionType.SCROLL_TOP -> performScrollAction(forward = false, toEnd = true)
            ActionType.SCROLL_BOTTOM -> performScrollAction(forward = true, toEnd = true)
            ActionType.CLIPBOARD_COPY -> performTextNodeAction(AccessibilityNodeInfo.ACTION_COPY)
            ActionType.CLIPBOARD_PASTE -> performTextNodeAction(AccessibilityNodeInfo.ACTION_PASTE)
            ActionType.CLIPBOARD_CUT -> performTextNodeAction(AccessibilityNodeInfo.ACTION_CUT)
            ActionType.CLIPBOARD_SELECT_ALL -> performSelectAllAction()
            ActionType.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            ActionType.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            ActionType.RECENTS -> {
                if (currentConfig.flowRecentsEnabled) {
                    val (w, h) = getScreenSize()
                    val ax = if (rawX > 0f) rawX else w / 2f
                    val ay = if (rawY > 0f) rawY else h / 2f
                    flowRecentsOverlay.show(recentPackages.toList(), ax, ay, w, h)
                } else {
                    performGlobalAction(GLOBAL_ACTION_RECENTS)
                }
            }
            ActionType.NOTIFICATIONS -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            ActionType.QUICK_SETTINGS -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            ActionType.POWER_DIALOG -> performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
            ActionType.LOCK_SCREEN -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            }
            ActionType.SPLIT_SCREEN -> performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            ActionType.PREVIOUS_APP -> {
                performGlobalAction(GLOBAL_ACTION_RECENTS)
                handler.removeCallbacks(secondRecentsRunnable)
                handler.postDelayed(secondRecentsRunnable, 110L)
            }
            ActionType.TAKE_SCREENSHOT -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            }
            ActionType.TOGGLE_WIFI -> {
                val wifiAction = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Settings.Panel.ACTION_WIFI
                } else {
                    Settings.ACTION_WIFI_SETTINGS
                }
                val intent = Intent(wifiAction).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { startActivity(intent) }
            }
            ActionType.TOGGLE_BLUETOOTH -> {
                val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { startActivity(intent) }
            }
            ActionType.TOGGLE_FLASHLIGHT -> {
                val id = torchCameraId ?: return
                runCatching {
                    isTorchOn = !isTorchOn
                    cameraManager.setTorchMode(id, isTorchOn)
                }
            }
            ActionType.KILL_FOREGROUND_APP -> {
                val targetPkg = lastForegroundPackage
                if (targetPkg.isNullOrBlank() || targetPkg.contains("launcher", ignoreCase = true)) {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    return
                }
                rootKillExecutor.execute {
                    val killedViaRoot = tryRootKill(targetPkg)
                    handler.post {
                        if (killedViaRoot) {
                            if (lastForegroundPackage == targetPkg) lastForegroundPackage = null
                        } else {
                            launchForceStopSettingsFlow(targetPkg)
                        }
                    }
                }
            }
            ActionType.APP_SEARCH -> {
                appSearchOverlay.show(currentConfig.fuzzyAppSearch)
            }
            ActionType.SWITCH_KEYBOARD -> {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                runCatching { imm.showInputMethodPicker() }
            }
            ActionType.OPEN_EDGEFLOW -> {
                val intent = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                runCatching { startActivity(intent) }
            }
            ActionType.OPEN_PIE_MENU -> {
                if (!pieController.isEnabled()) return
                activePieSide = side
                val pieZone = currentConfig.effectiveZoneForApp(side, activePieSlot, activeOverridePkg)
                val (w, h) = getScreenSize()
                val usableH = if (imeTopPx > 0) imeTopPx else h
                val cx = if (rawX > 0f) rawX else w / 2f
                val cy = if (rawY > 0f) rawY else usableH / 2f
                pieMenuOverlay.show(
                    side = side,
                    slices = pieZone.pieSlices,
                    innerArcCount = pieZone.innerArcCount,
                    pieScale = pieZone.pieScale,
                    iconSizeScale = pieZone.pieIconSizeScale,
                    arcSpread = pieZone.pieArcSpread,
                    ringGapScale = pieZone.pieRingGapScale,
                    touchPaddingDp = pieZone.pieTouchPaddingDp,
                    folderOpenDelayMs = pieZone.folderOpenDelayMs,
                    showLabels = pieZone.pieShowLabels,
                    use8BitIcons = currentConfig.pieUse8BitIcons,
                    pixelateAppIcons = currentConfig.piePixelateAppIcons,
                    anchorX = cx,
                    anchorY = cy,
                    screenWidth = w,
                    screenHeight = usableH
                )
            }
            ActionType.SET_MEDIA_VOLUME -> {
                val pct = (action.intValue ?: 50).coerceIn(0, 100)
                val targetVol = (maxMediaVolume * (pct / 100f)).roundToInt().coerceIn(0, maxMediaVolume)
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                sliderHudOverlay.showOrUpdate(SliderMode.MEDIA_VOLUME, pct)
            }
            ActionType.LAUNCH_APP -> {
                val pkg = action.packageName ?: return
                val launchIntent = packageManager.getLaunchIntentForPackage(pkg)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (launchIntent != null) {
                    runCatching { startActivity(launchIntent) }
                }
            }
            ActionType.LAUNCH_ACTIVITY -> {
                val pkg = action.packageName ?: return
                val act = action.activityName ?: return
                val intent = Intent().apply {
                    component = ComponentName(pkg, act)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { startActivity(intent) }
            }
            ActionType.LAUNCH_SHORTCUT -> {
                val uri = action.shortcutUri ?: return
                runCatching {
                    val intent = Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(intent)
                }
            }
        }
    }

    private fun activateCursorFromPie(side: EdgeSide, rx: Float, ry: Float, fingerStillDown: Boolean = true) {
        cursorLongPressArmed = false
        val effective = currentConfig.zoneFor(side).effectiveZone(activePieSlot)
        if (effective.hapticEnabled) {
            vibrateHaptic()
        }
        val (w, h) = getScreenSize()
        if (fingerStillDown) {
            (edgeViews[side to activePieSlot] ?: edgeViews[side to EdgeSlot.MIDDLE])?.enterCursorMode()
        }
        cursorOverlay.show(
            startRawX = rx,
            startRawY = ry,
            screenWidth = w,
            screenHeight = h,
            sizeScale = currentConfig.cursorSizeScale,
            opacity = currentConfig.cursorOpacity,
            speed = currentConfig.cursorSpeed,
            mode = currentConfig.cursorMode,
            timeoutMs = currentConfig.cursorTimeoutMs,
            offsetXdp = effective.cursorOffsetXdp,
            offsetYdp = effective.cursorOffsetYdp,
            fingerStillDown = fingerStillDown
        )
    }

    private fun performTextNodeAction(nodeAction: Int) {
        val root = rootInActiveWindow ?: return
        val focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
        focus?.performAction(nodeAction)
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            focus?.recycle()
            root.recycle()
        }
    }

    private fun performSelectAllAction() {
        val root = rootInActiveWindow ?: return
        val focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
        if (focus != null) {
            val len = focus.text?.length ?: 0
            val args = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
            }
            if (!focus.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)) {
                focus.performAction(AccessibilityNodeInfo.ACTION_SELECT)
            }
        }
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            focus?.recycle()
            root.recycle()
        }
    }

    private fun performScrollAction(forward: Boolean, toEnd: Boolean) {
        val root = rootInActiveWindow
        val scrollable = root?.let { findScrollableNode(it) }
        val nodeAction = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        var handled = false
        if (scrollable != null) {
            if (toEnd) {
                var steps = 0
                while (steps < 14 && scrollable.performAction(nodeAction)) {
                    handled = true
                    steps++
                }
            } else {
                handled = scrollable.performAction(nodeAction)
            }
        }
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            if (scrollable != null && scrollable !== root) scrollable.recycle()
            root?.recycle()
        }
        if (!handled && !toEnd) {
            val (w, h) = getScreenSize()
            val x = w * 0.5f
            val startY = if (forward) h * 0.72f else h * 0.28f
            val endY = if (forward) h * 0.28f else h * 0.72f
            val path = Path().apply {
                moveTo(x, startY)
                lineTo(x, endY)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, 180L))
                .build()
            dispatchGesture(gesture, null, null)
        }
    }

    private fun findScrollableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.addLast(root)
        var visited = 0
        var best: AccessibilityNodeInfo? = null
        while (queue.isNotEmpty() && visited < 64) {
            val node = queue.removeFirst()
            visited++
            if (node.isScrollable && node.isVisibleToUser) {
                best = node
                break
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.addLast(it) }
            }
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && node !== root) {
                node.recycle()
            }
        }
        while (queue.isNotEmpty()) {
            val rem = queue.removeFirst()
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && rem !== root) {
                rem.recycle()
            }
        }
        return best
    }

    private fun dispatchCursorTap(x: Float, y: Float, isLongPress: Boolean) {
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 0.5f, y + 0.5f)
        }
        val duration = if (isLongPress) 650L else 75L
        val stroke = GestureDescription.StrokeDescription(path, 0L, duration)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                cursorOverlay.resumeAfterTap()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                Toast.makeText(this@EdgeAccessibilityService, "Tap cancelled by system", Toast.LENGTH_SHORT).show()
                cursorOverlay.resumeAfterTap()
            }
        }, handler)
        if (!dispatched) {
            Toast.makeText(this, "Tap gesture rejected", Toast.LENGTH_SHORT).show()
            cursorOverlay.resumeAfterTap()
        }
    }

    private fun getScreenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun dpToPx(dp: Int): Float = dp * resources.displayMetrics.density

    private fun removeAllOverlays() {
        edgeViews.values.forEach { view ->
            runCatching { windowManager.removeViewImmediate(view) }
        }
        edgeViews.clear()
    }

    companion object {
        private val PKG_REGEX = Regex("^[a-zA-Z0-9._]+$")
        @Volatile
        var instance: EdgeAccessibilityService? = null
            private set

        fun isRunning(): Boolean = instance != null
    }
}
