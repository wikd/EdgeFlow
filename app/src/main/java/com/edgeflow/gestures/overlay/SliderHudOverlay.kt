package com.edgeflow.gestures.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.edgeflow.gestures.model.SliderMode
import kotlin.math.roundToInt

class SliderHudOverlay(
    private val context: Context,
    private val windowManager: WindowManager
) {
    private val handler = Handler(Looper.getMainLooper())
    private var hudView: HudView? = null
    private var isShowing = false
    private var lastMode: SliderMode? = null
    private var lastPercent: Int = -1
    private var lastPermissionMissing: Boolean = false

    private val hideRunnable = Runnable { hide() }

    fun showNotice(message: String, durationMs: Long = 1500L, progressPercent: Int = 100) {
        handler.removeCallbacks(hideRunnable)
        handler.postDelayed(hideRunnable, durationMs)
        val view = hudView ?: HudView(context).also { hudView = it }
        view.updateNotice(message, progressPercent)
        if (!isShowing) {
            val params = WindowManager.LayoutParams(
                dp(230),
                dp(52),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(72)
            }
            try {
                windowManager.addView(view, params)
                isShowing = true
            } catch (_: Exception) {
            }
        }
    }

    fun showOrUpdate(mode: SliderMode, percent: Int, permissionMissing: Boolean = false) {
        val clamped = percent.coerceIn(0, 100)
        handler.removeCallbacks(hideRunnable)
        handler.postDelayed(hideRunnable, 1100L)

        if (isShowing && lastMode == mode && lastPercent == clamped && lastPermissionMissing == permissionMissing) {
            return
        }
        lastMode = mode
        lastPercent = clamped
        lastPermissionMissing = permissionMissing

        val view = hudView ?: HudView(context).also { hudView = it }
        view.updateState(mode, clamped, permissionMissing)

        if (!isShowing) {
            val params = WindowManager.LayoutParams(
                dp(230),
                dp(68),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(72)
            }
            try {
                windowManager.addView(view, params)
                isShowing = true
            } catch (_: Exception) {
            }
        }
    }

    fun hide() {
        handler.removeCallbacks(hideRunnable)
        val view = hudView
        if (isShowing && view != null) {
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
            isShowing = false
            lastPercent = -1
        }
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).roundToInt()

    private class HudView(context: Context) : View(context) {
        private var mode: SliderMode = SliderMode.MEDIA_VOLUME
        private var noticeText: String? = null
        private var percent: Int = 50
        private var permissionMissing: Boolean = false

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(230, 24, 26, 32)
        }
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(80, 255, 255, 255)
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(103, 196, 255)
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, context.resources.displayMetrics)
        }
        private val rect = RectF()
        private val trackRect = RectF()
        private val fillRect = RectF()

        fun updateState(mode: SliderMode, percent: Int, permissionMissing: Boolean) {
            this.noticeText = null
            this.mode = mode
            this.percent = percent
            this.permissionMissing = permissionMissing
            invalidate()
        }

        fun updateNotice(msg: String, progressPercent: Int) {
            this.noticeText = msg
            this.percent = progressPercent.coerceIn(0, 100)
            this.permissionMissing = false
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val density = resources.displayMetrics.density
            val radius = 20f * density
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            canvas.drawRoundRect(rect, radius, radius, bgPaint)

            val padX = 18f * density
            val label = noticeText ?: when {
                permissionMissing -> "Grant Write Settings for Brightness"
                mode == SliderMode.BRIGHTNESS -> "Brightness  $percent%"
                else -> "Volume  $percent%"
            }
            canvas.drawText(label, padX, 26f * density, textPaint)

            val barTop = 38f * density
            val barHeight = 8f * density
            val barWidth = width - padX * 2f
            trackRect.set(padX, barTop, padX + barWidth, barTop + barHeight)
            canvas.drawRoundRect(trackRect, barHeight / 2f, barHeight / 2f, trackPaint)

            val fillW = if (permissionMissing) 0f else barWidth * (percent / 100f)
            fillRect.set(padX, barTop, padX + fillW, barTop + barHeight)
            canvas.drawRoundRect(fillRect, barHeight / 2f, barHeight / 2f, fillPaint)
        }
    }
}
