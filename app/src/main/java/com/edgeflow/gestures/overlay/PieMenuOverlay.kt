package com.edgeflow.gestures.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.edgeflow.gestures.model.ActionType
import com.edgeflow.gestures.model.EdgeSide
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
    private val onActionSelected: (GestureAction, Float, Float) -> Unit
) {
    private var pieView: DualRingPieView? = null
    private var isAdded = false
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
        side: EdgeSide,
        slices: List<PieSliceItem>,
        pieScale: Float,
        showLabels: Boolean,
        anchorX: Float,
        anchorY: Float,
        screenWidth: Int,
        screenHeight: Int
    ) {
        if (slices.isEmpty()) return

        val view = pieView ?: DualRingPieView(context) { action, rx, ry ->
            dismiss()
            if (action != null) {
                onActionSelected(action, rx, ry)
            }
        }.also { pieView = it }

        view.bind(side, slices, pieScale, showLabels, anchorX, anchorY, screenWidth, screenHeight)
        view.visibility = View.VISIBLE

        if (!isAdded) {
            try {
                windowManager.addView(view, layoutParams)
                isAdded = true
            } catch (_: Exception) {
            }
        }
        isShowing = true
    }

    fun updatePointer(rawX: Float, rawY: Float) {
        if (isShowing) {
            pieView?.updatePointer(rawX, rawY)
        }
    }

    fun releasePointer() {
        if (isShowing) {
            val view = pieView
            val chosen = view?.getSelectedAction()
            val rx = view?.lastPointerX() ?: 0f
            val ry = view?.lastPointerY() ?: 0f
            dismiss()
            if (chosen != null) {
                onActionSelected(chosen, rx, ry)
            }
        }
    }

    fun dismiss() {
        if (isShowing) {
            pieView?.visibility = View.GONE
            isShowing = false
        }
    }

    fun destroy() {
        val view = pieView
        if (isAdded && view != null) {
            runCatching { windowManager.removeViewImmediate(view) }
        }
        isAdded = false
        isShowing = false
        pieView?.recycleCache()
        pieView = null
    }

    @SuppressLint("ViewConstructor")
    private class DualRingPieView(
        context: Context,
        private val onSelect: (GestureAction?, Float, Float) -> Unit
    ) : View(context) {

        private val density = resources.displayMetrics.density
        private var deadRadius = 40f * density
        private var innerRingRadius = 128f * density
        private var outerRingRadius = 216f * density
        private var haloRingRadius = 230f * density
        private var maxDetectRadius = outerRingRadius * 1.05f

        private var activeSide = EdgeSide.RIGHT
        private var centerX = 0f
        private var centerY = 0f
        private var pointerX = 0f
        private var pointerY = 0f
        private var startAngle = 90f
        private var selectedIndex = -1
        private var showLabels = true

        private var slices: List<PieSliceItem> = emptyList()
        private var innerCount = 0
        private var outerCount = 0
        private var innerSweep = 0f
        private var outerSweep = 0f

        private var labels: Array<String> = emptyArray()
        private var fullLabels: Array<String> = emptyArray()
        private var itemX: FloatArray = FloatArray(0)
        private var itemY: FloatArray = FloatArray(0)
        private var actionTypes: Array<ActionType> = emptyArray()
        private var appIcons: Array<Bitmap?> = emptyArray()

        private var cachedBitmap: Bitmap? = null
        private var cacheLeft = 0f
        private var cacheTop = 0f
        private var cacheKey = ""

        private val backdropPaint = Paint().apply {
            color = Color.argb(110, 4, 8, 16)
        }
        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(42, 180, 210, 245)
            style = Paint.Style.FILL
        }
        private val haloBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(75, 220, 235, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1f * density
        }
        private val innerSlicePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(232, 27, 33, 44)
            style = Paint.Style.FILL
        }
        private val outerSlicePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(226, 20, 25, 34)
            style = Paint.Style.FILL
        }
        private val selectedSlicePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(250, 126, 211, 255)
            style = Paint.Style.FILL
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, 210, 225, 245)
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * density
        }
        private val hubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(242, 16, 20, 28)
            style = Paint.Style.FILL
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = 9.5f * resources.displayMetrics.scaledDensity
        }
        private val selectedLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(12, 22, 36)
            textAlign = Paint.Align.CENTER
            textSize = 9.5f * resources.displayMetrics.scaledDensity
            isFakeBoldText = true
        }
        private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(126, 211, 255)
            style = Paint.Style.FILL
        }
        private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(10, 18, 30)
            textAlign = Paint.Align.CENTER
            textSize = 13f * resources.displayMetrics.scaledDensity
            isFakeBoldText = true
        }
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 1.9f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val selectedIconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(12, 22, 36)
            style = Paint.Style.STROKE
            strokeWidth = 2.1f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        private val innerRect = RectF()
        private val outerRect = RectF()
        private val haloRect = RectF()
        private val pillRect = RectF()
        private val iconPath = Path()
        private val iconRect = RectF()

        fun bind(
            side: EdgeSide,
            newSlices: List<PieSliceItem>,
            pieScale: Float,
            newShowLabels: Boolean,
            rawAnchorX: Float,
            rawAnchorY: Float,
            screenWidth: Int,
            screenHeight: Int
        ) {
            activeSide = side
            slices = newSlices
            showLabels = newShowLabels
            selectedIndex = -1
            pointerX = rawAnchorX
            pointerY = rawAnchorY

            val scale = pieScale.coerceIn(0.75f, 1.35f)
            deadRadius = 40f * density * scale
            innerRingRadius = 128f * density * scale
            outerRingRadius = 216f * density * scale
            haloRingRadius = 230f * density * scale
            maxDetectRadius = outerRingRadius * 1.05f

            val margin = haloRingRadius + 10f * density
            when (side) {
                EdgeSide.RIGHT -> {
                    centerX = screenWidth.toFloat()
                    centerY = rawAnchorY.coerceIn(margin, (screenHeight - margin).coerceAtLeast(margin))
                    startAngle = 90f
                }
                EdgeSide.LEFT -> {
                    centerX = 0f
                    centerY = rawAnchorY.coerceIn(margin, (screenHeight - margin).coerceAtLeast(margin))
                    startAngle = -90f
                }
                EdgeSide.BOTTOM -> {
                    centerX = rawAnchorX.coerceIn(margin, (screenWidth - margin).coerceAtLeast(margin))
                    centerY = screenHeight.toFloat()
                    startAngle = 180f
                }
            }

            innerRect.set(
                centerX - innerRingRadius,
                centerY - innerRingRadius,
                centerX + innerRingRadius,
                centerY + innerRingRadius
            )
            outerRect.set(
                centerX - outerRingRadius,
                centerY - outerRingRadius,
                centerX + outerRingRadius,
                centerY + outerRingRadius
            )
            haloRect.set(
                centerX - haloRingRadius,
                centerY - haloRingRadius,
                centerX + haloRingRadius,
                centerY + haloRingRadius
            )

            val total = newSlices.size
            innerCount = if (total <= 4) total else (total * 0.42f).roundToInt().coerceIn(3, 7)
            outerCount = (total - innerCount).coerceAtLeast(0)

            innerSweep = if (innerCount > 0) 180f / innerCount else 0f
            outerSweep = if (outerCount > 0) 180f / outerCount else 0f

            fullLabels = Array(total) { i -> newSlices[i].displayLabel() }
            labels = Array(total) { i ->
                val raw = fullLabels[i]
                if (raw.length > 9) raw.take(8) + "…" else raw
            }
            actionTypes = Array(total) { i -> newSlices[i].action.type }
            val iconSizePx = (20f * density).roundToInt().coerceAtLeast(24)
            appIcons = Array(total) { i ->
                val pkg = newSlices[i].action.packageName
                if (!pkg.isNullOrBlank()) loadAppIconBitmap(pkg, iconSizePx) else null
            }
            itemX = FloatArray(total)
            itemY = FloatArray(total)

            val innerDist = (deadRadius + innerRingRadius) * 0.56f
            for (i in 0 until innerCount) {
                val midRad = Math.toRadians((startAngle + i * innerSweep + innerSweep / 2f).toDouble())
                itemX[i] = centerX + (cos(midRad) * innerDist).toFloat()
                itemY[i] = centerY + (sin(midRad) * innerDist).toFloat()
            }

            val outerDist = (innerRingRadius + outerRingRadius) * 0.52f
            for (j in 0 until outerCount) {
                val idx = innerCount + j
                val midRad = Math.toRadians((startAngle + j * outerSweep + outerSweep / 2f).toDouble())
                itemX[idx] = centerX + (cos(midRad) * outerDist).toFloat()
                itemY[idx] = centerY + (sin(midRad) * outerDist).toFloat()
            }

            val newKey = "${side.name}|$scale|$showLabels|${labels.joinToString(",")}|${actionTypes.joinToString(",")}"
            cacheLeft = centerX - haloRingRadius - 4f
            cacheTop = centerY - haloRingRadius - 4f
            if (newKey != cacheKey || cachedBitmap == null) {
                cacheKey = newKey
                rebuildBitmapCache()
            }
            invalidate()
        }

        private fun rebuildBitmapCache() {
            val size = ((haloRingRadius * 2f) + 8f).roundToInt().coerceAtLeast(64)
            val bmp = cachedBitmap?.let {
                if (it.width == size && it.height == size) it else {
                    it.recycle()
                    Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                }
            } ?: Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)

            bmp.eraseColor(Color.TRANSPARENT)
            val c = Canvas(bmp)
            c.translate(-cacheLeft, -cacheTop)

            c.drawArc(haloRect, startAngle, 180f, true, haloPaint)
            c.drawArc(haloRect, startAngle, 180f, true, haloBorderPaint)

            for (j in 0 until outerCount) {
                val idx = innerCount + j
                val angle = startAngle + j * outerSweep
                c.drawArc(outerRect, angle, outerSweep, true, outerSlicePaint)
                c.drawArc(outerRect, angle, outerSweep, true, borderPaint)
                drawSliceContent(c, idx, false)
            }

            for (i in 0 until innerCount) {
                val angle = startAngle + i * innerSweep
                c.drawArc(innerRect, angle, innerSweep, true, innerSlicePaint)
                c.drawArc(innerRect, angle, innerSweep, true, borderPaint)
                drawSliceContent(c, i, false)
            }

            c.drawCircle(centerX, centerY, deadRadius, hubPaint)
            c.drawCircle(centerX, centerY, deadRadius, borderPaint)
            cachedBitmap = bmp
        }

        fun recycleCache() {
            cachedBitmap?.recycle()
            cachedBitmap = null
        }

        fun lastPointerX(): Float = pointerX
        fun lastPointerY(): Float = pointerY

        fun updatePointer(rawX: Float, rawY: Float) {
            pointerX = rawX
            pointerY = rawY
            val dx = rawX - centerX
            val dy = rawY - centerY
            val dist = hypot(dx, dy)

            val rawDeg = atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI
            val rel = ((rawDeg - startAngle) + 720.0) % 360.0

            val nextIndex = if (dist < deadRadius || dist > maxDetectRadius || rel > 180.0 || slices.isEmpty()) {
                -1
            } else {
                if (dist <= innerRingRadius || outerCount == 0) {
                    (rel / innerSweep).toInt().coerceIn(0, innerCount - 1)
                } else {
                    val outerIdx = (rel / outerSweep).toInt().coerceIn(0, outerCount - 1)
                    innerCount + outerIdx
                }
            }

            if (nextIndex != selectedIndex) {
                selectedIndex = nextIndex
                invalidate()
            }
        }

        fun getSelectedAction(): GestureAction? {
            return if (selectedIndex in slices.indices) slices[selectedIndex].action else null
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backdropPaint)
            val bmp = cachedBitmap
            if (bmp != null) {
                canvas.drawBitmap(bmp, cacheLeft, cacheTop, null)
            }

            val sel = selectedIndex
            if (sel in 0 until slices.size) {
                if (sel < innerCount) {
                    val angle = startAngle + sel * innerSweep
                    canvas.drawArc(innerRect, angle, innerSweep, true, selectedSlicePaint)
                    canvas.drawArc(innerRect, angle, innerSweep, true, borderPaint)
                    drawSliceContent(canvas, sel, true)
                    canvas.drawCircle(centerX, centerY, deadRadius, hubPaint)
                    canvas.drawCircle(centerX, centerY, deadRadius, borderPaint)
                } else {
                    val j = sel - innerCount
                    val angle = startAngle + j * outerSweep
                    canvas.drawArc(outerRect, angle, outerSweep, true, selectedSlicePaint)
                    canvas.drawArc(outerRect, angle, outerSweep, true, borderPaint)
                    drawSliceContent(canvas, sel, true)
                    for (i in 0 until innerCount) {
                        val iAngle = startAngle + i * innerSweep
                        canvas.drawArc(innerRect, iAngle, innerSweep, true, innerSlicePaint)
                        canvas.drawArc(innerRect, iAngle, innerSweep, true, borderPaint)
                        drawSliceContent(canvas, i, false)
                    }
                    canvas.drawCircle(centerX, centerY, deadRadius, hubPaint)
                    canvas.drawCircle(centerX, centerY, deadRadius, borderPaint)
                }

                // Dynamic active label pill hovering ~56dp above finger (Mockup #2)
                val activeText = fullLabels[sel]
                val textW = pillTextPaint.measureText(activeText)
                val pillW = textW + 30f * density
                val pillH = 34f * density
                val sidePad = 12f * density
                val px = pointerX.coerceIn(
                    pillW / 2f + sidePad,
                    (width - pillW / 2f - sidePad).coerceAtLeast(pillW / 2f + sidePad)
                )
                val py = (pointerY - 115f * density).coerceAtLeast(pillH / 2f + 32f * density)
                pillRect.set(px - pillW / 2f, py - pillH / 2f, px + pillW / 2f, py + pillH / 2f)
                canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillBgPaint)
                canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, borderPaint)
                canvas.drawText(activeText, px, py + 4.5f * density, pillTextPaint)
            }
        }

        private fun drawSliceContent(canvas: Canvas, idx: Int, isSelected: Boolean) {
            val cx = itemX[idx]
            val cy = itemY[idx]
            val iPaint = if (isSelected) selectedIconPaint else iconPaint
            val tPaint = if (isSelected) selectedLabelPaint else labelPaint
            val compactMode = slices.size > 10 || !showLabels

            val appBmp = appIcons.getOrNull(idx)
            val iconY = if (!compactMode) cy - 7f * density else cy
            if (appBmp != null) {
                canvas.drawBitmap(appBmp, cx - appBmp.width / 2f, iconY - appBmp.height / 2f, null)
            } else {
                drawActionIcon(canvas, actionTypes[idx], cx, iconY, iPaint)
            }
            if (!compactMode) {
                canvas.drawText(labels[idx], cx, cy + 12f * density, tPaint)
            }
        }

        private fun drawActionIcon(
            canvas: Canvas,
            type: ActionType,
            cx: Float,
            cy: Float,
            paint: Paint
        ) {
            val r = 7.5f * density
            iconPath.reset()
            when (type) {
                ActionType.BACK -> {
                    iconPath.moveTo(cx + r * 0.7f, cy)
                    iconPath.lineTo(cx - r * 0.7f, cy)
                    iconPath.moveTo(cx - r * 0.15f, cy - r * 0.55f)
                    iconPath.lineTo(cx - r * 0.7f, cy)
                    iconPath.lineTo(cx - r * 0.15f, cy + r * 0.55f)
                    canvas.drawPath(iconPath, paint)
                }
                ActionType.HOME -> {
                    canvas.drawCircle(cx, cy, r * 0.72f, paint)
                }
                ActionType.RECENTS -> {
                    iconRect.set(cx - r * 0.65f, cy - r * 0.65f, cx + r * 0.65f, cy + r * 0.65f)
                    canvas.drawRoundRect(iconRect, 2f * density, 2f * density, paint)
                }
                ActionType.NOTIFICATIONS -> {
                    iconPath.moveTo(cx - r * 0.6f, cy + r * 0.35f)
                    iconPath.lineTo(cx + r * 0.6f, cy + r * 0.35f)
                    iconPath.moveTo(cx - r * 0.45f, cy + r * 0.35f)
                    iconPath.lineTo(cx - r * 0.35f, cy - r * 0.25f)
                    iconPath.quadTo(cx, cy - r * 0.85f, cx + r * 0.35f, cy - r * 0.25f)
                    iconPath.lineTo(cx + r * 0.45f, cy + r * 0.35f)
                    canvas.drawPath(iconPath, paint)
                }
                ActionType.QUICK_SETTINGS -> {
                    for (row in -1..1) {
                        val y = cy + row * r * 0.48f
                        canvas.drawLine(cx - r * 0.75f, y, cx + r * 0.75f, y, paint)
                    }
                }
                ActionType.TOGGLE_FLASHLIGHT -> {
                    iconRect.set(cx - r * 0.32f, cy - r * 0.75f, cx + r * 0.32f, cy - r * 0.25f)
                    canvas.drawRect(iconRect, paint)
                    iconPath.moveTo(cx - r * 0.2f, cy - r * 0.25f)
                    iconPath.lineTo(cx - r * 0.2f, cy + r * 0.75f)
                    iconPath.lineTo(cx + r * 0.2f, cy + r * 0.75f)
                    iconPath.lineTo(cx + r * 0.2f, cy - r * 0.25f)
                    canvas.drawPath(iconPath, paint)
                }
                ActionType.LOCK_SCREEN -> {
                    iconRect.set(cx - r * 0.55f, cy - r * 0.1f, cx + r * 0.55f, cy + r * 0.7f)
                    canvas.drawRoundRect(iconRect, 2f * density, 2f * density, paint)
                    iconRect.set(cx - r * 0.35f, cy - r * 0.65f, cx + r * 0.35f, cy + r * 0.1f)
                    canvas.drawArc(iconRect, 180f, 180f, false, paint)
                }
                ActionType.PREVIOUS_APP -> {
                    iconPath.moveTo(cx - r * 0.6f, cy - r * 0.3f)
                    iconPath.lineTo(cx + r * 0.6f, cy - r * 0.3f)
                    iconPath.lineTo(cx + r * 0.25f, cy - r * 0.65f)
                    iconPath.moveTo(cx + r * 0.6f, cy + r * 0.3f)
                    iconPath.lineTo(cx - r * 0.6f, cy + r * 0.3f)
                    iconPath.lineTo(cx - r * 0.25f, cy + r * 0.65f)
                    canvas.drawPath(iconPath, paint)
                }
                ActionType.KILL_FOREGROUND_APP -> {
                    iconPath.moveTo(cx - r * 0.55f, cy - r * 0.55f)
                    iconPath.lineTo(cx + r * 0.55f, cy + r * 0.55f)
                    iconPath.moveTo(cx + r * 0.55f, cy - r * 0.55f)
                    iconPath.lineTo(cx - r * 0.55f, cy + r * 0.55f)
                    canvas.drawPath(iconPath, paint)
                }
                ActionType.SET_MEDIA_VOLUME -> {
                    iconPath.moveTo(cx - r * 0.65f, cy - r * 0.25f)
                    iconPath.lineTo(cx - r * 0.25f, cy - r * 0.25f)
                    iconPath.lineTo(cx + r * 0.25f, cy - r * 0.65f)
                    iconPath.lineTo(cx + r * 0.25f, cy + r * 0.65f)
                    iconPath.lineTo(cx - r * 0.25f, cy + r * 0.25f)
                    iconPath.lineTo(cx - r * 0.65f, cy + r * 0.25f)
                    iconPath.close()
                    canvas.drawPath(iconPath, paint)
                    iconRect.set(cx + r * 0.1f, cy - r * 0.45f, cx + r * 0.75f, cy + r * 0.45f)
                    canvas.drawArc(iconRect, -55f, 110f, false, paint)
                }
                ActionType.POWER_DIALOG -> {
                    iconRect.set(cx - r * 0.6f, cy - r * 0.6f, cx + r * 0.6f, cy + r * 0.6f)
                    canvas.drawArc(iconRect, -55f, 290f, false, paint)
                    canvas.drawLine(cx, cy - r * 0.78f, cx, cy - r * 0.05f, paint)
                }
                ActionType.SPLIT_SCREEN -> {
                    iconRect.set(cx - r * 0.65f, cy - r * 0.65f, cx + r * 0.65f, cy + r * 0.65f)
                    canvas.drawRoundRect(iconRect, 2f * density, 2f * density, paint)
                    canvas.drawLine(cx - r * 0.65f, cy, cx + r * 0.65f, cy, paint)
                }
                ActionType.APP_SEARCH -> {
                    canvas.drawCircle(cx - r * 0.15f, cy - r * 0.15f, r * 0.48f, paint)
                    canvas.drawLine(cx + r * 0.2f, cy + r * 0.2f, cx + r * 0.65f, cy + r * 0.65f, paint)
                }
                ActionType.OPEN_EDGEFLOW -> {
                    canvas.drawCircle(cx, cy, r * 0.35f, paint)
                    canvas.drawCircle(cx, cy, r * 0.72f, paint)
                }
                ActionType.OPEN_PIE_MENU -> {
                    canvas.drawCircle(cx, cy, r * 0.72f, paint)
                    canvas.drawCircle(cx, cy, r * 0.24f, paint)
                }
                else -> {
                    canvas.drawCircle(cx, cy, r * 0.55f, paint)
                    canvas.drawPoint(cx, cy, paint)
                }
            }
        }

        private fun loadAppIconBitmap(pkg: String, sizePx: Int): Bitmap? {
            return runCatching {
                val drawable: Drawable = context.packageManager.getApplicationIcon(pkg)
                val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                drawable.setBounds(0, 0, sizePx, sizePx)
                drawable.draw(c)
                bmp
            }.getOrNull()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val dist = hypot(event.x - centerX, event.y - centerY)
                    if (dist < deadRadius || dist > outerRingRadius * 1.15f) {
                        onSelect(null, pointerX, pointerY)
                        return true
                    }
                    updatePointer(event.x, event.y)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    updatePointer(event.x, event.y)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    onSelect(getSelectedAction(), pointerX, pointerY)
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    onSelect(null, pointerX, pointerY)
                    return true
                }
            }
            return false
        }
    }
}
