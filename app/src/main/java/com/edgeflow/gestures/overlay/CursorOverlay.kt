package com.edgeflow.gestures.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.max
import kotlin.math.roundToInt

class CursorOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onTapAt: (Float, Float, Boolean) -> Unit
) {
    private var cursorView: PixelCursorView? = null
    private var isAdded = false
    private var isShowing = false

    private val layoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
    }

    fun show(
        startRawX: Float,
        startRawY: Float,
        screenWidth: Int,
        screenHeight: Int,
        sizeScale: Float,
        opacity: Float,
        speed: Float
    ) {
        val view = cursorView ?: PixelCursorView(context).also { cursorView = it }
        view.bind(startRawX, startRawY, screenWidth, screenHeight, sizeScale, opacity, speed)
        view.visibility = View.VISIBLE

        if (!isAdded) {
            runCatching {
                windowManager.addView(view, layoutParams)
                isAdded = true
            }
        }
        isShowing = true
    }

    fun updateThumb(rawX: Float, rawY: Float) {
        if (isShowing) {
            cursorView?.updateThumb(rawX, rawY)
        }
    }

    fun releaseAndTap(isLongPress: Boolean) {
        if (!isShowing) return
        val view = cursorView
        val tx = view?.cursorX ?: 0f
        val ty = view?.cursorY ?: 0f
        dismiss()
        if (tx > 0f && ty > 0f) {
            onTapAt(tx, ty, isLongPress)
        }
    }

    fun dismiss() {
        if (isShowing) {
            cursorView?.visibility = View.GONE
            isShowing = false
        }
    }

    fun destroy() {
        val view = cursorView
        if (isAdded && view != null) {
            runCatching { windowManager.removeViewImmediate(view) }
        }
        isAdded = false
        isShowing = false
        cursorView = null
    }

    @SuppressLint("ViewConstructor")
    private class PixelCursorView(context: Context) : View(context) {

        private val density = resources.displayMetrics.density
        var cursorX = 0f
            private set
        var cursorY = 0f
            private set

        private var lastThumbX = 0f
        private var lastThumbY = 0f
        private var screenW = 1080
        private var screenH = 2200
        private var sizeScale = 1.0f
        private var opacity = 0.95f
        private var effectiveGain = 2.2f

        private val outlinePaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
        }
        private val fillPaint = Paint().apply {
            color = Color.rgb(34, 211, 238)
            style = Paint.Style.FILL
        }
        private val highlightPaint = Paint().apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        private val padPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(55, 86, 194, 255)
            style = Paint.Style.FILL
        }
        private val padRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 86, 194, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
        }

        // 12x16 8-bit pixel arrow bitmap grid: 0=empty, 1=black outline, 2=cyan fill, 3=white highlight
        private val sprite = arrayOf(
            intArrayOf(1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
            intArrayOf(1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
            intArrayOf(1, 3, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0),
            intArrayOf(1, 3, 2, 1, 0, 0, 0, 0, 0, 0, 0, 0),
            intArrayOf(1, 3, 2, 2, 1, 0, 0, 0, 0, 0, 0, 0),
            intArrayOf(1, 3, 2, 2, 2, 1, 0, 0, 0, 0, 0, 0),
            intArrayOf(1, 3, 2, 2, 2, 2, 1, 0, 0, 0, 0, 0),
            intArrayOf(1, 3, 2, 2, 2, 2, 2, 1, 0, 0, 0, 0),
            intArrayOf(1, 3, 2, 2, 2, 2, 2, 2, 1, 0, 0, 0),
            intArrayOf(1, 3, 2, 2, 2, 2, 2, 2, 2, 1, 0, 0),
            intArrayOf(1, 2, 2, 2, 2, 2, 1, 1, 1, 1, 1, 0),
            intArrayOf(1, 2, 2, 1, 2, 2, 1, 0, 0, 0, 0, 0),
            intArrayOf(1, 2, 1, 0, 1, 2, 2, 1, 0, 0, 0, 0),
            intArrayOf(1, 1, 0, 0, 1, 2, 2, 1, 0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0, 0, 1, 2, 2, 1, 0, 0, 0),
            intArrayOf(0, 0, 0, 0, 0, 0, 1, 1, 0, 0, 0, 0)
        )

        fun bind(
            startX: Float,
            startY: Float,
            w: Int,
            h: Int,
            newSizeScale: Float,
            newOpacity: Float,
            newSpeed: Float
        ) {
            screenW = w
            screenH = h
            sizeScale = newSizeScale.coerceIn(0.65f, 1.80f)
            opacity = newOpacity.coerceIn(0.30f, 1.0f)

            // Normalize cursor speed to screen size so big & small screens are equally fast to cross
            val diagNorm = (max(w, h) / (780f * density)).coerceIn(0.85f, 2.0f)
            effectiveGain = newSpeed.coerceIn(1.0f, 4.5f) * diagNorm

            lastThumbX = startX
            lastThumbY = startY

            // Start cursor above the thumb (like the name pill) and slightly inward
            val inwardOffset = if (startX > w / 2f) -56f * density else 56f * density
            cursorX = (startX + inwardOffset).coerceIn(8f, (w - 8f).coerceAtLeast(8f))
            cursorY = (startY - 135f * density).coerceIn(8f, (h - 8f).coerceAtLeast(8f))

            val alphaInt = (opacity * 255).roundToInt().coerceIn(40, 255)
            outlinePaint.alpha = alphaInt
            fillPaint.alpha = alphaInt
            highlightPaint.alpha = alphaInt
            invalidate()
        }

        fun updateThumb(rawX: Float, rawY: Float) {
            val dx = (rawX - lastThumbX) * effectiveGain
            val dy = (rawY - lastThumbY) * effectiveGain
            lastThumbX = rawX
            lastThumbY = rawY

            cursorX = (cursorX + dx).coerceIn(2f, (screenW - 2f).coerceAtLeast(2f))
            cursorY = (cursorY + dy).coerceIn(2f, (screenH - 2f).coerceAtLeast(2f))
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            // Subtle thumb-anchor ring at current thumb position
            canvas.drawCircle(lastThumbX, lastThumbY, 18f * density, padPaint)
            canvas.drawCircle(lastThumbX, lastThumbY, 18f * density, padRingPaint)

            // 8-bit pixel arrow anchored with hotspot (0,0) at (cursorX, cursorY)
            val pxSize = (2.6f * density * sizeScale).coerceAtLeast(3f)
            for (row in sprite.indices) {
                val cols = sprite[row]
                val top = cursorY + row * pxSize
                for (col in cols.indices) {
                    val code = cols[col]
                    if (code == 0) continue
                    val paint = when (code) {
                        1 -> outlinePaint
                        2 -> fillPaint
                        else -> highlightPaint
                    }
                    val left = cursorX + col * pxSize
                    canvas.drawRect(left, top, left + pxSize + 0.5f, top + pxSize + 0.5f, paint)
                }
            }
        }
    }
}
