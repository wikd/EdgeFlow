package com.edgeflow.gestures.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.edgeflow.gestures.model.CursorMode
import com.edgeflow.gestures.model.EdgeSide
import kotlin.math.hypot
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
    private var isTouchable = false

    private fun buildLayoutParams(touchable: Boolean): WindowManager.LayoutParams {
        val baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        val flags = if (touchable) baseFlags else (baseFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    fun show(
        startRawX: Float,
        startRawY: Float,
        screenWidth: Int,
        screenHeight: Int,
        sizeScale: Float,
        opacity: Float,
        speed: Float,
        mode: CursorMode,
        timeoutMs: Int,
        offsetXdp: Int = -80,
        offsetYdp: Int = 0,
        fingerStillDown: Boolean = true,
        side: EdgeSide = EdgeSide.BOTTOM
    ) {
        val view = cursorView ?: PixelCursorView(
            context = context,
            onTriggerTap = { tx, ty, isLong ->
                triggerTapKeepAlive(tx, ty, isLong)
            },
            onDismissRequested = {
                dismiss()
            }
        ).also { cursorView = it }

        view.bind(startRawX, startRawY, screenWidth, screenHeight, sizeScale, opacity, speed, mode, timeoutMs, offsetXdp, offsetYdp, side)
        view.visibility = View.VISIBLE
        val startTouchable = !fingerStillDown

        if (!isAdded) {
            isTouchable = startTouchable
            runCatching {
                windowManager.addView(view, buildLayoutParams(startTouchable))
                isAdded = true
            }
        } else {
            setTouchable(startTouchable)
        }
        isShowing = true
        if (startTouchable) {
            view.startPadCountdown()
        }
    }

    fun updateThumb(rawX: Float, rawY: Float) {
        if (isShowing) {
            cursorView?.updateThumb(rawX, rawY)
        }
    }

    fun onInitialFingerReleased(secondFingerLongPress: Boolean) {
        if (!isShowing) return
        val view = cursorView ?: return
        if (view.isHoveringDismiss) {
            dismiss()
            return
        }
        if (view.mode == CursorMode.RELEASE_TAP) {
            triggerTapKeepAlive(view.cursorX, view.cursorY, secondFingerLongPress)
        } else {
            setTouchable(true)
            view.startPadCountdown()
        }
    }

    private fun triggerTapKeepAlive(tx: Float, ty: Float, isLong: Boolean) {
        if (!isShowing) return
        cursorView?.stopCountdown()
        setTouchable(false)
        if (tx > 0f && ty > 0f) {
            cursorView?.visibility = View.GONE
            onTapAt(tx, ty, isLong)
        } else {
            resumeAfterTap()
        }
    }

    fun resumeAfterTap() {
        if (!isShowing) return
        cursorView?.visibility = View.VISIBLE
        setTouchable(true)
        cursorView?.startPadCountdown()
    }

    private fun setTouchable(touchable: Boolean) {
        if (isTouchable == touchable) return
        isTouchable = touchable
        val view = cursorView
        if (isAdded && view != null) {
            runCatching {
                windowManager.removeViewImmediate(view)
                windowManager.addView(view, buildLayoutParams(touchable))
            }.onFailure {
                runCatching { windowManager.updateViewLayout(view, buildLayoutParams(touchable)) }
            }
        }
    }

    fun dismiss() {
        if (isShowing) {
            cursorView?.stopCountdown()
            cursorView?.clearDismissHover()
            cursorView?.visibility = View.GONE
            isShowing = false
            setTouchable(false)
        }
    }

    fun destroy() {
        val view = cursorView
        cursorView?.stopCountdown()
        if (isAdded && view != null) {
            runCatching { windowManager.removeViewImmediate(view) }
        }
        isAdded = false
        isShowing = false
        cursorView = null
    }

    @SuppressLint("ViewConstructor")
    private class PixelCursorView(
        context: Context,
        private val onTriggerTap: (Float, Float, Boolean) -> Unit,
        private val onDismissRequested: () -> Unit
    ) : View(context) {

        private val handler = Handler(Looper.getMainLooper())
        private val density = resources.displayMetrics.density

        init {
            isClickable = true
            isFocusable = false
        }

        var cursorX = 0f
            private set
        var cursorY = 0f
            private set
        var mode = CursorMode.RELEASE_TAP
            private set
        var isHoveringDismiss = false
            private set
        private var spawnSide = EdgeSide.BOTTOM

        private var lastThumbX = 0f
        private var lastThumbY = 0f
        private var screenW = 1080
        private var screenH = 2200
        private var sizeScale = 1.0f
        private var opacity = 0.95f
        private var effectiveGain = 2.2f
        private var timeoutMs = 3500L

        private var countdownActive = false
        private var countdownStartAt = 0L
        private var timerProgress = 1f // 1.0 -> 0.0

        private var padDownX = 0f
        private var padDownY = 0f
        private var padDownTime = 0L
        private var padMoved = false
        private var padDismissed = false
        private var padMaxPointers = 1

        private val tickRunnable = object : Runnable {
            override fun run() {
                if (!countdownActive) return
                val elapsed = SystemClock.uptimeMillis() - countdownStartAt
                val remaining = (timeoutMs - elapsed).coerceAtLeast(0L)
                timerProgress = remaining.toFloat() / timeoutMs.toFloat()
                invalidate()
                if (remaining == 0L) {
                    countdownActive = false
                    onDismissRequested()
                } else {
                    handler.postDelayed(this, 50L)
                }
            }
        }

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
            color = Color.argb(60, 86, 194, 255)
            style = Paint.Style.FILL
        }
        private val padRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 86, 194, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1.8f * density
        }
        private val timerArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(34, 211, 238)
            style = Paint.Style.STROKE
            strokeWidth = 3.2f * density
            strokeCap = Paint.Cap.ROUND
        }
        private val timerRect = RectF()
        private val dismissFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 22, 26, 35)
            style = Paint.Style.FILL
        }
        private val dismissRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 2f * density
        }
        private val dismissActiveFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 220, 53, 69)
            style = Paint.Style.FILL
        }
        private val dismissActiveRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 130, 140)
            style = Paint.Style.STROKE
            strokeWidth = 2.6f * density
        }
        private val dismissCrossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * density
            strokeCap = Paint.Cap.ROUND
        }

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
            newSpeed: Float,
            newMode: CursorMode,
            newTimeoutMs: Int,
            offsetXdp: Int,
            offsetYdp: Int,
            side: EdgeSide = EdgeSide.BOTTOM
        ) {
            stopCountdown()
            isHoveringDismiss = false
            padDismissed = false
            spawnSide = side
            screenW = w
            screenH = h
            sizeScale = newSizeScale.coerceIn(0.65f, 1.80f)
            opacity = newOpacity.coerceIn(0.30f, 1.0f)
            mode = newMode
            timeoutMs = newTimeoutMs.coerceIn(1000, 8000).toLong()

            val diagNorm = (max(w, h) / (780f * density)).coerceIn(0.85f, 2.0f)
            effectiveGain = newSpeed.coerceIn(1.0f, 4.5f) * diagNorm

            lastThumbX = startX
            lastThumbY = startY

            cursorX = (startX + offsetXdp * density).coerceIn(8f, (w - 8f).coerceAtLeast(8f))
            cursorY = (startY + offsetYdp * density).coerceIn(8f, (h - 8f).coerceAtLeast(8f))

            val alphaInt = (opacity * 255).roundToInt().coerceIn(40, 255)
            outlinePaint.alpha = alphaInt
            fillPaint.alpha = alphaInt
            highlightPaint.alpha = alphaInt

            if (mode == CursorMode.RELEASE_TAP) {
                startPadCountdown()
            } else {
                invalidate()
            }
        }

        fun startPadCountdown() {
            handler.removeCallbacks(tickRunnable)
            countdownActive = true
            countdownStartAt = SystemClock.uptimeMillis()
            timerProgress = 1f
            handler.post(tickRunnable)
        }

        fun stopCountdown() {
            countdownActive = false
            handler.removeCallbacks(tickRunnable)
            timerProgress = 1f
        }

        fun clearDismissHover() {
            isHoveringDismiss = false
        }

        private fun dismissCenterX(): Float = when (spawnSide) {
            EdgeSide.LEFT -> 56f * density
            EdgeSide.RIGHT -> (screenW - 56f * density).coerceAtLeast(56f * density)
            EdgeSide.BOTTOM -> screenW * 0.5f
        }

        private fun dismissCenterY(): Float = (screenH - 72f * density).coerceAtLeast(80f * density)

        private fun dismissVisualRadius(): Float = 26f * density

        private fun dismissHitRadius(): Float = 42f * density

        private fun isInsideDismissTarget(rawX: Float, rawY: Float): Boolean {
            return hypot(rawX - dismissCenterX(), rawY - dismissCenterY()) <= dismissHitRadius()
        }

        fun updateThumb(rawX: Float, rawY: Float) {
            val dx = (rawX - lastThumbX) * effectiveGain
            val dy = (rawY - lastThumbY) * effectiveGain
            lastThumbX = rawX
            lastThumbY = rawY
            isHoveringDismiss = isInsideDismissTarget(rawX, rawY)

            cursorX = (cursorX + dx).coerceIn(2f, (screenW - 2f).coerceAtLeast(2f))
            cursorY = (cursorY + dy).coerceIn(2f, (screenH - 2f).coerceAtLeast(2f))
            if (countdownActive && mode == CursorMode.RELEASE_TAP) {
                countdownStartAt = SystemClock.uptimeMillis()
            }
            invalidate()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (isInsideDismissTarget(event.rawX, event.rawY)) {
                        padDismissed = true
                        isHoveringDismiss = false
                        onDismissRequested()
                        return true
                    }
                    val padHitRadius = 34f * density
                    if (hypot(event.rawX - lastThumbX, event.rawY - lastThumbY) > padHitRadius) {
                        padDismissed = true
                        isHoveringDismiss = false
                        onDismissRequested()
                        return true
                    }
                    padDismissed = false
                    isHoveringDismiss = false
                    stopCountdown()
                    padDownX = event.rawX
                    padDownY = event.rawY
                    lastThumbX = padDownX
                    lastThumbY = padDownY
                    padDownTime = SystemClock.uptimeMillis()
                    padMoved = false
                    padMaxPointers = 1
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (padDismissed) return true
                    padMaxPointers = max(padMaxPointers, event.pointerCount)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (padDismissed) return true
                    val rx = event.rawX
                    val ry = event.rawY
                    if (!padMoved && hypot(rx - padDownX, ry - padDownY) > 2f * density) {
                        padMoved = true
                    }
                    if (padMoved) {
                        updateThumb(rx, ry)
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (padDismissed) {
                        padDismissed = false
                        isHoveringDismiss = false
                        return true
                    }
                    if (isHoveringDismiss) {
                        isHoveringDismiss = false
                        onDismissRequested()
                        return true
                    }
                    val elapsed = SystemClock.uptimeMillis() - padDownTime
                    val isLong = padMaxPointers >= 2
                    if (!padMoved && elapsed < 300L) {
                        onTriggerTap(cursorX, cursorY, isLong)
                    } else if (padMoved && mode == CursorMode.RELEASE_TAP) {
                        onTriggerTap(cursorX, cursorY, isLong)
                    } else {
                        startPadCountdown()
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    isHoveringDismiss = false
                    if (padDismissed) {
                        padDismissed = false
                        return true
                    }
                    startPadCountdown()
                    return true
                }
            }
            return false
        }

        override fun onDraw(canvas: Canvas) {
            val padRadius = 28f * density
            canvas.drawCircle(lastThumbX, lastThumbY, padRadius, padPaint)
            canvas.drawCircle(lastThumbX, lastThumbY, padRadius, padRingPaint)

            if (countdownActive) {
                val r = padRadius + 4f * density
                timerRect.set(lastThumbX - r, lastThumbY - r, lastThumbX + r, lastThumbY + r)
                canvas.drawArc(timerRect, -90f, 360f * timerProgress, false, timerArcPaint)
            }

            val dcx = dismissCenterX()
            val dcy = dismissCenterY()
            val dr = if (isHoveringDismiss) dismissVisualRadius() * 1.18f else dismissVisualRadius()
            canvas.drawCircle(dcx, dcy, dr, if (isHoveringDismiss) dismissActiveFillPaint else dismissFillPaint)
            canvas.drawCircle(dcx, dcy, dr, if (isHoveringDismiss) dismissActiveRingPaint else dismissRingPaint)
            val crossHalf = dr * 0.36f
            canvas.drawLine(dcx - crossHalf, dcy - crossHalf, dcx + crossHalf, dcy + crossHalf, dismissCrossPaint)
            canvas.drawLine(dcx + crossHalf, dcy - crossHalf, dcx - crossHalf, dcy + crossHalf, dismissCrossPaint)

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
