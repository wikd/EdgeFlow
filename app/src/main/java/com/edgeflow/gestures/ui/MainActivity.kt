package com.edgeflow.gestures.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.edgeflow.gestures.data.ConfigRepository
import com.edgeflow.gestures.model.ActionType
import com.edgeflow.gestures.model.AppConfig
import com.edgeflow.gestures.model.CursorMode
import com.edgeflow.gestures.model.EdgeSide
import com.edgeflow.gestures.model.EdgeZoneConfig
import com.edgeflow.gestures.model.GestureAction
import com.edgeflow.gestures.model.GestureType
import com.edgeflow.gestures.model.PieSliceItem
import com.edgeflow.gestures.model.SliderMode
import com.edgeflow.gestures.service.EdgeAccessibilityService
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : Activity() {

    private data class InstalledApp(val label: String, val packageName: String)

    private lateinit var repository: ConfigRepository
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bgExecutor = Executors.newSingleThreadExecutor()

    private var cachedApps: List<InstalledApp> = emptyList()
    private var onAppsLoadedCallback: ((List<InstalledApp>) -> Unit)? = null
    private val appIconCache = mutableMapOf<String, Drawable>()
    private var pendingShortcutCallback: ((GestureAction) -> Unit)? = null
    private var pendingShortcutAppLabel: String? = null
    private var pendingShortcutPkg: String? = null
    private val reqCreateShortcut = 4091
    private val reqExportBackup = 4092
    private val reqImportBackup = 4093
    private var navTab = 0
    private var selectedEdge = EdgeSide.RIGHT
    private val expandedGlobalSections = mutableSetOf<String>()
    private val appVersionName: String by lazy {
        runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "1.50"
    }

    private lateinit var headerTitle: TextView
    private lateinit var statusPill: TextView
    private lateinit var contentContainer: FrameLayout
    private val navButtons = mutableListOf<TextView>()

    private val colorBlack = Color.BLACK
    private val colorCard = Color.parseColor("#12161E")
    private val colorPill = Color.parseColor("#1A202C")
    private val colorBorder = Color.parseColor("#283142")
    private val colorBlue = Color.parseColor("#56C2FF")
    private val colorBlueDim = Color.parseColor("#12344D")
    private val colorMuted = Color.parseColor("#94A3B8")
    private val colorGreen = Color.parseColor("#4ADE80")
    private val colorRed = Color.parseColor("#FCA5A5")

    private val orderedGestures = listOf(
        GestureType.SWIPE_IN,
        GestureType.SWIPE_UP,
        GestureType.SWIPE_DOWN,
        GestureType.SWIPE_DOWN_IN,
        GestureType.SWIPE_UP_IN,
        GestureType.SWIPE_HOLD,
        GestureType.SWIPE_UP_HOLD,
        GestureType.SWIPE_DOWN_HOLD,
        GestureType.TAP,
        GestureType.DOUBLE_TAP,
        GestureType.LONG_PRESS
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = ConfigRepository.getInstance(this)
        preloadAppsAsync()
        buildRootLayout()
        handleDeepLinkIntent(intent)
        renderTab()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) {
            handleDeepLinkIntent(intent)
            renderTab()
        }
    }

    private fun handleDeepLinkIntent(intent: Intent) {
        val edgeName = intent.getStringExtra("open_pie_edge") ?: return
        val editIdx = intent.getIntExtra("edit_pie_index", -1)
        intent.removeExtra("open_pie_edge")
        intent.removeExtra("edit_pie_index")
        runCatching { EdgeSide.valueOf(edgeName) }.getOrNull()?.let { side ->
            selectedEdge = side
            navTab = 1
            if (editIdx >= 0) {
                mainHandler.post {
                    val z = repository.getConfig().zoneFor(selectedEdge)
                    val target = z.pieSlices.getOrNull(editIdx) ?: return@post
                    showActionPickerDialog("${z.side.displayName} • Choose Action") { action ->
                        repository.updateConfig { c ->
                            val curZ = c.zoneFor(selectedEdge)
                            c.withZone(curZ.copy(pieSlices = curZ.pieSlices.map {
                                if (it.id == target.id) it.copy(action = action, customLabel = null) else it
                            }))
                        }
                        renderTab()
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatusPill()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqCreateShortcut && resultCode == RESULT_OK && data != null) {
            @Suppress("DEPRECATION")
            val shortcutIntent = data.getParcelableExtra<Intent>(Intent.EXTRA_SHORTCUT_INTENT)
            @Suppress("DEPRECATION")
            val shortcutName = data.getStringExtra(Intent.EXTRA_SHORTCUT_NAME)
                ?.takeIf { it.isNotBlank() } ?: pendingShortcutAppLabel ?: "Shortcut"
            if (shortcutIntent != null) {
                val uri = shortcutIntent.toUri(Intent.URI_INTENT_SCHEME)
                pendingShortcutCallback?.invoke(
                    GestureAction(
                        type = ActionType.LAUNCH_SHORTCUT,
                        packageName = pendingShortcutPkg,
                        appLabel = shortcutName,
                        shortcutUri = uri
                    )
                )
            }
            pendingShortcutCallback = null
        } else if (requestCode == reqExportBackup && resultCode == RESULT_OK && data?.data != null) {
            runCatching {
                contentResolver.openOutputStream(data.data!!)?.use { out ->
                    out.write(repository.exportJsonString().toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(this, "Backup saved", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(this, "Failed to save backup", Toast.LENGTH_SHORT).show()
            }
        } else if (requestCode == reqImportBackup && resultCode == RESULT_OK && data?.data != null) {
            val ok = runCatching {
                val raw = contentResolver.openInputStream(data.data!!)?.bufferedReader()?.use { it.readText() }
                    ?: return@runCatching false
                repository.importJsonString(raw)
            }.getOrDefault(false)
            if (ok) {
                renderTab()
                Toast.makeText(this, "Backup restored", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Invalid backup file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        bgExecutor.shutdownNow()
    }

    private fun preloadAppsAsync() {
        bgExecutor.execute {
            val pm = packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val apps = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
                .map { info ->
                    InstalledApp(
                        label = info.loadLabel(pm).toString(),
                        packageName = info.activityInfo.packageName
                    )
                }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase() }
            mainHandler.post {
                cachedApps = apps
                onAppsLoadedCallback?.invoke(apps)
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

    private fun roundedBg(fillColor: Int, radiusDp: Int, strokeColor: Int = 0, strokeDp: Int = 0): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeColor != 0 && strokeDp > 0) {
                setStroke(dp(strokeDp), strokeColor)
            }
        }
    }

    private fun buildRootLayout() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colorBlack)
            fitsSystemWindows = true
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(12))
        }
        headerTitle = TextView(this).apply {
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        statusPill = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        header.addView(headerTitle)
        header.addView(statusPill)
        root.addView(header)

        // Content area
        contentContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        root.addView(contentContainer)

        // Bottom Nav Bar
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#0A0D12"))
            setPadding(dp(8), dp(8), dp(8), dp(10))
        }
        val labels = listOf("Edges", "Pie", "Sliders", "Global")
        navButtons.clear()
        labels.forEachIndexed { idx, title ->
            val btn = TextView(this).apply {
                text = title
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(10), dp(8), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    navTab = idx
                    renderTab()
                }
            }
            navButtons.add(btn)
            bottomBar.addView(btn)
        }
        root.addView(bottomBar)
        setContentView(root)
        updateStatusPill()
    }

    private fun updateStatusPill() {
        val active = EdgeAccessibilityService.isRunning()
        statusPill.text = if (active) "● Active" else "Enable Service"
        statusPill.setTextColor(if (active) colorGreen else colorRed)
        statusPill.background = roundedBg(
            fillColor = if (active) Color.parseColor("#0E291A") else Color.parseColor("#3B1518"),
            radiusDp = 50,
            strokeColor = if (active) Color.parseColor("#22C55E") else Color.parseColor("#EF4444"),
            strokeDp = 1
        )
    }

    private fun renderTab() {
        headerTitle.text = when (navTab) {
            1 -> "Pie Menu Designer"
            2 -> "Edge Sliders"
            3 -> "Global Settings"
            else -> "EdgeFlow Pro $appVersionName"
        }
        navButtons.forEachIndexed { idx, btn ->
            val sel = idx == navTab
            btn.setTextColor(if (sel) colorBlue else colorMuted)
            btn.typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            btn.background = if (sel) roundedBg(colorBlueDim, 50) else null
        }

        contentContainer.removeAllViews()
        val scroll = ScrollView(this).apply {
            isFillViewport = true
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(20))
        }
        when (navTab) {
            0 -> buildEdgesTab(body)
            1 -> buildPieTab(body)
            2 -> buildSlidersTab(body)
            3 -> buildGlobalTab(body)
        }
        scroll.addView(body)
        contentContainer.addView(scroll)
    }


    private fun populateCursorOffsetContent(card: LinearLayout, cfg: AppConfig) {

        var curX = cfg.cursorOffsetXdp
        var curY = cfg.cursorOffsetYdp

        lateinit var xValView: TextView
        lateinit var yValView: TextView
        lateinit var xSeek: SeekBar
        lateinit var ySeek: SeekBar
        lateinit var previewView: CursorOffsetPreviewView
        val presetViews = mutableListOf<Triple<TextView, Int, Int>>()

        fun updatePresetHighlight() {
            presetViews.forEach { (tv, px, py) ->
                val sel = (curX == px && curY == py)
                tv.setTextColor(if (sel) Color.BLACK else colorMuted)
                tv.background = roundedBg(
                    if (sel) Color.rgb(34, 211, 238) else colorPill,
                    50,
                    if (sel) Color.rgb(34, 211, 238) else colorBorder,
                    1
                )
            }
        }

        fun applyOffset(nx: Int, ny: Int, save: Boolean, fromSeek: Boolean = false) {
            curX = nx.coerceIn(-180, 180)
            curY = ny.coerceIn(-220, 120)
            xValView.text = "${curX}dp"
            yValView.text = "${curY}dp"
            if (!fromSeek) {
                xSeek.progress = curX + 180
                ySeek.progress = curY + 220
            }
            previewView.setOffsetDp(curX, curY)
            updatePresetHighlight()
            if (save) {
                repository.updateConfig { it.copy(cursorOffsetXdp = curX, cursorOffsetYdp = curY) }
            }
        }

        previewView = CursorOffsetPreviewView(this, curX, curY) { nx, ny, isUp ->
            applyOffset(nx, ny, save = isUp)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(175)
            ).apply { bottomMargin = dp(12) }
        }
        card.addView(previewView)

        val presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(12))
        }
        val presets = listOf(
            Triple("Left", -80, 0),
            Triple("Up-Left", -70, -70),
            Triple("Above", 0, -110),
            Triple("Right", 80, 0)
        )
        presets.forEachIndexed { idx, (label, px, py) ->
            val tv = TextView(this).apply {
                text = label
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(7), dp(8), dp(7))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = dp(6)
                }
                setOnClickListener {
                    applyOffset(px, py, save = true)
                }
            }
            presetViews.add(Triple(tv, px, py))
            presetRow.addView(tv)
        }
        card.addView(presetRow)

        val xHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        xHeader.addView(TextView(this).apply {
            text = "Horizontal Offset (Left / Right)"
            textSize = 13f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        xValView = TextView(this).apply {
            text = "${curX}dp"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorBlue)
        }
        xHeader.addView(xValView)
        card.addView(xHeader)

        xSeek = SeekBar(this).apply {
            max = 360
            progress = (curX + 180).coerceIn(0, 360)
            setPadding(dp(4), dp(6), dp(4), dp(12))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) applyOffset(p - 180, curY, save = false, fromSeek = true)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    repository.updateConfig { it.copy(cursorOffsetXdp = curX, cursorOffsetYdp = curY) }
                }
            })
        }
        card.addView(xSeek)

        val yHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        yHeader.addView(TextView(this).apply {
            text = "Vertical Offset (Up / Down)"
            textSize = 13f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        yValView = TextView(this).apply {
            text = "${curY}dp"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorBlue)
        }
        yHeader.addView(yValView)
        card.addView(yHeader)

        ySeek = SeekBar(this).apply {
            max = 340
            progress = (curY + 220).coerceIn(0, 340)
            setPadding(dp(4), dp(6), dp(4), dp(8))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) applyOffset(curX, p - 220, save = false, fromSeek = true)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    repository.updateConfig { it.copy(cursorOffsetXdp = curX, cursorOffsetYdp = curY) }
                }
            })
        }
        card.addView(ySeek)

        val resetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        resetRow.addView(TextView(this).apply {
            text = "Reset"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(34, 211, 238))
            setPadding(dp(10), dp(6), dp(4), dp(2))
            setOnClickListener { applyOffset(-80, 0, save = true) }
        })
        card.addView(resetRow)

        updatePresetHighlight()
    }

    @SuppressLint("ViewConstructor")
    private class CursorOffsetPreviewView(
        context: Context,
        private var offsetXdp: Int,
        private var offsetYdp: Int,
        private val onDragOffset: (Int, Int, Boolean) -> Unit
    ) : View(context) {
        private val d = resources.displayMetrics.density
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(12, 15, 22)
            style = Paint.Style.FILL
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(32, 39, 54)
            style = Paint.Style.STROKE
            strokeWidth = 1f * d
        }
        private val gridPaint = Paint().apply {
            color = Color.argb(45, 140, 165, 200)
            strokeWidth = 1f
        }
        private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 180, 210, 240)
            style = Paint.Style.STROKE
            strokeWidth = 1.4f * d
            pathEffect = DashPathEffect(floatArrayOf(5f * d, 5f * d), 0f)
        }
        private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(65, 86, 194, 255)
            style = Paint.Style.FILL
        }
        private val thumbRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(160, 86, 194, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1.8f * d
        }
        private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 28, 34, 46)
            style = Paint.Style.FILL
        }
        private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 11f * d
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(145, 165, 178, 200)
            textSize = 11f * d
            textAlign = Paint.Align.CENTER
        }
        private val outlinePaint = Paint().apply { color = Color.BLACK }
        private val fillPaint = Paint().apply { color = Color.rgb(34, 211, 238) }
        private val highlightPaint = Paint().apply { color = Color.WHITE }
        private val rect = RectF()
        private val pillRect = RectF()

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

        fun setOffsetDp(nx: Int, ny: Int) {
            offsetXdp = nx
            offsetYdp = ny
            invalidate()
        }

        private fun thumbCenter(): Pair<Float, Float> = (width * 0.62f) to (height * 0.54f)
        private fun previewScale(): Float = 0.55f

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val (tx, ty) = thumbCenter()
            val scale = previewScale() * d
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    val nx = ((event.x - tx) / scale).roundToInt().coerceIn(-180, 180)
                    val ny = ((event.y - ty) / scale).roundToInt().coerceIn(-220, 120)
                    onDragOffset(nx, ny, false)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    val nx = ((event.x - tx) / scale).roundToInt().coerceIn(-180, 180)
                    val ny = ((event.y - ty) / scale).roundToInt().coerceIn(-220, 120)
                    onDragOffset(nx, ny, true)
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        override fun onDraw(canvas: Canvas) {
            val r = 14f * d
            rect.set(1f, 1f, width - 1f, height - 1f)
            canvas.drawRoundRect(rect, r, r, bgPaint)
            canvas.drawRoundRect(rect, r, r, borderPaint)

            // Subtle grid
            for (i in 1..3) {
                val gx = width * (i / 4f)
                canvas.drawLine(gx, 8f * d, gx, height - 8f * d, gridPaint)
            }
            for (i in 1..2) {
                val gy = height * (i / 3f)
                canvas.drawLine(8f * d, gy, width - 8f * d, gy, gridPaint)
            }

            val (tx, ty) = thumbCenter()
            val scale = previewScale() * d
            val cx = (tx + offsetXdp * scale).coerceIn(14f * d, width - 24f * d)
            val cy = (ty + offsetYdp * scale).coerceIn(14f * d, height - 34f * d)

            canvas.drawLine(tx, ty, cx, cy, dashPaint)

            val thumbR = 22f * d
            canvas.drawCircle(tx, ty, thumbR, thumbPaint)
            canvas.drawCircle(tx, ty, thumbR, thumbRingPaint)

            val pxSize = (2.1f * d).coerceAtLeast(2.5f)
            for (row in sprite.indices) {
                val cols = sprite[row]
                val top = cy + row * pxSize
                for (col in cols.indices) {
                    val code = cols[col]
                    if (code == 0) continue
                    val p = when (code) {
                        1 -> outlinePaint
                        2 -> fillPaint
                        else -> highlightPaint
                    }
                    val left = cx + col * pxSize
                    canvas.drawRect(left, top, left + pxSize + 0.4f, top + pxSize + 0.4f, p)
                }
            }

            val label = "${offsetXdp}dp, ${offsetYdp}dp"
            val pillW = pillTextPaint.measureText(label) + 20f * d
            val pillH = 22f * d
            val px = (width / 2f)
            val py = 12f * d
            pillRect.set(px - pillW / 2f, py, px + pillW / 2f, py + pillH)
            canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillBgPaint)
            canvas.drawText(label, px, py + 15f * d, pillTextPaint)

            canvas.drawText("Drag cursor to place", width / 2f, height - 10f * d, hintPaint)
        }
    }

    private fun buildCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorCard, 20, colorBorder, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
    }

    private fun sectionTitle(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(8))
        }
    }

    private fun addSeekRow(
        parent: LinearLayout,
        label: String,
        minVal: Int,
        maxVal: Int,
        currentVal: Int,
        suffix: String,
        onStop: (() -> Unit)? = null,
        onChange: (Int) -> Unit
    ) {
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val lbl = TextView(this).apply {
            text = label
            textSize = 13f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val valView = TextView(this).apply {
            text = "$currentVal$suffix"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorBlue)
        }
        header.addView(lbl)
        header.addView(valView)
        parent.addView(header)

        val seek = SeekBar(this).apply {
            max = maxVal - minVal
            progress = (currentVal - minVal).coerceIn(0, max)
            setPadding(dp(4), dp(6), dp(4), dp(12))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = minVal + p
                    valView.text = "$v$suffix"
                    if (fromUser) onChange(v)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) { onStop?.invoke() }
            })
        }
        parent.addView(seek)
    }

    private fun addSwitchRow(
        parent: LinearLayout,
        label: String,
        checked: Boolean,
        onToggle: (Boolean) -> Unit
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val lbl = TextView(this).apply {
            text = label
            textSize = 14f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val thumbColors = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(Color.WHITE, Color.parseColor("#CBD5E1"))
        )
        val trackColors = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(colorBlue, Color.parseColor("#334155"))
        )
        val sw = Switch(this).apply {
            isChecked = checked
            thumbTintList = thumbColors
            trackTintList = trackColors
            setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        }
        row.addView(lbl)
        row.addView(sw)
        parent.addView(row)
    }

    private fun getAppIconDrawable(pkg: String?): Drawable? {
        if (pkg.isNullOrBlank()) return null
        return appIconCache[pkg] ?: runCatching {
            packageManager.getApplicationIcon(pkg).also { appIconCache[pkg] = it }
        }.getOrNull()
    }

    private fun symbolForAction(type: ActionType): String = when (type) {
        ActionType.BACK -> "←"
        ActionType.HOME -> "⌂"
        ActionType.RECENTS -> "▢"
        ActionType.PREVIOUS_APP -> "⇄"
        ActionType.NOTIFICATIONS -> "🔔"
        ActionType.QUICK_SETTINGS -> "⚙"
        ActionType.LOCK_SCREEN -> "🔒"
        ActionType.POWER_DIALOG -> "⏻"
        ActionType.SPLIT_SCREEN -> "◫"
        ActionType.TOGGLE_FLASHLIGHT -> "⚡"
        ActionType.TAKE_SCREENSHOT -> "📷"
        ActionType.TOGGLE_WIFI -> "📶"
        ActionType.TOGGLE_BLUETOOTH -> "ᛒ"
        ActionType.SET_MEDIA_VOLUME -> "🔊"
        ActionType.KILL_FOREGROUND_APP -> "✕"
        ActionType.APP_SEARCH -> "🔍"
        ActionType.SWITCH_KEYBOARD -> "⌨"
        ActionType.OPEN_EDGEFLOW -> "⚙"
        ActionType.OPEN_PIE_MENU -> "◔"
        ActionType.FOLDER -> "📁"
        ActionType.POINTER -> "↖"
        ActionType.LAUNCH_ACTIVITY -> "▤"
        ActionType.LAUNCH_SHORTCUT -> "★"
        ActionType.LAUNCH_APP -> "▶"
        ActionType.NONE -> "•"
    }

    private fun gestureLabelFor(side: EdgeSide, gesture: GestureType): String {
        return when (gesture) {
            GestureType.SWIPE_IN -> when (side) {
                EdgeSide.RIGHT -> "Swipe Left"
                EdgeSide.LEFT -> "Swipe Right"
                EdgeSide.BOTTOM -> "Swipe Up (Inward)"
            }
            GestureType.SWIPE_DOWN_IN -> when (side) {
                EdgeSide.RIGHT -> "Slide Down & Left"
                EdgeSide.LEFT -> "Slide Down & Right"
                EdgeSide.BOTTOM -> "Slide Down & In"
            }
            GestureType.SWIPE_UP_IN -> when (side) {
                EdgeSide.RIGHT -> "Slide Up & Left"
                EdgeSide.LEFT -> "Slide Up & Right"
                EdgeSide.BOTTOM -> "Slide Up & In"
            }
            GestureType.SWIPE_HOLD -> when (side) {
                EdgeSide.RIGHT -> "Swipe Left & Hold"
                EdgeSide.LEFT -> "Swipe Right & Hold"
                EdgeSide.BOTTOM -> "Swipe Up & Hold"
            }
            else -> gesture.displayName
        }
    }

    private fun buildEdgesTab(body: LinearLayout) {
        val cfg = repository.getConfig()
        val zone = cfg.zoneFor(selectedEdge)

        // Segmented Edge Switcher
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(colorCard, 50, colorBorder, 1)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        listOf(EdgeSide.RIGHT, EdgeSide.LEFT, EdgeSide.BOTTOM).forEach { side ->
            val active = side == selectedEdge
            val btn = TextView(this).apply {
                text = side.displayName.removeSuffix(" Edge")
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(if (active) colorBlue else colorMuted)
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                background = if (active) roundedBg(colorBlueDim, 50) else null
                setPadding(0, dp(10), 0, dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    selectedEdge = side
                    renderTab()
                }
            }
            seg.addView(btn)
        }
        body.addView(seg)

        body.addView(buildCollapsibleCard(
            sectionKey = "edges_zone",
            title = "${zone.side.displayName} Trigger Zone",
            summary = "${if (zone.enabled) "On" else "Off"} · ${zone.thicknessDp}dp"
        ) { zoneCard ->
            addSwitchRow(zoneCard, "Enable ${zone.side.displayName}", zone.enabled) { enabled ->
                repository.updateConfig { it.withZone(it.zoneFor(selectedEdge).copy(enabled = enabled)) }
            }
            val preview = EdgeZonePreviewView(this, zone).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(115)
                ).apply {
                    topMargin = dp(8)
                    bottomMargin = dp(10)
                }
            }
            zoneCard.addView(preview)

            addSeekRow(zoneCard, "Thickness", 10, 48, zone.thicknessDp, " dp") { v ->
                repository.updateConfig { c ->
                    val updated = c.zoneFor(selectedEdge).copy(thicknessDp = v)
                    preview.updateZone(updated)
                    c.withZone(updated)
                }
            }
            addSeekRow(zoneCard, "Length", 20, 100, zone.lengthPercent, "%") { v ->
                repository.updateConfig { c ->
                    val updated = c.zoneFor(selectedEdge).copy(lengthPercent = v)
                    preview.updateZone(updated)
                    c.withZone(updated)
                }
            }
            addSeekRow(zoneCard, "Position", 0, 100, zone.offsetPercent, "%") { v ->
                repository.updateConfig { c ->
                    val updated = c.zoneFor(selectedEdge).copy(offsetPercent = v)
                    preview.updateZone(updated)
                    c.withZone(updated)
                }
            }
            addSeekRow(zoneCard, "Handle Opacity", 0, 75, (zone.indicatorOpacity * 100).roundToInt(), "%") { v ->
                repository.updateConfig { c ->
                    val updated = c.zoneFor(selectedEdge).copy(indicatorOpacity = v / 100f)
                    preview.updateZone(updated)
                    c.withZone(updated)
                }
            }
            addSwitchRow(zoneCard, "Haptic Feedback", zone.hapticEnabled) { haptic ->
                repository.updateConfig { it.withZone(it.zoneFor(selectedEdge).copy(hapticEnabled = haptic)) }
            }
        })

        if (zone.gestures.values.any { it.type == ActionType.OPEN_PIE_MENU }) {
            val managePieBtn = TextView(this).apply {
                text = "Manage Pie Menu Items"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(colorBlue)
                background = roundedBg(colorCard, 50, colorBlue, 1)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
                setOnClickListener {
                    navTab = 1
                    renderTab()
                }
            }
            body.addView(managePieBtn)
        }

        val activeGesturesCount = zone.gestures.values.count { it.type != ActionType.NONE }
        body.addView(buildCollapsibleCard(
            sectionKey = "edges_gestures",
            title = "Swipe & Gesture Actions",
            summary = "$activeGesturesCount active"
        ) { gesturesCard ->
            orderedGestures.forEach { gesture ->
                val action = zone.gestures[gesture] ?: GestureAction(ActionType.NONE)
                val pill = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = roundedBg(colorPill, 50, colorBorder, 1)
                    setPadding(dp(16), dp(12), dp(16), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                    setOnClickListener {
                        showActionPickerDialog("${zone.side.displayName} • ${gestureLabelFor(zone.side, gesture)}") { chosen ->
                            repository.updateConfig { c ->
                                val z = c.zoneFor(selectedEdge)
                                val updatedMap = z.gestures.toMutableMap().apply { put(gesture, chosen) }
                                c.withZone(z.copy(gestures = updatedMap))
                            }
                            renderTab()
                        }
                    }
                }
                val gLabel = TextView(this).apply {
                    text = gestureLabelFor(zone.side, gesture)
                    textSize = 14f
                    setTextColor(Color.WHITE)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                val appIcon = getAppIconDrawable(action.packageName)
                if (appIcon != null) {
                    pill.addView(ImageView(this).apply {
                        setImageDrawable(appIcon)
                        layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { rightMargin = dp(8) }
                    })
                } else if (action.type != ActionType.NONE) {
                    pill.addView(TextView(this).apply {
                        text = symbolForAction(action.type)
                        textSize = 14f
                        setTextColor(colorBlue)
                        setPadding(0, 0, dp(8), 0)
                    })
                }
                val aLabel = TextView(this).apply {
                    text = action.summary()
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(if (action.type == ActionType.NONE) colorMuted else colorBlue)
                }
                pill.addView(gLabel)
                pill.addView(aLabel)
                gesturesCard.addView(pill)
            }
        })
    }

    private fun resizePieSlices(current: List<PieSliceItem>, targetCount: Int): List<PieSliceItem> {
        return if (targetCount < current.size) {
            current.take(targetCount)
        } else if (targetCount > current.size) {
            val defaults = EdgeZoneConfig.defaultPieSlices()
            val extra = (current.size until targetCount).map { idx ->
                defaults.getOrElse(idx) {
                    PieSliceItem(UUID.randomUUID().toString(), GestureAction(ActionType.NONE))
                }.copy(id = UUID.randomUUID().toString())
            }
            current + extra
        } else current
    }

    private fun buildPieTab(body: LinearLayout) {
        val cfg = repository.getConfig()
        val zone = cfg.zoneFor(selectedEdge)
        val slices = zone.pieSlices

        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(colorCard, 50, colorBorder, 1)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        listOf(EdgeSide.RIGHT, EdgeSide.LEFT, EdgeSide.BOTTOM).forEach { side ->
            val active = side == selectedEdge
            val btn = TextView(this).apply {
                text = side.displayName.removeSuffix(" Edge")
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(if (active) colorBlue else colorMuted)
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                background = if (active) roundedBg(colorBlueDim, 50) else null
                setPadding(0, dp(10), 0, dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    selectedEdge = side
                    renderTab()
                }
            }
            seg.addView(btn)
        }
        body.addView(seg)

        val previewCard = buildCard()
        previewCard.addView(sectionTitle("${zone.side.displayName} Pie (Tap a slice)"))
        val innerCountInit = zone.innerArcCount.coerceIn(1, slices.size.coerceAtLeast(1))
        val outerCountInit = (slices.size - innerCountInit).coerceAtLeast(0)

        var expandArcCountsNow: (() -> Unit)? = null

        val piePreview = InteractivePiePreviewView(this, slices, innerCountInit, cfg.pieScale, cfg.pieIconSizeScale, cfg.pieArcSpread, cfg.pieRingGapScale) { idx ->
            expandedGlobalSections.add("pie_size")
            expandArcCountsNow?.invoke()
            if (idx in slices.indices) {
                val target = slices[idx]
                showActionPickerDialog("${zone.side.displayName} • Edit Icon") { action ->
                    repository.updateConfig { c ->
                        val z = c.zoneFor(selectedEdge)
                        c.withZone(z.copy(pieSlices = z.pieSlices.map {
                            if (it.id == target.id) it.copy(action = action, customLabel = null) else it
                        }))
                    }
                    renderTab()
                }
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(280)
            )
        }
        previewCard.addView(piePreview)
        body.addView(previewCard)

        val sizeCollapsible = buildCollapsibleCard(
            sectionKey = "pie_size",
            title = "Arc Counts, Size & Labels",
            summary = "$innerCountInit inner / $outerCountInit outer"
        ) { sizeCard ->
            addSeekRow(sizeCard, "Inner Arc Icons", 1, 10, innerCountInit, " icons", onStop = { renderTab() }) { newInner ->
                repository.updateConfig { c ->
                    val z = c.zoneFor(selectedEdge)
                    val curOuter = (z.pieSlices.size - z.innerArcCount.coerceIn(1, z.pieSlices.size.coerceAtLeast(1))).coerceAtLeast(0)
                    val targetTotal = (newInner + curOuter).coerceIn(1, 22)
                    val updated = resizePieSlices(z.pieSlices, targetTotal)
                    piePreview.updateSlices(updated, newInner)
                    c.withZone(z.copy(pieSlices = updated, innerArcCount = newInner))
                }
            }
            addSeekRow(sizeCard, "Outer Arc Icons", 0, 12, outerCountInit, " icons", onStop = { renderTab() }) { newOuter ->
                repository.updateConfig { c ->
                    val z = c.zoneFor(selectedEdge)
                    val curInner = z.innerArcCount.coerceIn(1, 10)
                    val targetTotal = (curInner + newOuter).coerceIn(1, 22)
                    val updated = resizePieSlices(z.pieSlices, targetTotal)
                    piePreview.updateSlices(updated, curInner)
                    c.withZone(z.copy(pieSlices = updated, innerArcCount = curInner))
                }
            }
            addSeekRow(sizeCard, "Overall Scale", 75, 135, (cfg.pieScale * 100).roundToInt(), "%") { pct ->
                val scale = pct / 100f
                val cur = repository.getConfig()
                piePreview.updateAppearance(scale, cur.pieIconSizeScale, cur.pieArcSpread, cur.pieRingGapScale)
                repository.updateConfig { it.copy(pieScale = scale) }
            }
            addSeekRow(sizeCard, "Icon Size", 60, 140, (cfg.pieIconSizeScale * 100).roundToInt(), "%") { pct ->
                val iconScale = pct / 100f
                val cur = repository.getConfig()
                piePreview.updateAppearance(cur.pieScale, iconScale, cur.pieArcSpread, cur.pieRingGapScale)
                repository.updateConfig { it.copy(pieIconSizeScale = iconScale) }
            }
            addSeekRow(sizeCard, "Icon Closeness in Arc", 45, 125, (cfg.pieArcSpread * 100).roundToInt(), "%") { pct ->
                val spread = pct / 100f
                val cur = repository.getConfig()
                piePreview.updateAppearance(cur.pieScale, cur.pieIconSizeScale, spread, cur.pieRingGapScale)
                repository.updateConfig { it.copy(pieArcSpread = spread) }
            }
            addSeekRow(sizeCard, "Arc-to-Arc Distance", 50, 160, (cfg.pieRingGapScale * 100).roundToInt(), "%") { pct ->
                val gap = pct / 100f
                val cur = repository.getConfig()
                piePreview.updateAppearance(cur.pieScale, cur.pieIconSizeScale, cur.pieArcSpread, gap)
                repository.updateConfig { it.copy(pieRingGapScale = gap) }
            }
            addSeekRow(sizeCard, "Icon Touch Padding", 0, 20, cfg.pieTouchPaddingDp, " dp") { pad ->
                repository.updateConfig { it.copy(pieTouchPaddingDp = pad) }
            }
            addSeekRow(sizeCard, "Folder Open Delay", 50, 600, cfg.folderOpenDelayMs, " ms") { delayMs ->
                repository.updateConfig { it.copy(folderOpenDelayMs = delayMs) }
            }
            addSwitchRow(sizeCard, "Show Hover Label Pill", cfg.pieShowLabels) { show ->
                repository.updateConfig { it.copy(pieShowLabels = show) }
            }
        }
        expandArcCountsNow = {
            if (sizeCollapsible.childCount >= 2) {
                sizeCollapsible.getChildAt(1).visibility = View.VISIBLE
                val hdr = sizeCollapsible.getChildAt(0) as? LinearLayout
                (hdr?.getChildAt(2) as? TextView)?.text = "▾"
            }
        }
        body.addView(sizeCollapsible)

        val innerCount = zone.innerArcCount.coerceIn(1, slices.size.coerceAtLeast(1))
        val innerSlices = slices.take(innerCount)
        body.addView(buildCollapsibleCard(
            sectionKey = "pie_inner",
            title = "Inner Arc",
            summary = "${innerSlices.size} icons"
        ) { innerCard ->
            innerSlices.forEachIndexed { idx, slice ->
                innerCard.addView(buildPiePillRow(slice, idx, slices.size))
            }
        })

        val outerSlices = slices.drop(innerCount)
        body.addView(buildCollapsibleCard(
            sectionKey = "pie_outer",
            title = "Outer Arc",
            summary = "${outerSlices.size} icons"
        ) { outerCard ->
            val addRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, 0, 0, dp(8))
            }
            addRow.addView(TextView(this).apply {
                text = "+ Add"
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(colorBlack)
                background = roundedBg(if (slices.size < 22) colorBlue else colorBorder, 50)
                setPadding(dp(14), dp(6), dp(14), dp(6))
                isEnabled = slices.size < 22
                setOnClickListener {
                    showActionPickerDialog("${zone.side.displayName} • Add Pie Item") { action ->
                        if (action.type != ActionType.NONE) {
                            repository.updateConfig { c ->
                                val z = c.zoneFor(selectedEdge)
                                val next = PieSliceItem(UUID.randomUUID().toString(), action)
                                c.withZone(z.copy(pieSlices = (z.pieSlices + next).take(22)))
                            }
                            renderTab()
                        }
                    }
                }
            })
            outerCard.addView(addRow)
            outerSlices.forEachIndexed { offsetIdx, slice ->
                outerCard.addView(buildPiePillRow(slice, innerCount + offsetIdx, slices.size))
            }
        })
    }

    private fun buildPiePillRow(slice: PieSliceItem, index: Int, total: Int): View {
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg(colorPill, 50, colorBorder, 1)
            setPadding(dp(14), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }

        val appIcon = getAppIconDrawable(slice.action.packageName)
        if (appIcon != null) {
            pill.addView(ImageView(this).apply {
                setImageDrawable(appIcon)
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(10) }
            })
        } else {
            pill.addView(TextView(this).apply {
                text = symbolForAction(slice.action.type)
                textSize = 15f
                setTextColor(colorBlue)
                setPadding(0, 0, dp(10), 0)
            })
        }

        val labelView = TextView(this).apply {
            text = "${index + 1}. ${slice.displayLabel()}"
            textSize = 14f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                if (slice.action.type == ActionType.FOLDER) {
                    showFolderEditorDialog(slice.action) { updatedFolder ->
                        repository.updateConfig { c ->
                            val z = c.zoneFor(selectedEdge)
                            c.withZone(z.copy(pieSlices = z.pieSlices.map {
                                if (it.id == slice.id) it.copy(action = updatedFolder) else it
                            }))
                        }
                        renderTab()
                    }
                } else {
                    showRenameDialog(slice)
                }
            }
        }
        pill.addView(labelView)

        val moveUp = TextView(this).apply {
            text = "↑"
            textSize = 14f
            setTextColor(if (index > 0) colorBlue else colorMuted)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            isEnabled = index > 0
            setOnClickListener {
                repository.updateConfig { c ->
                    val z = c.zoneFor(selectedEdge)
                    val list = z.pieSlices.toMutableList()
                    if (index > 0) {
                        val tmp = list[index - 1]
                        list[index - 1] = list[index]
                        list[index] = tmp
                    }
                    c.withZone(z.copy(pieSlices = list))
                }
                renderTab()
            }
        }
        pill.addView(moveUp)

        val editBtn = TextView(this).apply {
            text = "Edit"
            textSize = 12f
            setTextColor(colorBlue)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener {
                showActionPickerDialog("Replace Pie Icon #${index + 1}") { chosen ->
                    repository.updateConfig { c ->
                        val z = c.zoneFor(selectedEdge)
                        c.withZone(z.copy(pieSlices = z.pieSlices.map {
                            if (it.id == slice.id) it.copy(action = chosen, customLabel = null) else it
                        }))
                    }
                    renderTab()
                }
            }
        }
        pill.addView(editBtn)

        val delBtn = TextView(this).apply {
            text = "✕"
            textSize = 14f
            setTextColor(if (total > 1) colorRed else colorMuted)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            isEnabled = total > 1
            setOnClickListener {
                showConfirmRemovePieSliceDialog(slice)
            }
        }
        pill.addView(delBtn)
        return pill
    }

    private fun buildSlidersTab(body: LinearLayout) {
        val cfg = repository.getConfig()
        if (!Settings.System.canWrite(this)) {
            val permCard = buildCard()
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(TextView(this).apply {
                text = "Brightness slider needs Modify System Settings permission."
                textSize = 13f
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(this).apply {
                text = "Grant"
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(colorBlack)
                background = roundedBg(colorBlue, 50)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener {
                    startActivity(
                        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
                    )
                }
            })
            permCard.addView(row)
            body.addView(permCard)
        }

        listOf(EdgeSide.RIGHT, EdgeSide.LEFT, EdgeSide.BOTTOM).forEach { side ->
            val zone = cfg.zoneFor(side)
            body.addView(buildCollapsibleCard(
                sectionKey = "sliders_${side.name}",
                title = "${side.displayName} Slide Control",
                summary = zone.sliderMode.displayName
            ) { card ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                SliderMode.entries.forEachIndexed { idx, mode ->
                    val sel = zone.sliderMode == mode
                    val chip = TextView(this).apply {
                        text = mode.displayName
                        textSize = 12f
                        gravity = Gravity.CENTER
                        setTextColor(if (sel) colorBlue else colorMuted)
                        background = roundedBg(if (sel) colorBlueDim else colorPill, 50, colorBorder, 1)
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (idx > 0) leftMargin = dp(6)
                        }
                        setOnClickListener {
                            repository.updateConfig { c -> c.withZone(c.zoneFor(side).copy(sliderMode = mode)) }
                            renderTab()
                        }
                    }
                    row.addView(chip)
                }
                card.addView(row)
            })
        }

        body.addView(buildCollapsibleCard(
            sectionKey = "sliders_sensitivity",
            title = "Edge Slider Sensitivity",
            summary = "${(cfg.sliderSensitivity * 100).roundToInt()}%"
        ) { sensCard ->
            addSeekRow(sensCard, "Sensitivity", 50, 200, (cfg.sliderSensitivity * 100).roundToInt(), "%") { v ->
                repository.updateConfig { it.copy(sliderSensitivity = v / 100f) }
            }
        })
    }

    private fun buildCollapsibleCard(
        sectionKey: String,
        title: String,
        summary: String,
        buildContent: (LinearLayout) -> Unit
    ): LinearLayout {
        val card = buildCard()
        var isExpanded = sectionKey in expandedGlobalSections

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(2))
        }
        val titleTv = TextView(this).apply {
            text = title
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val pillTv = TextView(this).apply {
            text = summary
            textSize = 11.5f
            setTextColor(colorBlue)
            background = roundedBg(colorPill, 50, colorBorder, 1)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(8) }
        }
        val chevronTv = TextView(this).apply {
            text = if (isExpanded) "▾" else "▸"
            textSize = 16f
            setTextColor(colorMuted)
        }
        header.addView(titleTv)
        header.addView(pillTv)
        header.addView(chevronTv)
        card.addView(header)

        val contentBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
            visibility = if (isExpanded) View.VISIBLE else View.GONE
        }
        buildContent(contentBox)
        card.addView(contentBox)

        header.setOnClickListener {
            isExpanded = !isExpanded
            if (isExpanded) expandedGlobalSections.add(sectionKey)
            else expandedGlobalSections.remove(sectionKey)
            contentBox.visibility = if (isExpanded) View.VISIBLE else View.GONE
            chevronTv.text = if (isExpanded) "▾" else "▸"
        }
        return card
    }

    private fun buildGlobalTab(body: LinearLayout) {
        val cfg = repository.getConfig()

        body.addView(buildCollapsibleCard(
            sectionKey = "icon_style",
            title = "Icon Style & Visuals",
            summary = if (cfg.pieUse8BitIcons) "8-Bit" else "Default"
        ) { c ->
            addSwitchRow(c, "8-Bit System Icons", cfg.pieUse8BitIcons) { use8Bit ->
                repository.updateConfig { it.copy(pieUse8BitIcons = use8Bit) }
                renderTab()
            }
            addSwitchRow(c, "Hide Trigger Zones", cfg.hideTriggerZones) { hide ->
                repository.updateConfig { it.copy(hideTriggerZones = hide) }
            }
        })

        body.addView(buildCollapsibleCard(
            sectionKey = "behavior",
            title = "Behavior & Search",
            summary = if (cfg.fuzzyAppSearch) "Fuzzy On" else "Fuzzy Off"
        ) { c ->
            addSwitchRow(c, "Fuzzy App Search", cfg.fuzzyAppSearch) { fuzzy ->
                repository.updateConfig { it.copy(fuzzyAppSearch = fuzzy) }
                renderTab()
            }
            addSwitchRow(c, "Flow Recents (Popup Box)", cfg.flowRecentsEnabled) { flow ->
                repository.updateConfig { it.copy(flowRecentsEnabled = flow) }
            }
            addSeekRow(c, "Swipe Distance Threshold", 16, 64, cfg.swipeThresholdDp, " dp") { v ->
                repository.updateConfig { it.copy(swipeThresholdDp = v) }
            }
            addSeekRow(c, "Long Press Delay", 200, 700, cfg.longPressMs, " ms") { v ->
                repository.updateConfig { it.copy(longPressMs = v) }
            }
        })

        val modeLabel = if (cfg.cursorMode == CursorMode.RELEASE_TAP) "Mode 1" else "Mode 2"
        val secStr = String.format("%.1fs", cfg.cursorTimeoutMs / 1000f)
        body.addView(buildCollapsibleCard(
            sectionKey = "pointer",
            title = "One-Handed Pointer",
            summary = "$modeLabel · $secStr"
        ) { c ->
            val modeRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, dp(10))
            }
            CursorMode.entries.forEachIndexed { idx, cMode ->
                val sel = cfg.cursorMode == cMode
                modeRow.addView(TextView(this).apply {
                    text = cMode.displayName
                    textSize = 11.5f
                    gravity = Gravity.CENTER
                    setTextColor(if (sel) colorBlue else colorMuted)
                    background = roundedBg(if (sel) colorBlueDim else colorPill, 50, if (sel) colorBlue else colorBorder, 1)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx > 0) leftMargin = dp(6)
                    }
                    setOnClickListener {
                        repository.updateConfig { it.copy(cursorMode = cMode) }
                        renderTab()
                    }
                })
            }
            c.addView(modeRow)
            addSeekRow(c, "Circle Timer", 10, 80, cfg.cursorTimeoutMs / 100, "00 ms") { tenths ->
                repository.updateConfig { it.copy(cursorTimeoutMs = tenths * 100) }
            }
            addSeekRow(c, "Cursor Size", 65, 180, (cfg.cursorSizeScale * 100).roundToInt(), "%") { pct ->
                repository.updateConfig { it.copy(cursorSizeScale = pct / 100f) }
            }
            addSeekRow(c, "Cursor Opacity", 30, 100, (cfg.cursorOpacity * 100).roundToInt(), "%") { pct ->
                repository.updateConfig { it.copy(cursorOpacity = pct / 100f) }
            }
            addSeekRow(c, "Cursor Speed", 10, 45, (cfg.cursorSpeed * 10).roundToInt(), "x/10") { v ->
                repository.updateConfig { it.copy(cursorSpeed = v / 10f) }
            }
        })

        body.addView(buildCollapsibleCard(
            sectionKey = "cursor_offset",
            title = "Cursor Spawn Offset",
            summary = "${cfg.cursorOffsetXdp}, ${cfg.cursorOffsetYdp}dp"
        ) { c ->
            populateCursorOffsetContent(c, cfg)
        })

        body.addView(buildCollapsibleCard(
            sectionKey = "backup",
            title = "Backup & Restore",
            summary = "JSON"
        ) { c ->
            val backupRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            backupRow.addView(TextView(this).apply {
                text = "Export Backup"
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(colorBlack)
                background = roundedBg(colorBlue, 50)
                setPadding(dp(12), dp(11), dp(12), dp(11))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = dp(6)
                }
                setOnClickListener {
                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/json"
                        putExtra(Intent.EXTRA_TITLE, "EdgeFlow-backup.json")
                    }
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, reqExportBackup)
                }
            })
            backupRow.addView(TextView(this).apply {
                text = "Restore Backup"
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(colorBlue)
                background = roundedBg(colorPill, 50, colorBlue, 1)
                setPadding(dp(12), dp(11), dp(12), dp(11))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    leftMargin = dp(6)
                }
                setOnClickListener {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, reqImportBackup)
                }
            })
            c.addView(backupRow)
        })

        val resetBtn = TextView(this).apply {
            text = "Reset All Settings to Defaults"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(colorRed)
            background = roundedBg(colorCard, 50, colorBorder, 1)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener {
                repository.resetToDefaults()
                renderTab()
            }
        }
        body.addView(resetBtn)
    }

    private fun showConfirmRemovePieSliceDialog(slice: PieSliceItem) {
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorCard, 22, colorBorder, 1)
            setPadding(dp(18), dp(18), dp(18), dp(16))
        }
        card.addView(TextView(this).apply {
            text = "Remove \"${slice.displayLabel()}\"?"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(6))
        })
        card.addView(TextView(this).apply {
            text = "This removes the item from your Pie Menu arc."
            textSize = 13f
            setTextColor(colorMuted)
            setPadding(0, 0, 0, dp(16))
        })
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        btnRow.addView(TextView(this).apply {
            text = "Cancel"
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorMuted)
            background = roundedBg(colorPill, 50, colorBorder, 1)
            setPadding(dp(16), dp(9), dp(16), dp(9))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(8) }
            setOnClickListener { dialog.dismiss() }
        })
        btnRow.addView(TextView(this).apply {
            text = "Remove"
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = roundedBg(colorRed, 50)
            setPadding(dp(16), dp(9), dp(16), dp(9))
            setOnClickListener {
                repository.updateConfig { c ->
                    val z = c.zoneFor(selectedEdge)
                    val nextList = z.pieSlices.filterNot { it.id == slice.id }
                    val nextInner = z.innerArcCount.coerceIn(1, nextList.size.coerceAtLeast(1))
                    c.withZone(z.copy(pieSlices = nextList, innerArcCount = nextInner))
                }
                dialog.dismiss()
                renderTab()
            }
        })
        card.addView(btnRow)
        dialog.setContentView(card)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.86).roundToInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun showRenameDialog(slice: PieSliceItem) {
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorCard, 20, colorBorder, 1)
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        card.addView(sectionTitle("Custom Slice Label"))
        val input = EditText(this).apply {
            setText(slice.customLabel ?: slice.displayLabel())
            setTextColor(Color.WHITE)
            setHintTextColor(colorMuted)
            hint = "Short label (blank for default)"
            background = roundedBg(colorPill, 14, colorBorder, 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            isSingleLine = true
        }
        card.addView(input)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(14), 0, 0)
        }
        actions.addView(TextView(this).apply {
            text = "Cancel"
            setTextColor(colorMuted)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { dialog.dismiss() }
        })
        actions.addView(TextView(this).apply {
            text = "Save"
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorBlue)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener {
                val label = input.text.toString().trim().take(14).ifBlank { null }
                repository.updateConfig { c ->
                    val z = c.zoneFor(selectedEdge)
                    c.withZone(z.copy(pieSlices = z.pieSlices.map {
                        if (it.id == slice.id) it.copy(customLabel = label) else it
                    }))
                }
                dialog.dismiss()
                renderTab()
            }
        })
        card.addView(actions)
        dialog.setContentView(card)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.88f).roundToInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun showActionPickerDialog(title: String, onSelect: (GestureAction) -> Unit) {
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorCard, 24, colorBorder, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(TextView(this).apply {
            text = title
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        topRow.addView(TextView(this).apply {
            text = "Clear"
            textSize = 13f
            setTextColor(colorRed)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener {
                dialog.dismiss()
                onSelect(GestureAction(ActionType.NONE))
            }
        })
        topRow.addView(TextView(this).apply {
            text = "Close"
            textSize = 13f
            setTextColor(colorMuted)
            setPadding(dp(10), dp(6), dp(6), dp(6))
            setOnClickListener { dialog.dismiss() }
        })
        root.addView(topRow)

        val searchInput = EditText(this).apply {
            hint = "Search actions or apps..."
            setTextColor(Color.WHITE)
            setHintTextColor(colorMuted)
            textSize = 14f
            background = roundedBg(colorPill, 50, colorBorder, 1)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(10)
            }
        }
        root.addView(searchInput)

        val modeBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(8))
        }
        fun modePill(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(colorBlue)
            background = roundedBg(colorBlueDim, 50, colorBlue, 1)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onClick() }
        }
        modeBar.addView(modePill("Shortcuts") {
            dialog.dismiss()
            showShortcutPickerDialog(onSelect)
        })
        modeBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(8), 1) })
        modeBar.addView(modePill("Activities") {
            dialog.dismiss()
            showActivityAppPickerDialog(onSelect)
        })
        root.addView(modeBar)

        val quickActions = ActionType.entries.filter {
            it != ActionType.LAUNCH_APP && it != ActionType.LAUNCH_ACTIVITY && it != ActionType.LAUNCH_SHORTCUT && it != ActionType.NONE
        }

        val listView = ListView(this).apply {
            divider = ColorDrawable(Color.TRANSPARENT)
            dividerHeight = dp(6)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.56f).roundToInt()
            )
        }

        val adapter = PickerAdapter(this, quickActions, cachedApps) { action ->
            dialog.dismiss()
            onSelect(action)
        }
        listView.adapter = adapter
        onAppsLoadedCallback = { apps -> adapter.updateApps(apps) }
        dialog.setOnDismissListener { onAppsLoadedCallback = null }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                adapter.filter(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        root.addView(listView)
        dialog.setContentView(root)
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92f).roundToInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialog.show()
    }

    private sealed class PickerRowItem {
        data class Header(val title: String) : PickerRowItem()
        data class ActionPair(val left: ActionType, val right: ActionType?) : PickerRowItem()
        data class AppRow(val app: InstalledApp) : PickerRowItem()
    }

    private inner class PickerAdapter(
        private val ctx: Context,
        private val allActions: List<ActionType>,
        private var allApps: List<InstalledApp>,
        private val onPick: (GestureAction) -> Unit
    ) : BaseAdapter() {
        private var lastQuery = ""
        fun updateApps(apps: List<InstalledApp>) {
            allApps = apps
            filter(lastQuery)
        }

        private val rows = mutableListOf<PickerRowItem>()

        init {
            filter("")
        }

        fun filter(query: String) {
            lastQuery = query
            rows.clear()
            val q = query.trim()
            val matchedActions = if (q.isEmpty()) allActions else allActions.filter {
                it.displayName.contains(q, ignoreCase = true)
            }
            if (matchedActions.isNotEmpty()) {
                rows.add(PickerRowItem.Header("Quick Actions"))
                matchedActions.chunked(2).forEach { pair ->
                    rows.add(PickerRowItem.ActionPair(pair[0], pair.getOrNull(1)))
                }
            }
            val matchedApps = if (q.isEmpty()) allApps else allApps.filter {
                it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
            }
            if (matchedApps.isNotEmpty()) {
                rows.add(PickerRowItem.Header("Installed Apps"))
                matchedApps.forEach { rows.add(PickerRowItem.AppRow(it)) }
            }
            notifyDataSetChanged()
        }

        override fun getCount(): Int = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            return when (val item = rows[position]) {
                is PickerRowItem.Header -> TextView(ctx).apply {
                    text = item.title
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(colorBlue)
                    setPadding(dp(4), dp(8), dp(4), dp(2))
                }
                is PickerRowItem.ActionPair -> LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    fun pill(type: ActionType): TextView = TextView(ctx).apply {
                        text = "${symbolForAction(type)}  ${type.displayName}"
                        textSize = 12f
                        setTextColor(Color.WHITE)
                        gravity = Gravity.CENTER
                        background = roundedBg(colorPill, 50, colorBlue, 1)
                        setPadding(dp(8), dp(10), dp(8), dp(10))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        setOnClickListener {
                            when (type) {
                                ActionType.SET_MEDIA_VOLUME -> showVolumePickerDialog(onPick)
                                ActionType.FOLDER -> showFolderEditorDialog(null, onPick)
                                ActionType.LAUNCH_ACTIVITY -> showActivityAppPickerDialog(onPick)
                                ActionType.LAUNCH_SHORTCUT -> showShortcutPickerDialog(onPick)
                                else -> onPick(GestureAction(type = type))
                            }
                        }
                    }
                    addView(pill(item.left))
                    addView(View(ctx).apply { layoutParams = LinearLayout.LayoutParams(dp(8), 1) })
                    if (item.right != null) {
                        addView(pill(item.right))
                    } else {
                        addView(View(ctx).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
                    }
                }
                is PickerRowItem.AppRow -> LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                    setOnClickListener {
                        onPick(
                            GestureAction(
                                type = ActionType.LAUNCH_APP,
                                packageName = item.app.packageName,
                                appLabel = item.app.label
                            )
                        )
                    }
                    val iconView = ImageView(ctx).apply {
                        val icon = getAppIconDrawable(item.app.packageName)
                        if (icon != null) setImageDrawable(icon)
                        layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                    }
                    val infoCol = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(12), 0, 0, 0)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    infoCol.addView(TextView(ctx).apply {
                        text = item.app.label
                        textSize = 14f
                        setTextColor(Color.WHITE)
                        maxLines = 1
                    })
                    infoCol.addView(TextView(ctx).apply {
                        text = item.app.packageName
                        textSize = 11f
                        setTextColor(colorMuted)
                        maxLines = 1
                    })
                    addView(iconView)
                    addView(infoCol)
                }
            }
        }
    }

    private fun showFolderEditorDialog(existing: GestureAction?, onSave: (GestureAction) -> Unit) {
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
                val items = (existing?.folderItems ?: emptyList()).toMutableList()
        var folderName = existing?.appLabel ?: "Folder"
        var folderIconKey: String? = existing?.activityName
        var folderIconPkg: String? = existing?.packageName

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorCard, 22, colorBorder, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        root.addView(sectionTitle("Pie Folder Items (${items.size}/8)"))

        val nameInput = EditText(this).apply {
            setText(folderName)
            hint = "Folder name"
            setTextColor(Color.WHITE)
            setHintTextColor(colorMuted)
            background = roundedBg(colorPill, 14, colorBorder, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        root.addView(nameInput)

        val iconPresets = listOf(
            "folder" to "📁",
            "grid" to "⊞",
            "star" to "★",
            "media" to "▶",
            "tools" to "⚙",
            "chat" to "💬"
        )
        val iconBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        val iconChips = mutableListOf<Pair<String, TextView>>()
        fun refreshIconBar() {
            iconChips.forEach { (key, tv) ->
                val sel = folderIconPkg == null && (folderIconKey ?: "folder") == key
                tv.background = roundedBg(if (sel) colorBlueDim else colorPill, 50, if (sel) colorBlue else colorBorder, 1)
                tv.setTextColor(if (sel) colorBlue else Color.WHITE)
            }
        }
        iconPresets.forEach { (key, sym) ->
            val tv = TextView(this).apply {
                text = sym
                textSize = 15f
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(6), dp(8), dp(6))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = dp(4)
                }
                setOnClickListener {
                    folderIconPkg = null
                    folderIconKey = key
                    refreshIconBar()
                }
            }
            iconChips.add(key to tv)
            iconBar.addView(tv)
        }
        val appIconBtn = TextView(this).apply {
            text = "App"
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(if (folderIconPkg != null) colorBlue else colorMuted)
            background = roundedBg(if (folderIconPkg != null) colorBlueDim else colorPill, 50, colorBorder, 1)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener {
                showActionPickerDialog("Pick App Icon for Folder") { chosen ->
                    if (!chosen.packageName.isNullOrBlank()) {
                        folderIconPkg = chosen.packageName
                        folderIconKey = null
                        refreshIconBar()
                    }
                }
            }
        }
        iconBar.addView(appIconBtn)
        refreshIconBar()
        root.addView(iconBar)

        val listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.36f).roundToInt()
            )
            addView(listContainer)
        }
        root.addView(scroll)

        fun refreshList() {
            listContainer.removeAllViews()
            if (items.isEmpty()) {
                listContainer.addView(TextView(this).apply {
                    text = "Tap '+ Add Item' below to add apps or actions."
                    textSize = 13f
                    setTextColor(colorMuted)
                    setPadding(dp(4), dp(12), dp(4), dp(12))
                })
            } else {
                items.forEachIndexed { idx, item ->
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = roundedBg(colorPill, 50, colorBorder, 1)
                        setPadding(dp(12), dp(8), dp(8), dp(8))
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = dp(6) }
                    }
                    getAppIconDrawable(item.action.packageName)?.let { icon ->
                        row.addView(ImageView(this).apply {
                            setImageDrawable(icon)
                            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { rightMargin = dp(8) }
                        })
                    }
                    row.addView(TextView(this).apply {
                        text = item.displayLabel()
                        textSize = 13.5f
                        setTextColor(Color.WHITE)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    row.addView(TextView(this).apply {
                        text = "✕"
                        textSize = 14f
                        setTextColor(colorRed)
                        setPadding(dp(8), dp(4), dp(8), dp(4))
                        setOnClickListener {
                            items.removeAt(idx)
                            refreshList()
                        }
                    })
                    listContainer.addView(row)
                }
            }
        }
        refreshList()

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        btnRow.addView(TextView(this).apply {
            text = "+ Add Item"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorBlack)
            background = roundedBg(colorBlue, 50)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener {
                if (items.size < 8) {
                    showActionPickerDialog("Add to Folder") { chosen ->
                        if (chosen.type != ActionType.NONE && chosen.type != ActionType.FOLDER) {
                            items.add(PieSliceItem(UUID.randomUUID().toString(), chosen))
                            refreshList()
                        }
                    }
                }
            }
        })
        btnRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        btnRow.addView(TextView(this).apply {
            text = "Cancel"
            setTextColor(colorMuted)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener { dialog.dismiss() }
        })
        btnRow.addView(TextView(this).apply {
            text = "Save"
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorBlue)
            setPadding(dp(10), dp(8), dp(6), dp(8))
            setOnClickListener {
                folderName = nameInput.text.toString().trim().ifBlank { "Folder" }
                dialog.dismiss()
                onSave(
                    GestureAction(
                        type = ActionType.FOLDER,
                        packageName = folderIconPkg,
                        appLabel = folderName,
                        activityName = folderIconKey,
                        folderItems = items.toList()
                    )
                )
            }
        })
        root.addView(btnRow)
        dialog.setContentView(root)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.90f).roundToInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun showVolumePickerDialog(onPick: (GestureAction) -> Unit) {
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorCard, 20, colorBorder, 1)
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        card.addView(sectionTitle("Set Media Volume Level"))
        var selectedPct = 50
        addSeekRow(card, "Target Volume", 0, 100, 50, "%") { pct -> selectedPct = pct }

        val presets = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(12))
        }
        listOf(0, 25, 50, 75, 100).forEachIndexed { idx, p ->
            presets.addView(TextView(this).apply {
                text = if (p == 0) "Mute" else "$p%"
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(colorBlue)
                background = roundedBg(colorPill, 50, colorBorder, 1)
                setPadding(dp(6), dp(8), dp(6), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = dp(6)
                }
                setOnClickListener {
                    dialog.dismiss()
                    onPick(GestureAction(type = ActionType.SET_MEDIA_VOLUME, intValue = p))
                }
            })
        }
        card.addView(presets)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        actions.addView(TextView(this).apply {
            text = "Cancel"
            setTextColor(colorMuted)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { dialog.dismiss() }
        })
        actions.addView(TextView(this).apply {
            text = "Save"
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorBlue)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener {
                dialog.dismiss()
                onPick(GestureAction(type = ActionType.SET_MEDIA_VOLUME, intValue = selectedPct))
            }
        })
        card.addView(actions)
        dialog.setContentView(card)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.88f).roundToInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun showActivityAppPickerDialog(onPick: (GestureAction) -> Unit) {
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorCard, 22, colorBorder, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        root.addView(sectionTitle("Pick App for Activities"))
        val listView = ListView(this).apply {
            divider = ColorDrawable(Color.TRANSPARENT)
            dividerHeight = dp(4)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.52f).roundToInt()
            )
        }
        val apps = cachedApps
        listView.adapter = object : BaseAdapter() {
            override fun getCount() = apps.size
            override fun getItem(p: Int) = apps[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(pos: Int, cv: View?, parent: ViewGroup?): View {
                val app = apps[pos]
                return LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(6), dp(8), dp(6), dp(8))
                    setOnClickListener {
                        dialog.dismiss()
                        showExportedActivitiesDialog(app, onPick)
                    }
                    addView(ImageView(this@MainActivity).apply {
                        getAppIconDrawable(app.packageName)?.let { setImageDrawable(it) }
                        layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = app.label
                        textSize = 14f
                        setTextColor(Color.WHITE)
                        setPadding(dp(12), 0, 0, 0)
                    })
                }
            }
        }
        root.addView(listView)
        dialog.setContentView(root)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.90f).roundToInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun showExportedActivitiesDialog(app: InstalledApp, onPick: (GestureAction) -> Unit) {
        val pkgInfo = runCatching {
            packageManager.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES)
        }.getOrNull()
        val activities = pkgInfo?.activities?.filter { it.exported } ?: emptyList()

        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorCard, 22, colorBorder, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        root.addView(sectionTitle("${app.label} Activities (${activities.size})"))
        val listView = ListView(this).apply {
            divider = ColorDrawable(Color.TRANSPARENT)
            dividerHeight = dp(4)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.52f).roundToInt()
            )
        }
        listView.adapter = object : BaseAdapter() {
            override fun getCount() = activities.size
            override fun getItem(p: Int) = activities[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(pos: Int, cv: View?, parent: ViewGroup?): View {
                val info = activities[pos]
                val label = info.loadLabel(packageManager).toString().ifBlank { info.name.substringAfterLast('.') }
                return LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    background = roundedBg(colorPill, 14, colorBorder, 1)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    setOnClickListener {
                        dialog.dismiss()
                        onPick(
                            GestureAction(
                                type = ActionType.LAUNCH_ACTIVITY,
                                packageName = app.packageName,
                                appLabel = label,
                                activityName = info.name
                            )
                        )
                    }
                    addView(TextView(this@MainActivity).apply {
                        text = label
                        textSize = 14f
                        setTextColor(Color.WHITE)
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = info.name.substringAfterLast('.')
                        textSize = 11f
                        setTextColor(colorMuted)
                    })
                }
            }
        }
        root.addView(listView)
        dialog.setContentView(root)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.90f).roundToInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun showShortcutPickerDialog(onPick: (GestureAction) -> Unit) {
        val shortcutIntent = Intent(Intent.ACTION_CREATE_SHORTCUT)
        val resolveList = packageManager.queryIntentActivities(shortcutIntent, PackageManager.MATCH_ALL)
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }

        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorCard, 22, colorBorder, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        root.addView(sectionTitle("Create App Shortcut (${resolveList.size})"))
        val listView = ListView(this).apply {
            divider = ColorDrawable(Color.TRANSPARENT)
            dividerHeight = dp(4)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.52f).roundToInt()
            )
        }
        listView.adapter = object : BaseAdapter() {
            override fun getCount() = resolveList.size
            override fun getItem(p: Int) = resolveList[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(pos: Int, cv: View?, parent: ViewGroup?): View {
                val ri = resolveList[pos]
                val label = ri.loadLabel(packageManager).toString()
                val pkg = ri.activityInfo.packageName
                return LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(6), dp(8), dp(6), dp(8))
                    setOnClickListener {
                        dialog.dismiss()
                        pendingShortcutCallback = onPick
                        pendingShortcutAppLabel = label
                        pendingShortcutPkg = pkg
                        val launch = Intent(Intent.ACTION_CREATE_SHORTCUT).apply {
                            setClassName(pkg, ri.activityInfo.name)
                        }
                        @Suppress("DEPRECATION")
                        runCatching { startActivityForResult(launch, reqCreateShortcut) }
                    }
                    addView(ImageView(this@MainActivity).apply {
                        getAppIconDrawable(pkg)?.let { setImageDrawable(it) }
                        layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = label
                        textSize = 14f
                        setTextColor(Color.WHITE)
                        setPadding(dp(12), 0, 0, 0)
                    })
                }
            }
        }
        root.addView(listView)
        dialog.setContentView(root)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.90f).roundToInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private class EdgeZonePreviewView(
        context: Context,
        private var zone: EdgeZoneConfig
    ) : View(context) {
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#090C11") }
        private val phonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E2634")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val phoneRect = RectF()

        fun updateZone(newZone: EdgeZoneConfig) {
            zone = newZone
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            canvas.drawRoundRect(rect, 24f, 24f, bgPaint)

            val pw = height * 0.65f
            val ph = height * 0.82f
            val pl = (width - pw) / 2f
            val pt = (height - ph) / 2f
            phoneRect.set(pl, pt, pl + pw, pt + ph)
            canvas.drawRoundRect(phoneRect, 18f, 18f, phonePaint)

            if (!zone.enabled) return
            val alpha = ((zone.indicatorOpacity + 0.35f).coerceIn(0.35f, 1f) * 255).roundToInt()
            barPaint.color = Color.argb(alpha, 86, 194, 255)
            val thick = (zone.thicknessDp / 48f) * 14f + 5f

            when (zone.side) {
                EdgeSide.RIGHT -> {
                    val h = ph * (zone.lengthPercent / 100f)
                    val y = pt + (ph - h) * (zone.offsetPercent / 100f)
                    rect.set(pl + pw - thick, y, pl + pw, y + h)
                    canvas.drawRoundRect(rect, 6f, 6f, barPaint)
                }
                EdgeSide.LEFT -> {
                    val h = ph * (zone.lengthPercent / 100f)
                    val y = pt + (ph - h) * (zone.offsetPercent / 100f)
                    rect.set(pl, y, pl + thick, y + h)
                    canvas.drawRoundRect(rect, 6f, 6f, barPaint)
                }
                EdgeSide.BOTTOM -> {
                    val w = pw * (zone.lengthPercent / 100f)
                    val x = pl + (pw - w) * (zone.offsetPercent / 100f)
                    rect.set(x, pt + ph - thick, x + w, pt + ph)
                    canvas.drawRoundRect(rect, 6f, 6f, barPaint)
                }
            }
        }
    }

    private class InteractivePiePreviewView(
        context: Context,
        private var slices: List<PieSliceItem>,
        private var innerArcCount: Int,
        private var pieScale: Float,
        private var iconSizeScale: Float,
        private var arcSpread: Float,
        private var ringGapScale: Float,
        private val onSliceTap: (Int) -> Unit
    ) : View(context) {

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#090C11") }
        private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#232C3D") }
        private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1A2230") }
        private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#56C2FF") }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        private val hubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        private val textWhite = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = 10.5f * resources.displayMetrics.scaledDensity
        }
        private val textDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textAlign = Paint.Align.CENTER
            textSize = 10.5f * resources.displayMetrics.scaledDensity
            isFakeBoldText = true
        }
        private val rect = RectF()
        private var selectedIdx = if (slices.size > 4) 4 else 0

        fun updateAppearance(scale: Float, iconScale: Float, spread: Float, gap: Float) {
            pieScale = scale
            iconSizeScale = iconScale
            arcSpread = spread
            ringGapScale = gap
            invalidate()
        }

        fun updateSlices(newSlices: List<PieSliceItem>, newInner: Int = innerArcCount) {
            slices = newSlices
            innerArcCount = newInner
            if (selectedIdx >= slices.size) selectedIdx = slices.lastIndex
            invalidate()
        }

        private fun computeCenters(): Pair<FloatArray, FloatArray> {
            val n = slices.size
            val xs = FloatArray(n)
            val ys = FloatArray(n)
            if (n == 0) return xs to ys

            val cx = width - 24f
            val cy = height / 2f
            val scale = pieScale.coerceIn(0.75f, 1.35f)
            val gap = ringGapScale.coerceIn(0.50f, 1.60f)
            val unit = height / 520f
            val innerR = 112f * unit * scale
            val outerR = (innerR + 74f * unit * scale * gap).coerceAtMost(height * 0.44f)

            val innerCount = innerArcCount.coerceIn(1, n)
            val outerCount = (n - innerCount).coerceAtLeast(0)

            fun fillArc(startIdx: Int, count: Int, radius: Float, minDeg: Float, maxDeg: Float) {
                if (count <= 0) return
                if (count == 1) {
                    val rad = Math.toRadians(180.0)
                    xs[startIdx] = cx + (cos(rad) * radius).toFloat()
                    ys[startIdx] = cy + (sin(rad) * radius).toFloat()
                    return
                }
                val span = maxDeg - minDeg
                for (k in 0 until count) {
                    val deg = 90f + minDeg + (span * k / (count - 1).toFloat())
                    val rad = Math.toRadians(deg.toDouble())
                    xs[startIdx + k] = cx + (cos(rad) * radius).toFloat()
                    ys[startIdx + k] = cy + (sin(rad) * radius).toFloat()
                }
            }
            val innerHalf = 74f * arcSpread.coerceIn(0.45f, 1.25f)
            val outerHalf = (80f * arcSpread.coerceIn(0.45f, 1.25f)).coerceAtMost(86f)
            fillArc(0, innerCount, innerR, 90f - innerHalf, 90f + innerHalf)
            fillArc(innerCount, outerCount, outerR, 90f - outerHalf, 90f + outerHalf)
            return xs to ys
        }

        override fun onDraw(canvas: Canvas) {
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            canvas.drawRoundRect(rect, 24f, 24f, bgPaint)
            if (slices.isEmpty()) return

            val (xs, ys) = computeCenters()
            val badgeR = (31.4f * (height / 520f) * pieScale.coerceIn(0.75f, 1.35f) * iconSizeScale.coerceIn(0.60f, 1.40f)).coerceIn(12f, 48f)
            for (i in slices.indices) {
                val isNone = slices[i].action.type == ActionType.NONE
                val isSel = i == selectedIdx
                canvas.drawCircle(xs[i], ys[i], badgeR, if (isNone) innerPaint else selPaint)
                if (isNone || isSel) {
                    canvas.drawCircle(xs[i], ys[i], badgeR, strokePaint)
                }
                val lbl = if (isNone) "+" else slices[i].displayLabel().take(4)
                canvas.drawText(lbl, xs[i], ys[i] + 8f, if (isNone) textWhite else textDark)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_UP && slices.isNotEmpty()) {
                val (xs, ys) = computeCenters()
                var best = -1
                var bestD = height * 0.12f
                for (i in slices.indices) {
                    val d = hypot(event.x - xs[i], event.y - ys[i])
                    if (d < bestD) {
                        bestD = d
                        best = i
                    }
                }
                if (best >= 0) {
                    selectedIdx = best
                    invalidate()
                    onSliceTap(best)
                }
                return true
            }
            return event.actionMasked == MotionEvent.ACTION_DOWN
        }
    }
}
