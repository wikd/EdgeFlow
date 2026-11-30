package com.edgeflow.gestures.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.edgeflow.gestures.data.ConfigRepository
import com.edgeflow.gestures.model.ActionType
import com.edgeflow.gestures.model.AppConfig
import com.edgeflow.gestures.model.EdgeSide
import com.edgeflow.gestures.model.EdgeZoneConfig
import com.edgeflow.gestures.model.GestureAction
import com.edgeflow.gestures.model.GestureType
import com.edgeflow.gestures.model.SliderMode
import com.edgeflow.gestures.overlay.EdgeTriggerView
import com.edgeflow.gestures.overlay.PieMenuOverlay
import com.edgeflow.gestures.overlay.SliderHudOverlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

class EdgeAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private lateinit var audioManager: AudioManager
    private lateinit var cameraManager: CameraManager
    private lateinit var vibrator: Vibrator
    private lateinit var configRepository: ConfigRepository
    private lateinit var sliderHudOverlay: SliderHudOverlay
    private lateinit var pieMenuOverlay: PieMenuOverlay

    private val hapticEffect = VibrationEffect.createOneShot(14L, VibrationEffect.DEFAULT_AMPLITUDE)
    private val edgeViews = mutableMapOf<EdgeSide, EdgeTriggerView>()
    private var currentConfig = AppConfig()
    private var torchCameraId: String? = null
    private var isTorchOn = false
    private var sliderAccumulator = 0f

    private val handler = Handler(Looper.getMainLooper())
    private val secondRecentsRunnable = Runnable { performGlobalAction(GLOBAL_ACTION_RECENTS) }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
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
        sliderHudOverlay = SliderHudOverlay(this, windowManager)
        pieMenuOverlay = PieMenuOverlay(this, windowManager) { action ->
            if (currentConfig.rightZone.hapticEnabled || currentConfig.leftZone.hapticEnabled) {
                vibrator.vibrate(hapticEffect)
            }
            executeAction(EdgeSide.RIGHT, action, 0f, 0f)
        }

        serviceScope.launch {
            configRepository.config.collectLatest { cfg ->
                currentConfig = cfg
                syncOverlays(cfg)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        removeAllOverlays()
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        handler.removeCallbacksAndMessages(null)
        removeAllOverlays()
        sliderHudOverlay.hide()
        pieMenuOverlay.dismiss()
        serviceScope.cancel()
    }

    private fun syncOverlays(cfg: AppConfig) {
        val (screenW, screenH) = getScreenSize()
        val swipeThresholdPx = dpToPx(cfg.swipeThresholdDp)
        val longPressMs = cfg.longPressMs.toLong()

        listOf(cfg.leftZone, cfg.rightZone, cfg.bottomZone).forEach { zone ->
            if (!zone.enabled) {
                edgeViews.remove(zone.side)?.let { view ->
                    runCatching { windowManager.removeViewImmediate(view) }
                }
            } else {
                val layoutParams = buildLayoutParams(zone, screenW, screenH)
                val existing = edgeViews[zone.side]
                if (existing == null) {
                    val triggerView = EdgeTriggerView(
                        context = this,
                        zoneConfig = zone,
                        swipeThresholdPx = swipeThresholdPx,
                        longPressMs = longPressMs,
                        onGestureDetected = { side, gesture, rawX, rawY ->
                            handleGesture(side, gesture, rawX, rawY)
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
                        }
                    )
                    runCatching {
                        windowManager.addView(triggerView, layoutParams)
                        edgeViews[zone.side] = triggerView
                    }
                } else {
                    existing.updateConfig(zone, swipeThresholdPx, longPressMs)
                    runCatching { windowManager.updateViewLayout(existing, layoutParams) }
                }
            }
        }
    }

    private fun buildLayoutParams(
        zone: EdgeZoneConfig,
        screenW: Int,
        screenH: Int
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
                heightPx = (screenH * (zone.lengthPercent / 100f)).roundToInt().coerceAtLeast(100)
                gravity = (if (zone.side == EdgeSide.LEFT) Gravity.START else Gravity.END) or Gravity.TOP
                val maxTop = (screenH - heightPx).coerceAtLeast(0)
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
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.gravity = gravity
            this.x = xOffset
            this.y = yOffset
        }
    }

    private fun handleGesture(side: EdgeSide, gesture: GestureType, rawX: Float, rawY: Float) {
        val zone = currentConfig.zoneFor(side)
        val action = zone.gestures[gesture] ?: return
        if (action.type == ActionType.NONE) return

        if (zone.hapticEnabled) {
            vibrator.vibrate(hapticEffect)
        }
        executeAction(side, action, rawX, rawY)
    }

    private fun handleEdgeSlide(mode: SliderMode, deltaPx: Float) {
        sliderAccumulator += deltaPx * currentConfig.sliderSensitivity

        when (mode) {
            SliderMode.MEDIA_VOLUME -> {
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                val stepPx = dpToPx(16)
                if (abs(sliderAccumulator) >= stepPx) {
                    val steps = (sliderAccumulator / stepPx).toInt()
                    sliderAccumulator -= steps * stepPx
                    val nextVol = (currentVol + steps).coerceIn(0, maxVol)
                    if (nextVol != currentVol) {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                    }
                    sliderHudOverlay.showOrUpdate(
                        SliderMode.MEDIA_VOLUME,
                        ((nextVol.toFloat() / maxVol) * 100).roundToInt()
                    )
                } else {
                    sliderHudOverlay.showOrUpdate(
                        SliderMode.MEDIA_VOLUME,
                        ((currentVol.toFloat() / maxVol) * 100).roundToInt()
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
                    Settings.System.putInt(
                        resolver,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                    )
                    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, next)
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

    private fun executeAction(side: EdgeSide, action: GestureAction, rawX: Float, rawY: Float) {
        when (action.type) {
            ActionType.NONE -> Unit
            ActionType.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            ActionType.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            ActionType.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            ActionType.NOTIFICATIONS -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            ActionType.QUICK_SETTINGS -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            ActionType.POWER_DIALOG -> performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
            ActionType.LOCK_SCREEN -> performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            ActionType.SPLIT_SCREEN -> performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            ActionType.PREVIOUS_APP -> {
                performGlobalAction(GLOBAL_ACTION_RECENTS)
                handler.removeCallbacks(secondRecentsRunnable)
                handler.postDelayed(secondRecentsRunnable, 110L)
            }
            ActionType.TOGGLE_FLASHLIGHT -> {
                val id = torchCameraId ?: return
                runCatching {
                    isTorchOn = !isTorchOn
                    cameraManager.setTorchMode(id, isTorchOn)
                }
            }
            ActionType.OPEN_PIE_MENU -> {
                val (w, h) = getScreenSize()
                val cx = if (rawX > 0f) rawX else w / 2f
                val cy = if (rawY > 0f) rawY else h / 2f
                pieMenuOverlay.show(
                    side = side,
                    slices = currentConfig.pieSlices,
                    pieScale = currentConfig.pieScale,
                    showLabels = currentConfig.pieShowLabels,
                    anchorX = cx,
                    anchorY = cy,
                    screenWidth = w,
                    screenHeight = h
                )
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
        @Volatile
        var instance: EdgeAccessibilityService? = null
            private set

        fun isRunning(): Boolean = instance != null
    }
}
