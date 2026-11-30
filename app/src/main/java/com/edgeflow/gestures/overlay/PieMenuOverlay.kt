package com.edgeflow.gestures.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.edgeflow.gestures.model.GestureAction
import com.edgeflow.gestures.model.PieSliceItem
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

class PieMenuOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onActionSelected: (GestureAction) -> Unit
) {
    private var pieView: PieView? = null
    private var isShowing = false

    fun show(
        slices: List<PieSliceItem>,
        anchorX: Float,
        anchorY: Float,
        screenWidth: Int,
        screenHeight: Int
    ) {
        if (slices.isEmpty()) return
        dismiss()

        val view = PieView(
            context = context,
            slices = slices,
            rawAnchorX = anchorX,
            rawAnchorY = anchorY,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            onSelect = { action ->
                dismiss()
                if (action != null) {
                    onActionSelected(action)
                }
            }
        )
        pieView = view

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        try {
            windowManager.addView(view, params)
            isShowing = true
        } catch (_: Exception) {
            pieView = null
        }
    }

    fun dismiss() {
        val view = pieView
        if (isShowing && view != null) {
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        pieView = null
        isShowing = false
    }

    @SuppressLint("ViewConstructor")
    private class PieView(
        context: Context,
        private val slices: List<PieSliceItem>,
        rawAnchorX: Float,
        rawAnchorY: Float,
        screenWidth: Int,
        screenHeight: Int,
        private val onSelect: (GestureAction?) -> Unit
    ) : View(context) {

        private val density = resources.displayMetrics.density
        private val outerRadius = 138f * density
        private val innerRadius = 40f * density
        private val centerX: Float
        private val centerY: Float

        private var selectedIndex: Int = -1

        private val backdropPaint = Paint().apply {
            color = Color.argb(110, 0, 0, 0)
        }
        private val slicePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 34, 38, 46)
            style = Paint.Style.FILL
        }
        private val selectedSlicePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(245, 76, 166, 255)
            style = Paint.Style.FILL
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
        }
        private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(240, 22, 24, 30)
            style = Paint.Style.FILL
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = 11.5f * resources.displayMetrics.scaledDensity
        }
        private val centerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 255, 255, 255)
            textAlign = Paint.Align.CENTER
            textSize = 12f * resources.displayMetrics.scaledDensity
        }

        private val arcRect = RectF()

        init {
            val margin = outerRadius + 16f * density
            centerX = rawAnchorX.coerceIn(margin, (screenWidth - margin).coerceAtLeast(margin))
            centerY = rawAnchorY.coerceIn(margin, (screenHeight - margin).coerceAtLeast(margin))
            arcRect.set(
                centerX - outerRadius,
                centerY - outerRadius,
                centerX + outerRadius,
                centerY + outerRadius
            )
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backdropPaint)

            val sweep = 360f / slices.size
            for (i in slices.indices) {
                val startAngle = -90f + i * sweep
                val paint = if (i == selectedIndex) selectedSlicePaint else slicePaint
                canvas.drawArc(arcRect, startAngle, sweep, true, paint)
                canvas.drawArc(arcRect, startAngle, sweep, true, borderPaint)

                val midRad = Math.toRadians((startAngle + sweep / 2f).toDouble())
                val labelDist = (innerRadius + outerRadius) * 0.54f
                val lx = centerX + (cos(midRad) * labelDist).toFloat()
                val ly = centerY + (sin(midRad) * labelDist).toFloat() + 4f * density

                val text = slices[i].action.summary().let {
                    if (it.length > 12) it.take(11) + "…" else it
                }
                canvas.drawText(text, lx, ly, labelPaint)
            }

            canvas.drawCircle(centerX, centerY, innerRadius, centerPaint)
            canvas.drawCircle(centerX, centerY, innerRadius, borderPaint)

            val centerLabel = if (selectedIndex in slices.indices) {
                slices[selectedIndex].action.summary().take(10)
            } else {
                "Close"
            }
            canvas.drawText(centerLabel, centerX, centerY + 4f * density, centerTextPaint)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val dx = event.x - centerX
            val dy = event.y - centerY
            val dist = hypot(dx, dy)

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    selectedIndex = if (dist < innerRadius || dist > outerRadius * 1.45f) {
                        -1
                    } else {
                        val angleDeg = ((atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI) + 90.0 + 360.0) % 360.0
                        val sweep = 360.0 / slices.size
                        (angleDeg / sweep).toInt().coerceIn(0, slices.lastIndex)
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val chosen = if (selectedIndex in slices.indices) slices[selectedIndex].action else null
                    onSelect(chosen)
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    onSelect(null)
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
