package com.edgeflow.gestures.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import com.edgeflow.gestures.model.ActionType
import com.edgeflow.gestures.model.EdgeSide
import com.edgeflow.gestures.model.EdgeZoneConfig
import com.edgeflow.gestures.model.GestureType
import com.edgeflow.gestures.model.SliderMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@SuppressLint("ViewConstructor")
class EdgeTriggerView(
    context: Context,
    private var zoneConfig: EdgeZoneConfig,
    private var swipeThresholdPx: Float,
    private var longPressMs: Long,
    private var hideZones: Boolean,
    private val onGestureDetected: (EdgeSide, GestureType, Float, Float) -> Unit,
    private val onEdgeSlideDelta: (EdgeSide, SliderMode, Float) -> Unit,
    private val onPieMove: (Float, Float) -> Unit,
    private val onPieRelease: () -> Unit,
    private val onPieCancel: () -> Unit,
    private val onCursorMove: (Float, Float) -> Unit,
    private val onCursorSecondFinger: () -> Unit,
    private val onCursorRelease: () -> Unit,
    private val onCursorCancel: () -> Unit,
    private val canOpenPie: () -> Boolean = { true },
    private val onPieDoubleTapDisable: () -> Unit = {}
) : View(context) {

    private val handler = Handler(Looper.getMainLooper())
    private val density = resources.displayMetrics.density
    private val touchSlop = 7f * density

    private val indicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val indicatorRect = RectF()

    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var maxDownDy = 0f
    private var maxUpDy = 0f
    private var downTurnOriginInward = 0f
    private var upTurnOriginInward = 0f
    private var bottomTurnOriginX = 0f
    private var lastTapUpTimeMs = 0L

    private var hasLongPress = false
    private var hasSwipeHold = false
    private var hasSwipeUpHold = false
    private var hasSwipeDownHold = false
    private var hasSwipeDownIn = false
    private var hasSwipeUpIn = false
    private var hasDoubleTap = false

    private var isLongPressFired = false
    private var isSwipeHoldFired = false
    private var isSwipeInstantFired = false
    private var isPieTracking = false
    private var isCursorTracking = false
    private var isSlidingEdge = false
    private var activePointerMoved = false
    private var activeSwipeDirection: GestureType? = null
    private var pendingHoldGesture: GestureType? = null

    private val longPressRunnable = Runnable {
        if (!activePointerMoved && !isSlidingEdge && !isSwipeInstantFired && !isPieTracking) {
            isLongPressFired = true
            if (zoneConfig.gestures[GestureType.LONG_PRESS]?.type == ActionType.OPEN_PIE_MENU && canOpenPie()) {
                isPieTracking = true
            }
            onGestureDetected(zoneConfig.side, GestureType.LONG_PRESS, downRawX, downRawY)
        }
    }

    private val swipeHoldRunnable = Runnable {
        val holdTarget = pendingHoldGesture
        if (!isSwipeHoldFired && !isSwipeInstantFired && !isPieTracking && holdTarget != null) {
            isSwipeHoldFired = true
            if (zoneConfig.gestures[holdTarget]?.type == ActionType.OPEN_PIE_MENU && canOpenPie()) {
                isPieTracking = true
            }
            onGestureDetected(zoneConfig.side, holdTarget, lastRawX, lastRawY)
        }
    }

    private var doubleTapConsumed = false
    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (!hasDoubleTap && !activePointerMoved && !isLongPressFired &&
                !isSwipeInstantFired && !isSwipeHoldFired && !isSlidingEdge &&
                !isPieTracking && !isCursorTracking
            ) {
                onGestureDetected(zoneConfig.side, GestureType.TAP, e.rawX, e.rawY)
                return true
            }
            return false
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            handler.removeCallbacks(longPressRunnable)
            handler.removeCallbacks(swipeHoldRunnable)
            handler.removeCallbacks(pendingSingleTapRunnable)
            doubleTapConsumed = true
            if (hasDoubleTap) {
                onGestureDetected(zoneConfig.side, GestureType.DOUBLE_TAP, e.rawX, e.rawY)
            } else {
                onPieDoubleTapDisable()
            }
            return true
        }
    })

    private val pendingSingleTapRunnable = Runnable {
        onGestureDetected(zoneConfig.side, GestureType.TAP, downRawX, downRawY)
    }

    init {
        refreshCachedFlags()
    }

    fun enterCursorMode() {
        isPieTracking = false
        isCursorTracking = true
    }

    fun updateConfig(
        newConfig: EdgeZoneConfig,
        newSwipeThresholdPx: Float,
        newLongPressMs: Long,
        newHideZones: Boolean
    ) {
        zoneConfig = newConfig
        swipeThresholdPx = newSwipeThresholdPx
        longPressMs = newLongPressMs
        hideZones = newHideZones
        refreshCachedFlags()
        invalidate()
    }

    private fun refreshCachedFlags() {
        val g = zoneConfig.gestures
        hasLongPress = (g[GestureType.LONG_PRESS]?.type ?: ActionType.NONE) != ActionType.NONE
        hasSwipeHold = (g[GestureType.SWIPE_HOLD]?.type ?: ActionType.NONE) != ActionType.NONE
        hasSwipeUpHold = (g[GestureType.SWIPE_UP_HOLD]?.type ?: ActionType.NONE) != ActionType.NONE
        hasSwipeDownHold = (g[GestureType.SWIPE_DOWN_HOLD]?.type ?: ActionType.NONE) != ActionType.NONE
        hasSwipeDownIn = (g[GestureType.SWIPE_DOWN_IN]?.type ?: ActionType.NONE) != ActionType.NONE
        hasSwipeUpIn = (g[GestureType.SWIPE_UP_IN]?.type ?: ActionType.NONE) != ActionType.NONE
        hasDoubleTap = (g[GestureType.DOUBLE_TAP]?.type ?: ActionType.NONE) != ActionType.NONE
    }

    override fun onDraw(canvas: Canvas) {
        if (hideZones) return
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
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            doubleTapConsumed = false
        }
        gestureDetector.onTouchEvent(event)
        if (doubleTapConsumed) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                doubleTapConsumed = false
            }
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = downRawX
                lastRawY = downRawY
                maxDownDy = 0f
                maxUpDy = 0f
                downTurnOriginInward = 0f
                upTurnOriginInward = 0f
                bottomTurnOriginX = 0f
                isLongPressFired = false
                isSwipeHoldFired = false
                isSwipeInstantFired = false
                isPieTracking = false
                isCursorTracking = false
                isSlidingEdge = false
                activePointerMoved = false
                activeSwipeDirection = null
                pendingHoldGesture = null

                handler.removeCallbacks(longPressRunnable)
                if (hasLongPress) {
                    handler.postDelayed(longPressRunnable, longPressMs)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val rawX = event.rawX
                val rawY = event.rawY

                if (isCursorTracking) {
                    onCursorMove(rawX, rawY)
                    return true
                }
                if (isPieTracking) {
                    onPieMove(rawX, rawY)
                    return true
                }

                if (isSwipeInstantFired || isSwipeHoldFired || isLongPressFired) {
                    return true
                }

                val dx = rawX - downRawX
                val dy = rawY - downRawY
                val stepDx = rawX - lastRawX
                val stepDy = rawY - lastRawY
                lastRawX = rawX
                lastRawY = rawY

                if (dy > maxDownDy) maxDownDy = dy
                if (-dy > maxUpDy) maxUpDy = -dy

                if (!activePointerMoved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    activePointerMoved = true
                    handler.removeCallbacks(longPressRunnable)
                }

                val inward = inwardDelta(dx, dy)
                val stepInward = inwardDelta(stepDx, stepDy)
                val isBottomEdge = zoneConfig.side == EdgeSide.BOTTOM
                val lVertThresh = maxOf(swipeThresholdPx * 0.65f, 18f * density)
                val lHorizThresh = maxOf(swipeThresholdPx * 0.75f, 22f * density)

                // Track the horizontal position at the end of the vertical segment so natural thumb arc
                // during a straight down/up swipe never counts as a horizontal turn.
                if (stepDy > 0f && stepDy >= abs(stepInward)) {
                    downTurnOriginInward = inward
                }
                if (stepDy < 0f && -stepDy >= abs(stepInward)) {
                    upTurnOriginInward = inward
                    if (isBottomEdge) bottomTurnOriginX = dx
                }

                val downTurnHoriz = inward - downTurnOriginInward
                val upTurnHoriz = inward - upTurnOriginInward
                val bottomTurnHoriz = abs(dx - bottomTurnOriginX)

                val downInCompleted = hasSwipeDownIn && !isBottomEdge &&
                    maxDownDy >= lVertThresh && inward >= lHorizThresh * 0.75f && downTurnHoriz >= lHorizThresh
                val upInCompleted = hasSwipeUpIn && maxUpDy >= lVertThresh && if (isBottomEdge) {
                    bottomTurnHoriz >= lHorizThresh
                } else {
                    inward >= lHorizThresh * 0.75f && upTurnHoriz >= lHorizThresh
                }

                // Check L-shaped swipes FIRST before slider mode or SWIPE_IN can hijack vertical motion
                if (downInCompleted) {
                    handler.removeCallbacks(swipeHoldRunnable)
                    isSwipeInstantFired = true
                    isSlidingEdge = false
                    if (zoneConfig.gestures[GestureType.SWIPE_DOWN_IN]?.type == ActionType.OPEN_PIE_MENU && canOpenPie()) {
                        isPieTracking = true
                    }
                    onGestureDetected(zoneConfig.side, GestureType.SWIPE_DOWN_IN, rawX, rawY)
                    return true
                }
                if (upInCompleted) {
                    handler.removeCallbacks(swipeHoldRunnable)
                    isSwipeInstantFired = true
                    isSlidingEdge = false
                    if (zoneConfig.gestures[GestureType.SWIPE_UP_IN]?.type == ActionType.OPEN_PIE_MENU && canOpenPie()) {
                        isPieTracking = true
                    }
                    onGestureDetected(zoneConfig.side, GestureType.SWIPE_UP_IN, rawX, rawY)
                    return true
                }

                // Only enter Edge Slider mode if finger stays right along the edge (not turning inward)
                val sliderMode = zoneConfig.sliderMode
                val maxTurnHoriz = maxOf(downTurnHoriz, upTurnHoriz)
                if (sliderMode != SliderMode.NONE && maxTurnHoriz < lHorizThresh) {
                    val alongEdgeDelta = if (zoneConfig.side == EdgeSide.BOTTOM) dx else -dy
                    val sliderEntryMult = if (hasSwipeDownIn || hasSwipeUpIn) 1.25f else 0.75f
                    if (!isSlidingEdge && abs(alongEdgeDelta) > swipeThresholdPx * sliderEntryMult &&
                        abs(alongEdgeDelta) > abs(inward) * 2.0f
                    ) {
                        isSlidingEdge = true
                    }
                    if (isSlidingEdge) {
                        val stepDelta = if (zoneConfig.side == EdgeSide.BOTTOM) stepDx else -stepDy
                        onEdgeSlideDelta(zoneConfig.side, sliderMode, stepDelta)
                        return true
                    }
                } else if (isSlidingEdge && maxTurnHoriz >= lHorizThresh) {
                    // User turned inward from vertical slide -> cancel slider so L-swipe or inward swipe works
                    isSlidingEdge = false
                }

                val neutralThresh = swipeThresholdPx * 0.55f
                if (activeSwipeDirection != null && abs(dx) < neutralThresh && abs(dy) < neutralThresh) {
                    handler.removeCallbacks(swipeHoldRunnable)
                    pendingHoldGesture = null
                    activeSwipeDirection = null
                    maxDownDy = 0f
                    maxUpDy = 0f
                    downTurnOriginInward = inward
                    upTurnOriginInward = inward
                    bottomTurnOriginX = dx
                }

                val detected = classifySwipe(dx, dy)
                if (detected != null && activeSwipeDirection != detected) {
                    activeSwipeDirection = detected
                    handler.removeCallbacks(swipeHoldRunnable)

                    val isPieAction = zoneConfig.gestures[detected]?.type == ActionType.OPEN_PIE_MENU
                    val waitForLTurn = (detected == GestureType.SWIPE_DOWN && hasSwipeDownIn && !isBottomEdge) ||
                        (detected == GestureType.SWIPE_UP && hasSwipeUpIn)
                    val holdGesture = if (isPieAction || waitForLTurn) null else when (detected) {
                        GestureType.SWIPE_IN -> if (hasSwipeHold) GestureType.SWIPE_HOLD else null
                        GestureType.SWIPE_UP -> if (hasSwipeUpHold) GestureType.SWIPE_UP_HOLD else null
                        GestureType.SWIPE_DOWN -> if (hasSwipeDownHold) GestureType.SWIPE_DOWN_HOLD else null
                        else -> null
                    }

                    if (holdGesture != null) {
                        pendingHoldGesture = holdGesture
                        handler.postDelayed(swipeHoldRunnable, maxOf(longPressMs, 340L))
                    } else if (!waitForLTurn) {
                        isSwipeInstantFired = true
                        if (isPieAction && canOpenPie()) {
                            isPieTracking = true
                        }
                        onGestureDetected(zoneConfig.side, detected, rawX, rawY)
                    }
                }
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (isCursorTracking) {
                    onCursorSecondFinger()
                    return true
                }
            }

            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPressRunnable)
                handler.removeCallbacks(swipeHoldRunnable)

                if (isCursorTracking) {
                    isCursorTracking = false
                    onCursorRelease()
                    return true
                }

                if (isPieTracking) {
                    isPieTracking = false
                    onPieRelease()
                    return true
                }

                if (isLongPressFired || isSwipeHoldFired || isSwipeInstantFired || isSlidingEdge) {
                    return true
                }

                val rawX = event.rawX
                val rawY = event.rawY
                val dx = rawX - downRawX
                val dy = rawY - downRawY
                val inward = inwardDelta(dx, dy)
                val isBottomEdge = zoneConfig.side == EdgeSide.BOTTOM
                val lVertThresh = maxOf(swipeThresholdPx * 0.60f, 18f * density)
                val lHorizThresh = maxOf(swipeThresholdPx * 0.70f, 20f * density)
                val downTurnHoriz = inward - downTurnOriginInward
                val upTurnHoriz = inward - upTurnOriginInward
                val bottomTurnHoriz = abs(dx - bottomTurnOriginX)

                if (hasSwipeDownIn && !isBottomEdge &&
                    maxDownDy >= lVertThresh && inward >= lHorizThresh * 0.75f && downTurnHoriz >= lHorizThresh
                ) {
                    onGestureDetected(zoneConfig.side, GestureType.SWIPE_DOWN_IN, rawX, rawY)
                    return true
                }
                if (hasSwipeUpIn && maxUpDy >= lVertThresh && if (isBottomEdge) {
                        bottomTurnHoriz >= lHorizThresh
                    } else {
                        inward >= lHorizThresh * 0.75f && upTurnHoriz >= lHorizThresh
                    }
                ) {
                    onGestureDetected(zoneConfig.side, GestureType.SWIPE_UP_IN, rawX, rawY)
                    return true
                }

                val swipe = activeSwipeDirection ?: classifySwipe(dx, dy)
                if (swipe != null) {
                    handler.removeCallbacks(pendingSingleTapRunnable)
                    lastTapUpTimeMs = 0L
                    onGestureDetected(zoneConfig.side, swipe, rawX, rawY)
                } else if (!hasDoubleTap) {
                    // Handled by GestureDetector.onSingleTapConfirmed after double-tap timeout
                } else {
                    val now = event.eventTime
                    if (now - lastTapUpTimeMs <= 210L) {
                        handler.removeCallbacks(pendingSingleTapRunnable)
                        lastTapUpTimeMs = 0L
                        onGestureDetected(zoneConfig.side, GestureType.DOUBLE_TAP, rawX, rawY)
                    } else {
                        lastTapUpTimeMs = now
                        handler.postDelayed(pendingSingleTapRunnable, 210L)
                    }
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                handler.removeCallbacks(swipeHoldRunnable)
                if (isCursorTracking) {
                    isCursorTracking = false
                    onCursorCancel()
                    return true
                }
                if (isPieTracking) {
                    isPieTracking = false
                    onPieCancel()
                }
                return true
            }
        }
        return false
    }

    private fun inwardDelta(dx: Float, dy: Float): Float = when (zoneConfig.side) {
        EdgeSide.LEFT -> dx
        EdgeSide.RIGHT -> -dx
        EdgeSide.BOTTOM -> -dy
    }

    private fun classifySwipe(dx: Float, dy: Float): GestureType? {
        val inward = inwardDelta(dx, dy)
        return when {
            inward >= swipeThresholdPx && abs(inward) >= abs(dy) -> GestureType.SWIPE_IN
            -dy >= swipeThresholdPx && abs(dy) > abs(dx) -> GestureType.SWIPE_UP
            dy >= swipeThresholdPx && abs(dy) > abs(dx) -> GestureType.SWIPE_DOWN
            else -> null
        }
    }
}
