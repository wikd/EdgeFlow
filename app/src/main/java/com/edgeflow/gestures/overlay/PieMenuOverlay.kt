package com.edgeflow.gestures.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.edgeflow.gestures.model.ActionType
import com.edgeflow.gestures.model.EdgeSide
import com.edgeflow.gestures.model.GestureAction
import com.edgeflow.gestures.model.PieSliceItem
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

class PieMenuOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onActionSelected: (GestureAction, Int, Float, Float) -> Unit,
    private val onPointerActivated: (Float, Float) -> Unit
) {
    private var pieView: FloatingArcIconView? = null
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
        innerArcCount: Int,
        pieScale: Float,
        iconSizeScale: Float,
        arcSpread: Float,
        ringGapScale: Float,
        touchPaddingDp: Int,
        folderOpenDelayMs: Int,
        showLabels: Boolean,
        use8BitIcons: Boolean = true,
        pixelateAppIcons: Boolean = true,
        anchorX: Float,
        anchorY: Float,
        screenWidth: Int,
        screenHeight: Int
    ) {
        if (slices.isEmpty()) return

        val view = pieView ?: FloatingArcIconView(
            context = context,
            onSelect = { action, idx, rx, ry ->
                dismiss()
                if (action != null) {
                    onActionSelected(action, idx, rx, ry)
                }
            },
            onPointerActivate = { rx, ry ->
                dismiss()
                onPointerActivated(rx, ry)
            }
        ).also { pieView = it }

        view.bind(
            side, slices, innerArcCount, pieScale, iconSizeScale, arcSpread, ringGapScale, touchPaddingDp, folderOpenDelayMs,
            showLabels, use8BitIcons, pixelateAppIcons, anchorX, anchorY, screenWidth, screenHeight
        )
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
            val idx = view?.getSelectedIndex() ?: -1
            val rx = view?.lastPointerX() ?: 0f
            val ry = view?.lastPointerY() ?: 0f
            dismiss()
            if (chosen != null) {
                onActionSelected(chosen, idx, rx, ry)
            }
        }
    }

    fun dismiss() {
        if (isShowing) {
            pieView?.cancelTimers()
            pieView?.visibility = View.GONE
            isShowing = false
        }
    }

    fun trimMemory() {
        if (!isShowing) {
            pieView?.recycleCache()
        }
    }

    fun destroy() {
        val view = pieView
        if (isAdded && view != null) {
            runCatching { windowManager.removeViewImmediate(view) }
        }
        isAdded = false
        isShowing = false
        pieView?.cancelTimers()
        pieView?.recycleCache()
        pieView = null
    }

    @SuppressLint("ViewConstructor")
    private class FloatingArcIconView(
        context: Context,
        private val onSelect: (GestureAction?, Int, Float, Float) -> Unit,
        private val onPointerActivate: (Float, Float) -> Unit
    ) : View(context) {

        private val handler = Handler(Looper.getMainLooper())
        private val density = resources.displayMetrics.density
        private var innerArcRadius = 112f * density
        private var outerArcRadius = 186f * density
        private var maxRenderRadius = 225f * density
        private var hitRadiusPx = 39.4f * density
        private var badgeRadius = 31.4f * density

        private var centerX = 0f
        private var centerY = 0f
        private var viewScreenW = 1080
        private var viewScreenH = 2200
        private var pointerX = 0f
        private var pointerY = 0f
        private var startAngle = 90f
        private var selectedIndex = -1
        private var showLabels = true
        private var use8BitIcons = true
        private var pixelateAppIcons = true
        private var folderOpenDelayMs = 180L

        private var slices: List<PieSliceItem> = emptyList()
        private var fullLabels: Array<String> = emptyArray()
        private var itemX: FloatArray = FloatArray(0)
        private var itemY: FloatArray = FloatArray(0)
        private var actionTypes: Array<ActionType> = emptyArray()
        private var folderIconKeys: Array<String?> = emptyArray()
        private var appIcons: Array<Bitmap?> = emptyArray()

        // Folder vertical column state (Design #3)
        private var activeFolderSlotIndex = -1
        private var pendingFolderSlotIndex = -1
        private var activeFolderItems: List<PieSliceItem> = emptyList()
        private var folderItemX: FloatArray = FloatArray(0)
        private var folderItemY: FloatArray = FloatArray(0)
        private var folderAppIcons: Array<Bitmap?> = emptyArray()
        private var folderSelectedIdx = -1 // 0 = Back arrow, 1..N = folder item

        private val openFolderRunnable = Runnable {
            if (pendingFolderSlotIndex in slices.indices) {
                openFolder(pendingFolderSlotIndex)
            }
        }
        private val activatePointerRunnable = Runnable {
            if (selectedIndex in slices.indices && slices[selectedIndex].action.type == ActionType.POINTER) {
                onPointerActivate(pointerX, pointerY)
            }
        }
        private val backToPieRunnable = Runnable {
            if (activeFolderSlotIndex >= 0 && folderSelectedIdx == 0) {
                closeFolder()
            }
        }

        private var cachedBitmap: Bitmap? = null
        private var cacheLeft = 0f
        private var cacheTop = 0f
        private var cacheKey = ""

        private val systemBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(32, 152, 245)
            style = Paint.Style.FILL
        }
        private val backBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(230, 22, 26, 34)
            style = Paint.Style.FILL
        }
        private val backBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(110, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1.4f * density
        }
        private val noneRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2.1f * density
        }
        private val noneBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 14, 18, 24)
            style = Paint.Style.FILL
        }
        private val focusRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2.4f * density
        }
        private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(232, 24, 28, 34)
            style = Paint.Style.FILL
        }
        private val pillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(85, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 0.9f * density
        }
        private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)
            isFakeBoldText = true
        }
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2.1f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        private val pillRect = RectF()
        private val iconPath = Path()
        private val iconRect = RectF()

        fun cancelTimers() {
            handler.removeCallbacks(openFolderRunnable)
            handler.removeCallbacks(activatePointerRunnable)
            handler.removeCallbacks(backToPieRunnable)
            pendingFolderSlotIndex = -1
        }

        fun bind(
            side: EdgeSide,
            newSlices: List<PieSliceItem>,
            innerArcCount: Int,
            pieScale: Float,
            iconSizeScale: Float,
            arcSpread: Float,
            ringGapScale: Float,
            touchPaddingDp: Int,
            newFolderOpenDelayMs: Int,
            newShowLabels: Boolean,
            newUse8BitIcons: Boolean,
            newPixelateAppIcons: Boolean,
            rawAnchorX: Float,
            rawAnchorY: Float,
            screenWidth: Int,
            screenHeight: Int
        ) {
            cancelTimers()
            activeFolderSlotIndex = -1
            folderSelectedIdx = -1
            activeFolderItems = emptyList()

            slices = newSlices
            showLabels = newShowLabels
            use8BitIcons = newUse8BitIcons
            pixelateAppIcons = newPixelateAppIcons
            folderOpenDelayMs = newFolderOpenDelayMs.coerceIn(50, 600).toLong()
            viewScreenW = screenWidth
            viewScreenH = screenHeight
            selectedIndex = -1
            pointerX = rawAnchorX
            pointerY = rawAnchorY

            val scale = pieScale.coerceIn(0.75f, 1.35f)
            val iconScale = iconSizeScale.coerceIn(0.60f, 1.40f)
            val gapScale = ringGapScale.coerceIn(0.50f, 1.60f)
            val spread = arcSpread.coerceIn(0.45f, 1.25f)
            innerArcRadius = 112f * density * scale
            outerArcRadius = innerArcRadius + (74f * density * scale * gapScale)
            badgeRadius = 31.4f * density * scale * iconScale
            hitRadiusPx = badgeRadius + (touchPaddingDp.coerceIn(0, 24) * density)
            maxRenderRadius = outerArcRadius + badgeRadius + 14f * density

            val margin = maxRenderRadius + 8f * density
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

            val total = newSlices.size
            val innerCount = innerArcCount.coerceIn(1, total)
            val outerCount = (total - innerCount).coerceAtLeast(0)

            fullLabels = Array(total) { i -> newSlices[i].displayLabel() }
            actionTypes = Array(total) { i -> newSlices[i].action.type }
            folderIconKeys = Array(total) { i -> newSlices[i].action.activityName }
            val iconSizePx = (badgeRadius * 1.75f).roundToInt().coerceAtLeast(24)
            appIcons = Array(total) { i ->
                val pkg = newSlices[i].action.packageName
                if (!pkg.isNullOrBlank()) loadAppIconBitmap(pkg, iconSizePx) else null
            }
            itemX = FloatArray(total)
            itemY = FloatArray(total)

            val innerHalf = 74f * spread
            placeArcIcons(0, innerCount, innerArcRadius, 90f - innerHalf, 90f + innerHalf)
            if (outerCount > 0) {
                val outerHalf = (80f * spread).coerceAtMost(86f)
                placeArcIcons(innerCount, outerCount, outerArcRadius, 90f - outerHalf, 90f + outerHalf)
            }

            val newKey = "${side.name}|$scale|$iconScale|$gapScale|$spread|$innerCount|$outerCount|$use8BitIcons|$pixelateAppIcons|${fullLabels.joinToString(",")}|${actionTypes.joinToString(",")}|${folderIconKeys.joinToString(",")}"
            cacheLeft = centerX - maxRenderRadius
            cacheTop = centerY - maxRenderRadius
            if (newKey != cacheKey || cachedBitmap == null) {
                cacheKey = newKey
                rebuildBitmapCache()
            }
            invalidate()
        }

        private fun openFolder(slotIdx: Int) {
            val folderAction = slices.getOrNull(slotIdx)?.action ?: return
            val items = folderAction.folderItems
            if (items.isEmpty()) return

            activeFolderSlotIndex = slotIdx
            pendingFolderSlotIndex = -1
            activeFolderItems = items
            folderSelectedIdx = -1

            val colCount = items.size + 1 // +1 for Back arrow at top
            val spacing = (badgeRadius * 2.28f).coerceAtLeast(52f * density)
            val totalH = spacing * (colCount - 1)
            val pad = badgeRadius + 24f * density

            val colX = itemX[slotIdx].coerceIn(pad, (viewScreenW - pad).coerceAtLeast(pad))
            val desiredCenterY = itemY[slotIdx]
            val startY = (desiredCenterY - totalH / 2f)
                .coerceIn(pad, (viewScreenH - pad - totalH).coerceAtLeast(pad))

            folderItemX = FloatArray(colCount) { colX }
            folderItemY = FloatArray(colCount) { i -> startY + i * spacing }

            val iconSizePx = (badgeRadius * 1.75f).roundToInt().coerceAtLeast(24)
            folderAppIcons = Array(items.size) { i ->
                val pkg = items[i].action.packageName
                if (!pkg.isNullOrBlank()) loadAppIconBitmap(pkg, iconSizePx) else null
            }
            invalidate()
        }

        private fun closeFolder() {
            handler.removeCallbacks(backToPieRunnable)
            activeFolderSlotIndex = -1
            folderSelectedIdx = -1
            activeFolderItems = emptyList()
            invalidate()
        }

        private fun placeArcIcons(startIdx: Int, count: Int, radius: Float, minOffsetDeg: Float, maxOffsetDeg: Float) {
            if (count <= 0) return
            if (count == 1) {
                val rad = Math.toRadians((startAngle + 90f).toDouble())
                itemX[startIdx] = centerX + (cos(rad) * radius).toFloat()
                itemY[startIdx] = centerY + (sin(rad) * radius).toFloat()
                return
            }
            val span = maxOffsetDeg - minOffsetDeg
            for (k in 0 until count) {
                val deg = startAngle + minOffsetDeg + (span * k / (count - 1).toFloat())
                val rad = Math.toRadians(deg.toDouble())
                itemX[startIdx + k] = centerX + (cos(rad) * radius).toFloat()
                itemY[startIdx + k] = centerY + (sin(rad) * radius).toFloat()
            }
        }

        private fun rebuildBitmapCache() {
            val size = (maxRenderRadius * 2f).roundToInt().coerceAtLeast(64)
            val bmp = cachedBitmap?.let {
                if (it.width == size && it.height == size) it else {
                    it.recycle()
                    Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                }
            } ?: Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)

            bmp.eraseColor(Color.TRANSPARENT)
            val c = Canvas(bmp)
            c.translate(-cacheLeft, -cacheTop)

            for (idx in slices.indices) {
                drawBadgeAndIcon(c, itemX[idx], itemY[idx], actionTypes[idx], folderIconKeys.getOrNull(idx), appIcons.getOrNull(idx), 1.0f)
            }
            cachedBitmap = bmp
        }

        fun recycleCache() {
            cachedBitmap?.recycle()
            cachedBitmap = null
            cacheKey = ""
        }

        fun lastPointerX(): Float = pointerX
        fun lastPointerY(): Float = pointerY
        fun getSelectedIndex(): Int = if (activeFolderSlotIndex >= 0) -1 else selectedIndex

        fun getSelectedAction(): GestureAction? {
            if (activeFolderSlotIndex >= 0) {
                if (folderSelectedIdx == 0) {
                    closeFolder()
                    return null
                }
                val itemIdx = folderSelectedIdx - 1
                return activeFolderItems.getOrNull(itemIdx)?.action
            }
            return if (selectedIndex in slices.indices) slices[selectedIndex].action else null
        }

        fun updatePointer(rawX: Float, rawY: Float) {
            pointerX = rawX
            pointerY = rawY

            if (activeFolderSlotIndex >= 0) {
                var best = -1
                var bestDist = hitRadiusPx
                for (i in folderItemX.indices) {
                    val d = hypot(rawX - folderItemX[i], rawY - folderItemY[i])
                    if (d < bestDist) {
                        bestDist = d
                        best = i
                    }
                }
                if (best != folderSelectedIdx) {
                    folderSelectedIdx = best
                    handler.removeCallbacks(backToPieRunnable)
                    if (best == 0) {
                        handler.postDelayed(backToPieRunnable, 180L)
                    }
                    invalidate()
                }
                return
            }

            var bestIdx = -1
            var bestDist = hitRadiusPx
            for (i in slices.indices) {
                val d = hypot(rawX - itemX[i], rawY - itemY[i])
                if (d < bestDist) {
                    bestDist = d
                    bestIdx = i
                }
            }

            if (bestIdx != selectedIndex) {
                selectedIndex = bestIdx
                handler.removeCallbacks(openFolderRunnable)
            handler.removeCallbacks(activatePointerRunnable)
                pendingFolderSlotIndex = -1
                if (bestIdx in slices.indices) {
                    val actType = slices[bestIdx].action.type
                    if (actType == ActionType.FOLDER && slices[bestIdx].action.folderItems.isNotEmpty()) {
                        pendingFolderSlotIndex = bestIdx
                        handler.postDelayed(openFolderRunnable, folderOpenDelayMs)
                    } else if (actType == ActionType.POINTER) {
                        handler.postDelayed(activatePointerRunnable, 160L)
                    }
                }
                invalidate()
            }
        }

        override fun onDraw(canvas: Canvas) {
            if (activeFolderSlotIndex >= 0) {
                drawFolderColumn(canvas)
                return
            }

            val bmp = cachedBitmap
            if (bmp != null) {
                canvas.drawBitmap(bmp, cacheLeft, cacheTop, null)
            }

            val sel = selectedIndex
            if (sel in 0 until slices.size) {
                val fx = itemX[sel]
                val fy = itemY[sel]
                drawBadgeAndIcon(canvas, fx, fy, actionTypes[sel], folderIconKeys.getOrNull(sel), appIcons.getOrNull(sel), 1.12f)
                canvas.drawCircle(fx, fy, badgeRadius * 1.24f, focusRingPaint)

                if (showLabels) {
                    drawHoverPill(canvas, fullLabels[sel])
                }
            }
        }

        private fun drawFolderColumn(canvas: Canvas) {
            if (folderItemX.isEmpty()) return

            // Index 0: Back arrow at top of vertical bar
            val bx = folderItemX[0]
            val by = folderItemY[0]
            val bScale = if (folderSelectedIdx == 0) 1.12f else 1.0f
            canvas.drawCircle(bx, by, badgeRadius * 0.92f * bScale, backBadgePaint)
            canvas.drawCircle(bx, by, badgeRadius * 0.92f * bScale, backBorderPaint)
            drawActionIcon(canvas, ActionType.BACK, bx, by, bScale, null)
            if (folderSelectedIdx == 0) {
                canvas.drawCircle(bx, by, badgeRadius * 1.15f, focusRingPaint)
            }

            // Indices 1..N: Folder items stacked below
            for (k in activeFolderItems.indices) {
                val colIdx = k + 1
                val fx = folderItemX[colIdx]
                val fy = folderItemY[colIdx]
                val isSel = folderSelectedIdx == colIdx
                val scale = if (isSel) 1.12f else 1.0f
                drawBadgeAndIcon(
                    canvas,
                    fx,
                    fy,
                    activeFolderItems[k].action.type,
                    activeFolderItems[k].action.activityName,
                    folderAppIcons.getOrNull(k),
                    scale
                )
                if (isSel) {
                    canvas.drawCircle(fx, fy, badgeRadius * 1.24f, focusRingPaint)
                    if (showLabels) {
                        drawHoverPill(canvas, activeFolderItems[k].displayLabel())
                    }
                }
            }
            if (folderSelectedIdx == 0 && showLabels) {
                drawHoverPill(canvas, "Back to Pie")
            }
        }

        private fun drawHoverPill(canvas: Canvas, activeText: String) {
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
            canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillBorderPaint)
            canvas.drawText(activeText, px, py + 4.5f * density, pillTextPaint)
        }

        private fun drawBadgeAndIcon(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            type: ActionType,
            iconKey: String?,
            appBmp: Bitmap?,
            scale: Float
        ) {
            val r = badgeRadius * scale

            if (appBmp != null) {
                if (use8BitIcons && pixelateAppIcons) {
                    drawPixelOctagonTile(canvas, cx, cy, r, dimmed = false)
                }
                canvas.drawBitmap(appBmp, cx - appBmp.width / 2f, cy - appBmp.height / 2f, null)
            } else if (type == ActionType.NONE) {
                if (use8BitIcons) {
                    drawPixelOctagonTile(canvas, cx, cy, r * 0.92f, dimmed = true)
                } else {
                    canvas.drawCircle(cx, cy, r * 0.92f, noneBgPaint)
                    canvas.drawCircle(cx, cy, r * 0.92f, noneRingPaint)
                }
                val pr = r * 0.42f
                canvas.drawLine(cx - pr, cy, cx + pr, cy, iconPaint)
                canvas.drawLine(cx, cy - pr, cx, cy + pr, iconPaint)
            } else {
                if (use8BitIcons) {
                    drawPixelOctagonTile(canvas, cx, cy, r, dimmed = false)
                } else {
                    canvas.drawCircle(cx, cy, r, systemBadgePaint)
                }
                drawActionIcon(canvas, type, cx, cy, scale, iconKey)
            }
        }

        private val tileDarkFillPaint = Paint().apply {
            color = Color.rgb(13, 21, 32)
            style = Paint.Style.FILL
        }
        private val tileDimFillPaint = Paint().apply {
            color = Color.argb(185, 13, 21, 32)
            style = Paint.Style.FILL
        }
        private val tileDimRimPaint = Paint().apply {
            color = Color.argb(135, 34, 211, 238)
            style = Paint.Style.FILL
        }

        private val octagonTileGrid = arrayOf(
            ".....oooooo.....",
            "...oo######oo...",
            "..o##oooooo##o..",
            ".o#oo......oo#o.",
            ".o#o........o#o.",
            "o#o..........o#o",
            "o#o..........o#o",
            "o#o..........o#o",
            "o#o..........o#o",
            "o#o..........o#o",
            "o#o..........o#o",
            ".o#o........o#o.",
            ".o#oo......oo#o.",
            "..o##oooooo##o..",
            "...oo######oo...",
            ".....oooooo....."
        )

        private fun drawPixelOctagonTile(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            radius: Float,
            dimmed: Boolean
        ) {
            val size = radius * 2f
            val n = octagonTileGrid.size
            val cell = (size / n).coerceAtLeast(2f)
            val startX = cx - size / 2f
            val startY = cy - size / 2f
            val fillP = if (dimmed) tileDimFillPaint else tileDarkFillPaint
            val rimP = if (dimmed) tileDimRimPaint else pixelFillPaint

            for (r in 0 until n) {
                val row = octagonTileGrid[r]
                val top = startY + r * cell
                val firstRim = row.indexOf('#')
                val lastRim = row.lastIndexOf('#')
                for (c in 0 until n) {
                    val ch = row[c]
                    val left = startX + c * cell
                    val p = when {
                        ch == 'o' -> pixelOutlinePaint
                        ch == '#' -> rimP
                        firstRim >= 0 && c in (firstRim + 1) until lastRim -> fillP
                        else -> null
                    }
                    if (p != null) {
                        canvas.drawRect(left, top, left + cell + 0.5f, top + cell + 0.5f, p)
                    }
                }
            }
        }

        private val pixelOutlinePaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
        }
        private val pixelFillPaint = Paint().apply {
            color = Color.rgb(34, 211, 238)
            style = Paint.Style.FILL
        }
        private val pixelHighlightPaint = Paint().apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        private fun drawPixelSprite(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            scale: Float,
            rows: Array<String>
        ) {
            val h = rows.size
            val w = rows[0].length
            val targetPx = 22f * density * scale
            val cell = (targetPx / max(w, h)).coerceAtLeast(1.8f)
            val startX = cx - (w * cell) / 2f
            val startY = cy - (h * cell) / 2f
            for (r in 0 until h) {
                val row = rows[r]
                val top = startY + r * cell
                for (c in 0 until w) {
                    val ch = row[c]
                    if (ch == '.') continue
                    val p = when (ch) {
                        '#' -> pixelFillPaint
                        '*' -> pixelHighlightPaint
                        else -> pixelOutlinePaint
                    }
                    val left = startX + c * cell
                    canvas.drawRect(left, top, left + cell + 0.4f, top + cell + 0.4f, p)
                }
            }
        }

        private fun drawActionIcon(
            canvas: Canvas,
            type: ActionType,
            cx: Float,
            cy: Float,
            scale: Float,
            iconKey: String? = null
        ) {
            val rows: Array<String> = when (type) {
                ActionType.BACK -> arrayOf(
                    ".....oo.....",
                    "....o*o.....",
                    "...o*#o.....",
                    "..o*##oooooo",
                    ".o*########o",
                    "o*#########o",
                    ".o#########o",
                    "..o###oooooo",
                    "...o##o.....",
                    "....o#o.....",
                    ".....oo.....",
                    "............"
                )
                ActionType.HOME -> arrayOf(
                    ".....oo.....",
                    "....o**o....",
                    "...o*##*o...",
                    "..o*####*o..",
                    ".o*######*o.",
                    "oo########oo",
                    ".o#oo##oo#o.",
                    ".o#o#o#oo#o.",
                    ".o#o#o####o.",
                    ".o#o#o####o.",
                    ".oooooooooo.",
                    "............"
                )
                ActionType.RECENTS -> arrayOf(
                    ".ooooooo....",
                    ".o****#o....",
                    ".o*####oooo.",
                    ".o*##o****o.",
                    ".o###o*###o.",
                    ".ooooo*###o.",
                    "....o#####o.",
                    "....o#####o.",
                    "....o#####o.",
                    "....ooooooo.",
                    "............",
                    "............"
                )
                ActionType.NOTIFICATIONS -> arrayOf(
                    ".....oo.....",
                    "....o##o....",
                    "...o*###o...",
                    "..o*#####o..",
                    "..o*#####o..",
                    "..o######o..",
                    "..o######o..",
                    ".o########o.",
                    "o##########o",
                    "oooooooooooo",
                    "....o##o....",
                    ".....oo....."
                )
                ActionType.QUICK_SETTINGS -> arrayOf(
                    "....oooo....",
                    ".oo.o##o.oo.",
                    "o##oo##oo##o",
                    ".o*##oo##*o.",
                    "oo#o....o#oo",
                    "o##o....o##o",
                    "oo#o....o#oo",
                    ".o###oo###o.",
                    "o##oo##oo##o",
                    ".oo.o##o.oo.",
                    "....oooo....",
                    "............"
                )
                ActionType.TOGGLE_FLASHLIGHT -> arrayOf(
                    ".......oooo.",
                    "......o***#o",
                    ".....o*####o",
                    "....oo####oo",
                    "...o*##ooo..",
                    "..o*##o.....",
                    ".o*##o......",
                    "o*##o.......",
                    "o##o........",
                    ".oo.........",
                    "............",
                    "............"
                )
                ActionType.TAKE_SCREENSHOT -> arrayOf(
                    "...oooooo...",
                    "..o*####*o..",
                    "ooo######ooo",
                    "o**######*#o",
                    "o#oo####oo#o",
                    "o#o*#oo#*o#o",
                    "o#o*o..o#o#o",
                    "o#oo####oo#o",
                    "o##########o",
                    "oooooooooooo",
                    "............",
                    "............"
                )
                ActionType.TOGGLE_WIFI -> arrayOf(
                    "..oooooooo..",
                    ".o********o.",
                    "o##oooooo##o",
                    ".oo.oooo.oo.",
                    "...o####o...",
                    "..o##oo##o..",
                    "...oo..oo...",
                    "....oooo....",
                    "....o*#o....",
                    ".....oo.....",
                    "............",
                    "............"
                )
                ActionType.TOGGLE_BLUETOOTH -> arrayOf(
                    "....ooo.....",
                    "....o*#o....",
                    ".oo.o##*o...",
                    "o*#oo###o...",
                    ".o*#####o...",
                    "..oo###o....",
                    "..oo###o....",
                    ".o*#####o...",
                    "o*#oo###o...",
                    ".oo.o##*o...",
                    "....o##o....",
                    "....ooo....."
                )
                ActionType.FOLDER -> when (iconKey) {
                    "grid" -> arrayOf(
                        ".oooo..oooo.",
                        "o**#o.o**#o.",
                        "o###o.o###o.",
                        "o###o.o###o.",
                        ".oooo..oooo.",
                        "............",
                        ".oooo..oooo.",
                        "o**#o.o**#o.",
                        "o###o.o###o.",
                        "o###o.o###o.",
                        ".oooo..oooo.",
                        "............"
                    )
                    "star" -> arrayOf(
                        ".....oo.....",
                        "....o*#o....",
                        "....o##o....",
                        "ooooo##ooooo",
                        "o***####**#o",
                        ".o*######*o.",
                        "..o######o..",
                        "..o######o..",
                        ".o###oo###o.",
                        ".o##o..o##o.",
                        "..oo....oo..",
                        "............"
                    )
                    "media" -> arrayOf(
                        "..oo........",
                        "..o*o.......",
                        "..o*#o......",
                        "..o*##o.....",
                        "..o*###o....",
                        "..o#####o...",
                        "..o#####o...",
                        "..o####o....",
                        "..o###o.....",
                        "..o##o......",
                        "..o#o.......",
                        "..oo........"
                    )
                    "tools" -> arrayOf(
                        "....oooo....",
                        ".oo.o##o.oo.",
                        "o##oo##oo##o",
                        ".o*##oo##*o.",
                        "oo#o....o#oo",
                        "o##o....o##o",
                        "oo#o....o#oo",
                        ".o###oo###o.",
                        "o##oo##oo##o",
                        ".oo.o##o.oo.",
                        "....oooo....",
                        "............"
                    )
                    "chat" -> arrayOf(
                        ".oooooooooo.",
                        "o*********#o",
                        "o*########o.",
                        "o*########o.",
                        "o#########o.",
                        "o#########o.",
                        ".oooooooooo.",
                        "...o###o....",
                        "..o##o......",
                        "..ooo.......",
                        "............",
                        "............"
                    )
                    else -> arrayOf(
                        ".ooooo......",
                        "o*****ooooo.",
                        "o*#########o",
                        "o*#########o",
                        "o##########o",
                        "o##########o",
                        "o##########o",
                        "o##########o",
                        "o##########o",
                        ".oooooooooo.",
                        "............",
                        "............"
                    )
                }
                ActionType.LOCK_SCREEN -> arrayOf(
                    "...oooooo...",
                    "..o*####*o..",
                    "..o#oooo#o..",
                    "..o#o..o#o..",
                    ".oooooooooo.",
                    "o***######*o",
                    "o*###oo###o.",
                    "o####oo###o.",
                    "o#########o.",
                    ".oooooooooo.",
                    "............",
                    "............"
                )
                ActionType.PREVIOUS_APP -> arrayOf(
                    "......oo....",
                    ".....o*#o...",
                    ".ooooo##*o..",
                    "o*########o.",
                    ".ooooo###o..",
                    "......oo....",
                    "....oo......",
                    "...o*#o.....",
                    "..o*##ooooo.",
                    ".o########*o",
                    "..o###ooooo.",
                    "....oo......"
                )
                ActionType.KILL_FOREGROUND_APP -> arrayOf(
                    ".oo......oo.",
                    "o*#o....o*#o",
                    ".o*#o..o*#o.",
                    "..o*#oo*#o..",
                    "...o####o...",
                    "....o##o....",
                    "...o####o...",
                    "..o##oo##o..",
                    ".o##o..o##o.",
                    "o##o....o##o",
                    ".oo......oo.",
                    "............"
                )
                ActionType.SET_MEDIA_VOLUME -> arrayOf(
                    ".....oo.....",
                    "....o*#o.oo.",
                    "...o*##o..o#",
                    "ooo*###o..o#",
                    "o**####o.oo.",
                    "o######o.o#o",
                    "o######o.oo.",
                    "ooo####o..o#",
                    "...o###o..o#",
                    "....o##o.oo.",
                    ".....oo.....",
                    "............"
                )
                ActionType.SWITCH_KEYBOARD -> arrayOf(
                    ".oooooooooo.",
                    "o*#*#*#*#*#o",
                    "o##########o",
                    "o#o#o#o#o#oo",
                    "o##########o",
                    "o##oooooo##o",
                    "o##########o",
                    ".oooooooooo.",
                    "............",
                    "............",
                    "............",
                    "............"
                )
                ActionType.POWER_DIALOG -> arrayOf(
                    ".....oo.....",
                    "..oo.o*o.oo.",
                    ".o*#oo#oo#*o",
                    "o*#o.o#o.o#o",
                    "o#o..o#o..#o",
                    "o#o..ooo..#o",
                    "o#o.......#o",
                    ".o#o.....o#o",
                    "..o##ooo##o.",
                    "...ooooooo..",
                    "............",
                    "............"
                )
                ActionType.SPLIT_SCREEN -> arrayOf(
                    ".oooooooooo.",
                    "o*********#o",
                    "o*########o.",
                    "o#########o.",
                    "o#########o.",
                    ".oooooooooo.",
                    "o#########o.",
                    "o#########o.",
                    "o#########o.",
                    ".oooooooooo.",
                    "............",
                    "............"
                )
                ActionType.APP_SEARCH -> arrayOf(
                    "...ooooo....",
                    "..o****#o...",
                    ".o*#ooo*#o..",
                    ".o#o...o#o..",
                    ".o#o...o#o..",
                    "..o#ooo#o...",
                    "...oooo#o...",
                    "......o##o..",
                    ".......o##o.",
                    "........o##o",
                    ".........oo.",
                    "............"
                )
                ActionType.OPEN_EDGEFLOW -> arrayOf(
                    "...oooooo...",
                    "..o*****#o..",
                    ".o*#oooo*#o.",
                    ".o#o.oo.o#o.",
                    ".o#o.o*o.o#o",
                    ".o#o.ooo.o#o",
                    ".o#o....o#o.",
                    ".o##oooo##o.",
                    "..o######o..",
                    "...oooooo...",
                    "............",
                    "............"
                )
                ActionType.POINTER -> arrayOf(
                    "..oo........",
                    "..o*o.......",
                    "..o*#o......",
                    "..o*##o.....",
                    "..o*###o....",
                    "..o*####o...",
                    "..o*#####o..",
                    "..o*######o.",
                    "..o###ooooo.",
                    "..o#oo##o...",
                    "..oo..o##o..",
                    ".......oo..."
                )
                ActionType.DISABLE_PIE_5S -> arrayOf(
                    "............",
                    "..ooo..ooo..",
                    ".o*#o..o*#o.",
                    ".o*#o..o*#o.",
                    ".o*#o..o*#o.",
                    ".o*#o..o*#o.",
                    ".o*#o..o*#o.",
                    ".o*#o..o*#o.",
                    ".o##o..o##o.",
                    "..ooo..ooo..",
                    "............",
                    "............"
                )
                ActionType.OPEN_PIE_MENU -> arrayOf(
                    "....oooo....",
                    "..oo****oo..",
                    ".o*#oooo#*o.",
                    ".o#o.oo.o#o.",
                    ".o#o.o*o.o#o",
                    ".o#o.ooo.o#o",
                    ".o#o....o#o.",
                    ".o##oooo##o.",
                    "..oo####oo..",
                    "....oooo....",
                    "............",
                    "............"
                )
                else -> arrayOf(
                    "....oooo....",
                    "..oo****oo..",
                    ".o*######*o.",
                    ".o########o.",
                    ".o########o.",
                    ".o########o.",
                    ".o########o.",
                    "..oo####oo..",
                    "....oooo....",
                    "............",
                    "............",
                    "............"
                )
            }
            if (use8BitIcons) {
                drawPixelSprite(canvas, cx, cy, scale, rows)
            } else {
                drawVectorActionIcon(canvas, type, cx, cy, scale, iconKey)
            }
        }

        private fun drawVectorActionIcon(
            canvas: Canvas,
            type: ActionType,
            cx: Float,
            cy: Float,
            scale: Float,
            iconKey: String? = null
        ) {
            val r = 12.4f * density * scale
            iconPath.reset()
            when (type) {
                ActionType.BACK -> {
                    iconPath.moveTo(cx + r * 0.7f, cy)
                    iconPath.lineTo(cx - r * 0.7f, cy)
                    iconPath.moveTo(cx - r * 0.15f, cy - r * 0.55f)
                    iconPath.lineTo(cx - r * 0.7f, cy)
                    iconPath.lineTo(cx - r * 0.15f, cy + r * 0.55f)
                    canvas.drawPath(iconPath, iconPaint)
                }
                ActionType.HOME -> canvas.drawCircle(cx, cy, r * 0.72f, iconPaint)
                ActionType.RECENTS -> {
                    iconRect.set(cx - r * 0.65f, cy - r * 0.65f, cx + r * 0.65f, cy + r * 0.65f)
                    canvas.drawRoundRect(iconRect, 2f * density, 2f * density, iconPaint)
                }
                ActionType.NOTIFICATIONS -> {
                    iconPath.moveTo(cx - r * 0.6f, cy + r * 0.35f)
                    iconPath.lineTo(cx + r * 0.6f, cy + r * 0.35f)
                    iconPath.moveTo(cx - r * 0.45f, cy + r * 0.35f)
                    iconPath.lineTo(cx - r * 0.35f, cy - r * 0.25f)
                    iconPath.quadTo(cx, cy - r * 0.85f, cx + r * 0.35f, cy - r * 0.25f)
                    iconPath.lineTo(cx + r * 0.45f, cy + r * 0.35f)
                    canvas.drawPath(iconPath, iconPaint)
                }
                ActionType.QUICK_SETTINGS -> {
                    for (row in -1..1) {
                        val y = cy + row * r * 0.48f
                        canvas.drawLine(cx - r * 0.75f, y, cx + r * 0.75f, y, iconPaint)
                    }
                }
                ActionType.TOGGLE_FLASHLIGHT -> {
                    iconRect.set(cx - r * 0.32f, cy - r * 0.75f, cx + r * 0.32f, cy - r * 0.25f)
                    canvas.drawRect(iconRect, iconPaint)
                    iconPath.moveTo(cx - r * 0.2f, cy - r * 0.25f)
                    iconPath.lineTo(cx - r * 0.2f, cy + r * 0.75f)
                    iconPath.lineTo(cx + r * 0.2f, cy + r * 0.75f)
                    iconPath.lineTo(cx + r * 0.2f, cy - r * 0.25f)
                    canvas.drawPath(iconPath, iconPaint)
                }
                ActionType.TAKE_SCREENSHOT -> {
                    iconRect.set(cx - r * 0.72f, cy - r * 0.52f, cx + r * 0.72f, cy + r * 0.52f)
                    canvas.drawRoundRect(iconRect, 2f * density, 2f * density, iconPaint)
                    canvas.drawCircle(cx, cy, r * 0.28f, iconPaint)
                }
                ActionType.TOGGLE_WIFI -> {
                    for (k in 1..3) {
                        val wr = r * 0.28f * k
                        iconRect.set(cx - wr, cy - wr + r * 0.25f, cx + wr, cy + wr + r * 0.25f)
                        canvas.drawArc(iconRect, 225f, 90f, false, iconPaint)
                    }
                }
                ActionType.TOGGLE_BLUETOOTH -> {
                    iconPath.moveTo(cx - r * 0.35f, cy - r * 0.35f)
                    iconPath.lineTo(cx + r * 0.35f, cy + r * 0.35f)
                    iconPath.lineTo(cx, cy + r * 0.7f)
                    iconPath.lineTo(cx, cy - r * 0.7f)
                    iconPath.lineTo(cx + r * 0.35f, cy - r * 0.35f)
                    iconPath.lineTo(cx - r * 0.35f, cy + r * 0.35f)
                    canvas.drawPath(iconPath, iconPaint)
                }
                ActionType.FOLDER -> when (iconKey) {
                    "grid" -> {
                        val d = r * 0.36f
                        val box = r * 0.24f
                        for (sx in listOf(-d, d)) {
                            for (sy in listOf(-d, d)) {
                                iconRect.set(cx + sx - box, cy + sy - box, cx + sx + box, cy + sy + box)
                                canvas.drawRoundRect(iconRect, 1.5f * density, 1.5f * density, iconPaint)
                            }
                        }
                    }
                    "star" -> {
                        for (p in 0 until 5) {
                            val outerDeg = -90.0 + p * 72.0
                            val innerDeg = outerDeg + 36.0
                            val ox = cx + (cos(Math.toRadians(outerDeg)) * r * 0.72f).toFloat()
                            val oy = cy + (sin(Math.toRadians(outerDeg)) * r * 0.72f).toFloat()
                            val ix = cx + (cos(Math.toRadians(innerDeg)) * r * 0.32f).toFloat()
                            val iy = cy + (sin(Math.toRadians(innerDeg)) * r * 0.32f).toFloat()
                            if (p == 0) iconPath.moveTo(ox, oy) else iconPath.lineTo(ox, oy)
                            iconPath.lineTo(ix, iy)
                        }
                        iconPath.close()
                        canvas.drawPath(iconPath, iconPaint)
                    }
                    "media" -> {
                        iconPath.moveTo(cx - r * 0.35f, cy - r * 0.58f)
                        iconPath.lineTo(cx + r * 0.55f, cy)
                        iconPath.lineTo(cx - r * 0.35f, cy + r * 0.58f)
                        iconPath.close()
                        canvas.drawPath(iconPath, iconPaint)
                    }
                    "tools" -> {
                        canvas.drawCircle(cx, cy, r * 0.36f, iconPaint)
                        canvas.drawCircle(cx, cy, r * 0.68f, iconPaint)
                    }
                    "chat" -> {
                        iconRect.set(cx - r * 0.65f, cy - r * 0.52f, cx + r * 0.65f, cy + r * 0.32f)
                        canvas.drawRoundRect(iconRect, 3f * density, 3f * density, iconPaint)
                        iconPath.moveTo(cx - r * 0.3f, cy + r * 0.32f)
                        iconPath.lineTo(cx - r * 0.45f, cy + r * 0.66f)
                        iconPath.lineTo(cx + r * 0.05f, cy + r * 0.32f)
                        canvas.drawPath(iconPath, iconPaint)
                    }
                    else -> {
                        iconPath.moveTo(cx - r * 0.72f, cy - r * 0.48f)
                        iconPath.lineTo(cx - r * 0.15f, cy - r * 0.48f)
                        iconPath.lineTo(cx + r * 0.02f, cy - r * 0.25f)
                        iconPath.lineTo(cx + r * 0.72f, cy - r * 0.25f)
                        iconPath.lineTo(cx + r * 0.72f, cy + r * 0.50f)
                        iconPath.lineTo(cx - r * 0.72f, cy + r * 0.50f)
                        iconPath.close()
                        canvas.drawPath(iconPath, iconPaint)
                    }
                }
                ActionType.LOCK_SCREEN -> {
                    iconRect.set(cx - r * 0.55f, cy - r * 0.1f, cx + r * 0.55f, cy + r * 0.7f)
                    canvas.drawRoundRect(iconRect, 2f * density, 2f * density, iconPaint)
                    iconRect.set(cx - r * 0.35f, cy - r * 0.65f, cx + r * 0.35f, cy + r * 0.1f)
                    canvas.drawArc(iconRect, 180f, 180f, false, iconPaint)
                }
                ActionType.PREVIOUS_APP -> {
                    iconPath.moveTo(cx - r * 0.6f, cy - r * 0.3f)
                    iconPath.lineTo(cx + r * 0.6f, cy - r * 0.3f)
                    iconPath.lineTo(cx + r * 0.25f, cy - r * 0.65f)
                    iconPath.moveTo(cx + r * 0.6f, cy + r * 0.3f)
                    iconPath.lineTo(cx - r * 0.6f, cy + r * 0.3f)
                    iconPath.lineTo(cx - r * 0.25f, cy + r * 0.65f)
                    canvas.drawPath(iconPath, iconPaint)
                }
                ActionType.KILL_FOREGROUND_APP -> {
                    iconPath.moveTo(cx - r * 0.55f, cy - r * 0.55f)
                    iconPath.lineTo(cx + r * 0.55f, cy + r * 0.55f)
                    iconPath.moveTo(cx + r * 0.55f, cy - r * 0.55f)
                    iconPath.lineTo(cx - r * 0.55f, cy + r * 0.55f)
                    canvas.drawPath(iconPath, iconPaint)
                }
                ActionType.SET_MEDIA_VOLUME -> {
                    iconPath.moveTo(cx - r * 0.65f, cy - r * 0.25f)
                    iconPath.lineTo(cx - r * 0.25f, cy - r * 0.25f)
                    iconPath.lineTo(cx + r * 0.25f, cy - r * 0.65f)
                    iconPath.lineTo(cx + r * 0.25f, cy + r * 0.65f)
                    iconPath.lineTo(cx - r * 0.25f, cy + r * 0.25f)
                    iconPath.lineTo(cx - r * 0.65f, cy + r * 0.25f)
                    iconPath.close()
                    canvas.drawPath(iconPath, iconPaint)
                    iconRect.set(cx + r * 0.1f, cy - r * 0.45f, cx + r * 0.75f, cy + r * 0.45f)
                    canvas.drawArc(iconRect, -55f, 110f, false, iconPaint)
                }
                ActionType.SWITCH_KEYBOARD -> {
                    iconRect.set(cx - r * 0.78f, cy - r * 0.48f, cx + r * 0.78f, cy + r * 0.48f)
                    canvas.drawRoundRect(iconRect, 2f * density, 2f * density, iconPaint)
                    canvas.drawLine(cx - r * 0.35f, cy + r * 0.2f, cx + r * 0.35f, cy + r * 0.2f, iconPaint)
                }
                ActionType.POWER_DIALOG -> {
                    iconRect.set(cx - r * 0.6f, cy - r * 0.6f, cx + r * 0.6f, cy + r * 0.6f)
                    canvas.drawArc(iconRect, -55f, 290f, false, iconPaint)
                    canvas.drawLine(cx, cy - r * 0.78f, cx, cy - r * 0.05f, iconPaint)
                }
                ActionType.SPLIT_SCREEN -> {
                    iconRect.set(cx - r * 0.65f, cy - r * 0.65f, cx + r * 0.65f, cy + r * 0.65f)
                    canvas.drawRoundRect(iconRect, 2f * density, 2f * density, iconPaint)
                    canvas.drawLine(cx - r * 0.65f, cy, cx + r * 0.65f, cy, iconPaint)
                }
                ActionType.APP_SEARCH -> {
                    canvas.drawCircle(cx - r * 0.15f, cy - r * 0.15f, r * 0.48f, iconPaint)
                    canvas.drawLine(cx + r * 0.2f, cy + r * 0.2f, cx + r * 0.65f, cy + r * 0.65f, iconPaint)
                }
                ActionType.OPEN_EDGEFLOW -> {
                    canvas.drawCircle(cx, cy, r * 0.35f, iconPaint)
                    canvas.drawCircle(cx, cy, r * 0.72f, iconPaint)
                }
                ActionType.POINTER -> {
                    iconPath.moveTo(cx - r * 0.45f, cy - r * 0.65f)
                    iconPath.lineTo(cx - r * 0.45f, cy + r * 0.55f)
                    iconPath.lineTo(cx - r * 0.05f, cy + r * 0.20f)
                    iconPath.lineTo(cx + r * 0.25f, cy + r * 0.65f)
                    iconPath.lineTo(cx + r * 0.45f, cy + r * 0.52f)
                    iconPath.lineTo(cx + r * 0.15f, cy + r * 0.08f)
                    iconPath.lineTo(cx + r * 0.55f, cy + r * 0.05f)
                    iconPath.close()
                    canvas.drawPath(iconPath, iconPaint)
                }
                ActionType.DISABLE_PIE_5S -> {
                    canvas.drawLine(cx - r * 0.28f, cy - r * 0.55f, cx - r * 0.28f, cy + r * 0.55f, iconPaint)
                    canvas.drawLine(cx + r * 0.28f, cy - r * 0.55f, cx + r * 0.28f, cy + r * 0.55f, iconPaint)
                }
                ActionType.OPEN_PIE_MENU -> {
                    canvas.drawCircle(cx, cy, r * 0.72f, iconPaint)
                    canvas.drawCircle(cx, cy, r * 0.24f, iconPaint)
                }
                else -> {
                    canvas.drawCircle(cx, cy, r * 0.55f, iconPaint)
                    canvas.drawPoint(cx, cy, iconPaint)
                }
            }
        }

        private fun loadAppIconBitmap(pkg: String, sizePx: Int): Bitmap? {
            return runCatching {
                val rawDrawable: Drawable = context.packageManager.getApplicationIcon(pkg)
                if (use8BitIcons && pixelateAppIcons) {
                    val targetDrawable: Drawable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && rawDrawable is AdaptiveIconDrawable) {
                        rawDrawable.monochrome?.mutate()?.apply { setTint(Color.WHITE) }
                            ?: rawDrawable.foreground
                            ?: rawDrawable
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && rawDrawable is AdaptiveIconDrawable) {
                        rawDrawable.foreground ?: rawDrawable
                    } else {
                        rawDrawable
                    }

                    val grid = 16
                    val tiny = Bitmap.createBitmap(grid, grid, Bitmap.Config.ARGB_8888)
                    val tc = Canvas(tiny)
                    val pad = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && rawDrawable is AdaptiveIconDrawable && targetDrawable != rawDrawable) -2 else 0
                    targetDrawable.setBounds(pad, pad, grid - pad, grid - pad)
                    targetDrawable.draw(tc)

                    val pixels = IntArray(grid * grid)
                    tiny.getPixels(pixels, 0, grid, 0, 0, grid, grid)
                    var minL = 1f
                    var maxL = 0f
                    for (px in pixels) {
                        val a = Color.alpha(px)
                        if (a > 48) {
                            val lum = (0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)) / 255f
                            if (lum < minL) minL = lum
                            if (lum > maxL) maxL = lum
                        }
                    }
                    val span = maxL - minL
                    for (i in pixels.indices) {
                        val px = pixels[i]
                        val a = Color.alpha(px)
                        if (a <= 48) {
                            pixels[i] = Color.TRANSPARENT
                        } else {
                            val lum = (0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)) / 255f
                            val norm = if (span > 0.12f) ((lum - minL) / span) else 0.72f
                            pixels[i] = when {
                                norm < 0.22f -> Color.argb(a, 8, 36, 54)
                                norm < 0.48f -> Color.argb(a, 14, 116, 144)
                                norm < 0.78f -> Color.argb(a, 34, 211, 238)
                                else -> Color.argb(a, 165, 243, 252)
                            }
                        }
                    }
                    tiny.setPixels(pixels, 0, grid, 0, 0, grid, grid)
                    val innerSize = (sizePx * 0.64f).roundToInt().coerceAtLeast(16)
                    val scaled = Bitmap.createScaledBitmap(tiny, innerSize, innerSize, false)
                    tiny.recycle()
                    scaled
                } else {
                    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                    val c = Canvas(bmp)
                    rawDrawable.setBounds(0, 0, sizePx, sizePx)
                    rawDrawable.draw(c)
                    bmp
                }
            }.getOrNull()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    updatePointer(event.x, event.y)
                    val nothingHit = if (activeFolderSlotIndex >= 0) folderSelectedIdx == -1 else selectedIndex == -1
                    if (nothingHit) {
                        onSelect(null, -1, pointerX, pointerY)
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    updatePointer(event.x, event.y)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (activeFolderSlotIndex >= 0 && folderSelectedIdx == 0) {
                        closeFolder()
                        return true
                    }
                    onSelect(getSelectedAction(), getSelectedIndex(), pointerX, pointerY)
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    onSelect(null, -1, pointerX, pointerY)
                    return true
                }
            }
            return false
        }
    }
}
