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
import kotlin.math.sin

class PieMenuOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onActionSelected: (GestureAction) -> Unit
) {
    private var pieView: PieView? = null
    private var isShowing = false

    private val layoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
    }

    fun show(
        slices: List<PieSliceItem>,
        anchorX: Float,
        anchorY: Float,
        screenWidth: Int,
        screenHeight: Int
    ) {
        if (slices.isEmpty()) return

        val view = pieView ?: PieView(context) { action ->
            dismiss()
            if (action != null) {
                onActionSelected(action)
            }
        }.also { pieView = it }

        view.bind(slices, anchorX, anchorY, screenWidth, screenHeight)

        if (!isShowing) {
            try {
                windowManager.addView(view, layoutParams)
                isShowing = true
            } catch (_: Exception) {
            }
        }
    }

    fun dismiss() {
        val view = pieView
        if (isShowing && view != null) {
            try {
                windowManager.removeViewImmediate(view)
            } catch (_: Exception) {
            }
        }
        isShowing = false
    }

    @SuppressLint("ViewConstructor")
    private class PieView(
        context: Context,
        private val onSelect: (GestureAction?) -> Unit
    ) : View(context) {

        private val density = resources.displayMetrics.density
        private val outerRadius = 136f * density
        private val innerRadius = 38f * density
        private val maxDetectRadius = outerRadius * 1.45f

        private var centerX = 0f
        private var centerY = 0f
        private var selectedIndex = -1

        private var slices: List<PieSliceItem> = emptyList()
        private var labels: Array<String> = emptyArray()
        private var labelX: FloatArray = FloatArray(0)
        private var labelY: FloatArray = FloatArray(0)
        private var sweepAngle = 0f

        private val backdropPaint = Paint().apply {
            color = Color.argb(105, 0, 0, 0)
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

        fun bind(
            newSlices: List<PieSliceItem>,
            rawAnchorX: Float,
            rawAnchorY: Float,
            screenWidth: Int,
            screenHeight: Int
        ) {
            slices = newSlices
            selectedIndex = -1
            val margin = outerRadius + 16f * density
            centerX = rawAnchorX.coerceIn(margin, (screenWidth - margin).coerceAtLeast(margin))
            centerY = rawAnchorY.coerceIn(margin, (screenHeight - margin).coerceAtLeast(margin))
            arcRect.set(
                centerX - outerRadius,
                centerY - outerRadius,
                centerX + outerRadius,
                centerY + outerRadius
            )

            val count = newSlices.size
            sweepAngle = 360f / count
            labels = Array(count) { i ->
                val text = newSlices[i].action.summary()
                if (text.length > 12) text.take(11) + "…" else text
            }
            labelX = FloatArray(count)
            labelY = FloatArray(count)
            val labelDist = (innerRadius + outerRadius) * 0.54f
            for (i in 0 until count) {
                val midRad = Math.toRadians((-90f + i * sweepAngle + sweepAngle / 2f).toDouble())
                labelX[i] = centerX + (cos(midRad) * labelDist).toFloat()
                labelY[i] = centerY + (sin(midRad) * labelDist).toFloat() + 4f * density
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backdropPaint)
            val count = slices.size
            if (count == 0) return

            for (i in 0 until count) {
                val startAngle = -90f + i * sweepAngle
                val paint = if (i == selectedIndex) selectedSlicePaint else slicePaint
                canvas.drawArc(arcRect, startAngle, sweepAngle, true, paint)
                canvas.drawArc(arcRect, startAngle, sweepAngle, true, borderPaint)
                canvas.drawText(labels[i], labelX[i], labelY[i], labelPaint)
            }

            canvas.drawCircle(centerX, centerY, innerRadius, centerPaint)
            canvas.drawCircle(centerX, centerY, innerRadius, borderPaint)

            val centerLabel = if (selectedIndex in 0 until count) {
                labels[selectedIndex]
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
                    val nextIndex = if (dist < innerRadius || dist > maxDetectRadius || slices.isEmpty()) {
                        -1
                    } else {
                        val angleDeg = ((atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI) + 90.0 + 360.0) % 360.0
                        (angleDeg / sweepAngle).toInt().coerceIn(0, slices.lastIndex)
                    }
                    if (nextIndex != selectedIndex) {
                        selectedIndex = nextIndex
                        invalidate()
                    }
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
            return false
        }
    }
}
