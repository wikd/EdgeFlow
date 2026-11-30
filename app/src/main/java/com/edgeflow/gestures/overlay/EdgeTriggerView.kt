package com.edgeflow.gestures.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import com.edgeflow.gestures.model.EdgeSide
import com.edgeflow.gestures.model.EdgeZoneConfig
import com.edgeflow.gestures.model.GestureType
import com.edgeflow.gestures.model.SliderMode
import kotlin.math.abs
import kotlin.math.roundToInt

@SuppressLint("ViewConstructor")
class EdgeTriggerView(
    context: Context,
    private var zoneConfig: EdgeZoneConfig,
    private var swipeThresholdPx: Float,
    private var longPressMs: Long,
    private val onGestureDetected: (EdgeSide, GestureType, Float, Float) -> Unit,
    private val onEdgeSlideDelta: (EdgeSide, SliderMode, Float) -> Unit
) : View(context) {

    private val handler = Handler(Looper.getMainLooper())
    private val density = resources.displayMetrics.density

    private val indicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val indicatorRect = RectF()

    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var downTimeMs = 0L
    private var lastTapUpTimeMs = 0L

    private var isLongPressFired = false
    private var isSwipeHoldFired = false
    private var isSlidingEdge = false
    private var activePointerMoved = false
    private var activeSwipeDirection: GestureType? = null

    private val longPressRunnable = Runnable {
        if (!activePointerMoved && !isSlidingEdge) {
            isLongPressFired = true
            onGestureDetected(zoneConfig.side, GestureType.LONG_PRESS, downRawX, downRawY)
        }
    }

    private val swipeHoldRunnable = Runnable {
        if (!isSwipeHoldFired && activeSwipeDirection == GestureType.SWIPE_IN) {
            isSwipeHoldFired = true
            onGestureDetected(zoneConfig.side, GestureType.SWIPE_HOLD, lastRawX, lastRawY)
        }
    }

    private val pendingSingleTapRunnable = Runnable {
        onGestureDetected(zoneConfig.side, GestureType.TAP, downRawX, downRawY)
    }

    fun updateConfig(
        newConfig: EdgeZoneConfig,
        newSwipeThresholdPx: Float,
        newLongPressMs: Long
    ) {
        zoneConfig = newConfig
        swipeThresholdPx = newSwipeThresholdPx
        longPressMs = newLongPressMs
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val alpha = (zoneConfig.indicatorOpacity.coerceIn(0f, 1f) * 255).roundToInt()
        if (alpha <= 0) return

        indicatorPaint.color = Color.argb(alpha, 120, 185, 255)
        val pad = 2f * density
        val radius = 8f * density
        when (zoneConfig.side) {
            EdgeSide.LEFT -> indicatorRect.set(0f, pad, width * 0.45f, height - pad)
            EdgeSide.RIGHT -> indicatorRect.set(width * 0.55f, pad, width.toFloat(), height - pad)
            EdgeSide.BOTTOM -> indicatorRect.set(pad, height * 0.55f, width - pad, height.toFloat())
        }
        canvas.drawRoundRect(indicatorRect, radius, radius, indicatorPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = downRawX
                lastRawY = downRawY
                downTimeMs = System.currentTimeMillis()
                isLongPressFired = false
                isSwipeHoldFired = false
                isSlidingEdge = false
                activePointerMoved = false
                activeSwipeDirection = null

                handler.removeCallbacks(longPressRunnable)
                handler.postDelayed(longPressRunnable, longPressMs)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                val stepDx = event.rawX - lastRawX
                val stepDy = event.rawY - lastRawY
                lastRawX = event.rawX
                lastRawY = event.rawY

                val touchSlop = 10f * density
                if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                    activePointerMoved = true
                    handler.removeCallbacks(longPressRunnable)
                }

                // Continuous edge-slider handling when enabled on this edge
                if (zoneConfig.sliderMode != SliderMode.NONE && !isSwipeHoldFired) {
                    val alongEdgeDelta = if (zoneConfig.side == EdgeSide.BOTTOM) dx else -dy
                    val inwardDelta = when (zoneConfig.side) {
                        EdgeSide.LEFT -> dx
                        EdgeSide.RIGHT -> -dx
                        EdgeSide.BOTTOM -> -dy
                    }
                    if (!isSlidingEdge && abs(alongEdgeDelta) > swipeThresholdPx * 0.65f &&
                        abs(alongEdgeDelta) > abs(inwardDelta) * 1.4f
                    ) {
                        isSlidingEdge = true
                    }
                    if (isSlidingEdge) {
                        val stepDelta = if (zoneConfig.side == EdgeSide.BOTTOM) stepDx else -stepDy
                        onEdgeSlideDelta(zoneConfig.side, zoneConfig.sliderMode, stepDelta)
                        return true
                    }
                }

                if (!isSlidingEdge && !isLongPressFired) {
                    val detected = classifySwipe(dx, dy)
                    if (detected != null && activeSwipeDirection != detected) {
                        activeSwipeDirection = detected
                        handler.removeCallbacks(swipeHoldRunnable)
                        if (detected == GestureType.SWIPE_IN) {
                            handler.postDelayed(swipeHoldRunnable, 380L)
                        }
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPressRunnable)
                handler.removeCallbacks(swipeHoldRunnable)

                if (isLongPressFired || isSwipeHoldFired || isSlidingEdge) {
                    return true
                }

                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                val swipe = classifySwipe(dx, dy)
                if (swipe != null) {
                    handler.removeCallbacks(pendingSingleTapRunnable)
                    lastTapUpTimeMs = 0L
                    onGestureDetected(zoneConfig.side, swipe, event.rawX, event.rawY)
                } else {
                    val now = System.currentTimeMillis()
                    if (now - lastTapUpTimeMs <= 260L) {
                        handler.removeCallbacks(pendingSingleTapRunnable)
                        lastTapUpTimeMs = 0L
                        onGestureDetected(zoneConfig.side, GestureType.DOUBLE_TAP, event.rawX, event.rawY)
                    } else {
                        lastTapUpTimeMs = now
                        handler.postDelayed(pendingSingleTapRunnable, 260L)
                    }
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                handler.removeCallbacks(swipeHoldRunnable)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun classifySwipe(dx: Float, dy: Float): GestureType? {
        val inward = when (zoneConfig.side) {
            EdgeSide.LEFT -> dx
            EdgeSide.RIGHT -> -dx
            EdgeSide.BOTTOM -> -dy
        }
        return when (zoneConfig.side) {
            EdgeSide.LEFT, EdgeSide.RIGHT -> {
                when {
                    inward >= swipeThresholdPx && abs(inward) >= abs(dy) -> GestureType.SWIPE_IN
                    -dy >= swipeThresholdPx && abs(dy) > abs(dx) -> GestureType.SWIPE_UP
                    dy >= swipeThresholdPx && abs(dy) > abs(dx) -> GestureType.SWIPE_DOWN
                    else -> null
                }
            }
            EdgeSide.BOTTOM -> {
                when {
                    inward >= swipeThresholdPx && abs(inward) >= abs(dx) -> GestureType.SWIPE_IN
                    -dy >= swipeThresholdPx && abs(dy) > abs(dx) -> GestureType.SWIPE_UP
                    dy >= swipeThresholdPx && abs(dy) > abs(dx) -> GestureType.SWIPE_DOWN
                    else -> null
                }
            }
        }
    }
}
