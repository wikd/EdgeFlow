package com.edgeflow.gestures.ui

import android.Manifest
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
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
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
import com.edgeflow.gestures.model.EdgeSlot
import com.edgeflow.gestures.model.EdgeZoneConfig
import com.edgeflow.gestures.model.GestureAction
import com.edgeflow.gestures.model.GestureType
import com.edgeflow.gestures.model.PerAppOverride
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
    private var selectedSubSlot = EdgeSlot.MIDDLE
    private val expandedGlobalSections = mutableSetOf<String>()
    private var showingPerAppActions = false
    private var editingPieAppPkg: String? = null
    private var piePreviewVisible = true
    private var selectedPieSliceIndex = -1
    private var useDirectPieEditor = true
    private val appVersionName: String by lazy {
        runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "1.60"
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
        if (savedInstanceState != null) {
            navTab = savedInstanceState.getInt("navTab", 0).coerceIn(0, 3)
            savedInstanceState.getString("selectedEdge")?.let { name ->
                runCatching { EdgeSide.valueOf(name) }.getOrNull()?.let { selectedEdge = it }
            }
            savedInstanceState.getString("selectedSubSlot")?.let { name ->
                runCatching { EdgeSlot.valueOf(name) }.getOrNull()?.let { selectedSubSlot = it }
            }
            savedInstanceState.getStringArrayList("expandedSections")?.let { list ->
                expandedGlobalSections.clear()
                expandedGlobalSections.addAll(list)
            }
            showingPerAppActions = savedInstanceState.getBoolean("showingPerAppActions", false)
            editingPieAppPkg = savedInstanceState.getString("editingPieAppPkg")
            piePreviewVisible = savedInstanceState.getBoolean("piePreviewVisible", true)
            selectedPieSliceIndex = savedInstanceState.getInt("selectedPieSliceIndex", -1)
            useDirectPieEditor = savedInstanceState.getBoolean("useDirectPieEditor", true)
        }
        preloadAppsAsync()
        buildRootLayout()
        handleDeepLinkIntent(intent)
        renderTab()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("navTab", navTab)
        outState.putString("selectedEdge", selectedEdge.name)
        outState.putString("selectedSubSlot", selectedSubSlot.name)
        outState.putStringArrayList("expandedSections", ArrayList(expandedGlobalSections))
        outState.putBoolean("showingPerAppActions", showingPerAppActions)
        outState.putString("editingPieAppPkg", editingPieAppPkg)
        outState.putBoolean("piePreviewVisible", piePreviewVisible)
        outState.putInt("selectedPieSliceIndex", selectedPieSliceIndex)
        outState.putBoolean("useDirectPieEditor", useDirectPieEditor)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (editingPieAppPkg != null && navTab == 1) {
            editingPieAppPkg = null
            navTab = 3
            showingPerAppActions = true
            renderTab()
            return
        }
        if (showingPerAppActions && navTab == 3) {
            showingPerAppActions = false
            renderTab()
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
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
        val slotName = intent.getStringExtra("open_pie_slot")
        val editIdx = intent.getIntExtra("edit_pie_index", -1)
        intent.removeExtra("open_pie_edge")
        intent.removeExtra("open_pie_slot")
        intent.removeExtra("edit_pie_index")
        val slot = slotName?.let { runCatching { EdgeSlot.valueOf(it) }.getOrNull() } ?: EdgeSlot.MIDDLE
        runCatching { EdgeSide.valueOf(edgeName) }.getOrNull()?.let { side ->
            selectedEdge = side
            selectedSubSlot = slot
            navTab = 1
            if (editIdx >= 0) {
                mainHandler.post {
                    val z = repository.getConfig().zoneFor(selectedEdge)
                    val sub = z.subZoneFor(selectedSubSlot)
                    val target = sub.pieSlices.getOrNull(editIdx) ?: return@post
                    showActionPickerDialog("${z.side.displayName} • Choose Action") { action ->
                        repository.updateConfig { c ->
                            val curZ = c.zoneFor(selectedEdge)
                            val curSub = curZ.subZoneFor(selectedSubSlot)
                            val updatedSlices = curSub.pieSlices.map {
                                if (it.id == target.id) it.copy(action = action, customLabel = null) else it
                            }
                            c.withZone(curZ.withSubZone(selectedSubSlot, curSub.copy(pieSlices = updatedSlices)))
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
        if (cachedApps.isEmpty()) preloadAppsAsync()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            appIconCache.clear()
            cachedApps = emptyList()
        }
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
        val searchBtn = TextView(this).apply {
            text = "🔍"
            textSize = 14f
            gravity = Gravity.CENTER
            contentDescription = "Search settings"
            background = roundedBg(colorPill, 50, colorBorder, 1)
            minWidth = dp(40)
            minimumHeight = dp(36)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(8) }
            setOnClickListener { showSettingsSearchDialog() }
        }
        header.addView(headerTitle)
        header.addView(searchBtn)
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
        val labels = listOf("Edges", "Pie", "Pointer", "Settings")
        navButtons.clear()
        labels.forEachIndexed { idx, title ->
            val btn = TextView(this).apply {
                text = title
                textSize = 13f
                gravity = Gravity.CENTER
                minimumHeight = dp(48)
                setPadding(dp(8), dp(10), dp(8), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    navTab = idx
                    showingPerAppActions = false
                    editingPieAppPkg = null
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
        headerTitle.text = when {
            navTab == 1 -> "Pie Menu Designer"
            navTab == 2 -> "One-Handed Pointer"
            navTab == 3 && showingPerAppActions -> "Per-App Actions"
            navTab == 3 -> "Settings"
            else -> "EdgeFlow Pro $appVersionName"
        }
        navButtons.forEachIndexed { idx, btn ->
            val sel = idx == navTab
            btn.setTextColor(if (sel) colorBlue else colorMuted)
            btn.typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            btn.background = if (sel) roundedBg(colorBlueDim, 50) else null
        }

        contentContainer.removeAllViews()
        if (navTab == 1 && useDirectPieEditor) {
            val pieFrame = FrameLayout(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            val scroll = ScrollView(this).apply {
                isFillViewport = true
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            val scrollContent = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(4), dp(14), dp(24))
            }
            val topHeader = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            val pieOverlaySlot = FrameLayout(this).apply {
                setPadding(dp(14), 0, dp(14), 0)
                setBackgroundColor(colorBlack)
            }
            val pieSpacer = View(this)
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(8), 0, 0)
            }
            buildPieTab(topHeader, body, pieOverlaySlot)
            scrollContent.addView(topHeader)
            scrollContent.addView(pieSpacer)
            scrollContent.addView(body)
            scroll.addView(scrollContent)

            pieFrame.addView(scroll)
            pieFrame.addView(pieOverlaySlot, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            ))

            fun syncStickyPiePosition() {
                val targetH = pieOverlaySlot.height
                if (targetH > 0 && pieSpacer.layoutParams?.height != targetH) {
                    pieSpacer.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, targetH)
                }
                val topOffset = (topHeader.height - scroll.scrollY).coerceAtLeast(0)
                pieOverlaySlot.translationY = topOffset.toFloat()
            }
            scroll.viewTreeObserver.addOnScrollChangedListener { syncStickyPiePosition() }
            pieOverlaySlot.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncStickyPiePosition() }
            topHeader.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncStickyPiePosition() }
            pieFrame.post { syncStickyPiePosition() }

            contentContainer.addView(pieFrame)
        } else if (navTab == 1) {
            val pieRoot = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            val stickyHeader = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(4), dp(14), dp(4))
            }
            val stickyDivider = View(this).apply {
                setBackgroundColor(colorBorder)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
            }
            val scroll = ScrollView(this).apply {
                isFillViewport = true
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            }
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(8), dp(14), dp(24))
            }
            buildPieTab(stickyHeader, body, null)
            pieRoot.addView(stickyHeader)
            pieRoot.addView(stickyDivider)
            scroll.addView(body)
            pieRoot.addView(scroll)
            contentContainer.addView(pieRoot)
        } else {
            val scroll = ScrollView(this).apply {
                isFillViewport = true
            }
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(4), dp(14), dp(24))
            }
            when (navTab) {
                0 -> buildEdgesTab(body)
                2 -> buildPointerTab(body)
                3 -> if (showingPerAppActions) buildPerAppActionsPage(body) else buildSettingsTab(body)
            }
            scroll.addView(body)
            contentContainer.addView(scroll)
        }
    }


    private fun populateCursorOffsetContent(card: LinearLayout, cfg: AppConfig) {
        val edgeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(10))
        }
        EdgeSide.entries.forEachIndexed { idx, side ->
            val sel = selectedEdge == side
            edgeRow.addView(TextView(this).apply {
                text = side.displayName
                textSize = 12f
                gravity = Gravity.CENTER
                minimumHeight = dp(40)
                setTextColor(if (sel) colorBlue else colorMuted)
                typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                background = roundedBg(if (sel) colorBlueDim else colorPill, 12, if (sel) colorBlue else colorBorder, 1)
                setPadding(dp(8), dp(6), dp(8), dp(6))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = dp(6)
                }
                setOnClickListener {
                    selectedEdge = side
                    if (side == EdgeSide.BOTTOM) selectedSubSlot = EdgeSlot.MIDDLE
                    renderTab()
                }
            })
        }
        card.addView(edgeRow)

        val zone = cfg.zoneFor(selectedEdge)
        val activeSlot = if (selectedEdge != EdgeSide.BOTTOM && zone.multiZoneEnabled) {
            val slotRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, dp(10))
            }
            EdgeSlot.entries.forEachIndexed { idx, slot ->
                val sel = selectedSubSlot == slot
                slotRow.addView(TextView(this).apply {
                    text = "${slot.displayName} Pie"
                    textSize = 11.5f
                    gravity = Gravity.CENTER
                    minimumHeight = dp(36)
                    setTextColor(if (sel) colorBlue else colorMuted)
                    typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    background = roundedBg(if (sel) colorBlueDim else colorPill, 10, if (sel) colorBlue else colorBorder, 1)
                    setPadding(dp(6), dp(5), dp(6), dp(5))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx > 0) leftMargin = dp(6)
                    }
                    setOnClickListener {
                        selectedSubSlot = slot
                        renderTab()
                    }
                })
            }
            card.addView(slotRow)
            selectedSubSlot
        } else {
            EdgeSlot.MIDDLE
        }

        val effectiveZone = zone.effectiveZone(activeSlot)
        var curX = effectiveZone.cursorOffsetXdp
        var curY = effectiveZone.cursorOffsetYdp

        fun saveOffset(nx: Int, ny: Int) {
            repository.updateConfig { c ->
                val z = c.zoneFor(selectedEdge)
                val slotToSave = if (selectedEdge != EdgeSide.BOTTOM && z.multiZoneEnabled) selectedSubSlot else EdgeSlot.MIDDLE
                val sub = z.subZoneFor(slotToSave).copy(cursorOffsetXdp = nx, cursorOffsetYdp = ny)
                val updated = c.withZone(z.withSubZone(slotToSave, sub))
                if (selectedEdge == EdgeSide.RIGHT && slotToSave == EdgeSlot.MIDDLE) {
                    updated.copy(cursorOffsetXdp = nx, cursorOffsetYdp = ny)
                } else {
                    updated
                }
            }
        }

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
                saveOffset(curX, curY)
            }
        }

        previewView = CursorOffsetPreviewView(this, selectedEdge, curX, curY) { nx, ny, isUp ->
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
        val presets = when (selectedEdge) {
            EdgeSide.RIGHT -> listOf(
                Triple("Left", -80, 0),
                Triple("Up-Left", -70, -70),
                Triple("Above", 0, -110),
                Triple("Right", 80, 0)
            )
            EdgeSide.LEFT -> listOf(
                Triple("Right", 80, 0),
                Triple("Up-Right", 70, -70),
                Triple("Above", 0, -110),
                Triple("Left", -80, 0)
            )
            EdgeSide.BOTTOM -> listOf(
                Triple("Above", 0, -110),
                Triple("Up-Left", -70, -70),
                Triple("Up-Right", 70, -70),
                Triple("High", 0, -160)
            )
        }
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
                    saveOffset(curX, curY)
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
                    saveOffset(curX, curY)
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
        private val edgeSide: EdgeSide,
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

        private fun thumbCenter(): Pair<Float, Float> = when (edgeSide) {
            EdgeSide.RIGHT -> (width * 0.72f) to (height * 0.54f)
            EdgeSide.LEFT -> (width * 0.28f) to (height * 0.54f)
            EdgeSide.BOTTOM -> (width * 0.50f) to (height * 0.74f)
        }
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

            // Edge indicator bar showing which Pie/edge is active
            when (edgeSide) {
                EdgeSide.RIGHT -> {
                    pillRect.set(width - 6f * d, height * 0.28f, width - 2f * d, height * 0.72f)
                    canvas.drawRoundRect(pillRect, 2f * d, 2f * d, thumbRingPaint)
                }
                EdgeSide.LEFT -> {
                    pillRect.set(2f * d, height * 0.28f, 6f * d, height * 0.72f)
                    canvas.drawRoundRect(pillRect, 2f * d, 2f * d, thumbRingPaint)
                }
                EdgeSide.BOTTOM -> {
                    pillRect.set(width * 0.30f, height - 6f * d, width * 0.70f, height - 2f * d)
                    canvas.drawRoundRect(pillRect, 2f * d, 2f * d, thumbRingPaint)
                }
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
            background = roundedBg(colorCard, 16, colorBorder, 1)
            setPadding(dp(16), dp(14), dp(16), dp(14))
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

    private fun sectionOverline(text: String): TextView {
        return TextView(this).apply {
            this.text = text.uppercase()
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(colorBlue)
            setPadding(dp(4), dp(4), dp(4), dp(6))
        }
    }

    private fun addDivider(parent: LinearLayout) {
        parent.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#1E293B"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1)
            ).apply {
                topMargin = dp(6)
                bottomMargin = dp(6)
            }
        })
    }

    private fun buildEdgeSegmentedSwitcher(): LinearLayout {
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(Color.parseColor("#0D1117"), 14, colorBorder, 1)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        listOf(EdgeSide.RIGHT, EdgeSide.LEFT, EdgeSide.BOTTOM).forEach { side ->
            val active = side == selectedEdge
            seg.addView(TextView(this).apply {
                text = side.displayName.removeSuffix(" Edge")
                textSize = 14f
                gravity = Gravity.CENTER
                minimumHeight = dp(44)
                setTextColor(if (active) colorBlue else colorMuted)
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                background = if (active) roundedBg(Color.parseColor("#1D3549"), 10) else null
                setPadding(0, dp(8), 0, dp(8))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    selectedEdge = side
                    renderTab()
                }
            })
        }
        return seg
    }

    private fun addSeekRow(
        parent: LinearLayout,
        label: String,
        minVal: Int,
        maxVal: Int,
        currentVal: Int,
        suffix: String,
        subtitle: String? = null,
        enabled: Boolean = true,
        onStop: (() -> Unit)? = null,
        onChange: (Int) -> Unit
    ) {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            alpha = if (enabled) 1f else 0.45f
            setPadding(0, dp(4), 0, dp(4))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val lbl = TextView(this).apply {
            text = label
            textSize = 14f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val valView = TextView(this).apply {
            text = "$currentVal$suffix"
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorBlue)
            background = roundedBg(colorPill, 50, colorBorder, 1)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        header.addView(lbl)
        header.addView(valView)
        wrapper.addView(header)

        if (!subtitle.isNullOrBlank()) {
            wrapper.addView(TextView(this).apply {
                text = subtitle
                textSize = 12f
                setTextColor(colorMuted)
                setPadding(0, dp(2), 0, dp(2))
            })
        }

        val seek = SeekBar(this).apply {
            max = maxVal - minVal
            progress = (currentVal - minVal).coerceIn(0, max)
            isEnabled = enabled
            minimumHeight = dp(36)
            setPadding(dp(4), dp(6), dp(4), dp(8))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = minVal + p
                    valView.text = "$v$suffix"
                    if (fromUser) onChange(v)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) { repository.persistConfig(); onStop?.invoke() }
            })
        }
        wrapper.addView(seek)
        parent.addView(wrapper)
    }

    private fun addSwitchRow(
        parent: LinearLayout,
        label: String,
        checked: Boolean,
        subtitle: String? = null,
        enabled: Boolean = true,
        onToggle: (Boolean) -> Unit
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            alpha = if (enabled) 1f else 0.45f
            setPadding(0, dp(6), 0, dp(6))
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(12)
            }
        }
        textCol.addView(TextView(this).apply {
            text = label
            textSize = 14.5f
            setTextColor(Color.WHITE)
        })
        if (!subtitle.isNullOrBlank()) {
            textCol.addView(TextView(this).apply {
                text = subtitle
                textSize = 12f
                setTextColor(colorMuted)
                setPadding(0, dp(2), 0, 0)
            })
        }
        val sw = createHighContrastSwitch(checked, onToggle).apply {
            isEnabled = enabled
        }
        if (enabled) {
            row.setOnClickListener { sw.toggle() }
        }
        row.addView(textCol)
        row.addView(sw)
        parent.addView(row)
    }

    private fun createHighContrastSwitch(checked: Boolean, onToggle: (Boolean) -> Unit): Switch {
        val thumbColors = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(Color.WHITE, Color.parseColor("#CBD5E1"))
        )
        val trackColors = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(colorBlue, Color.parseColor("#334155"))
        )
        return Switch(this).apply {
            isChecked = checked
            thumbTintList = thumbColors
            trackTintList = trackColors
            setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        }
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
        ActionType.DISABLE_PIE_5S -> "⏸"
        ActionType.SCROLL_UP -> "↑"
        ActionType.SCROLL_DOWN -> "↓"
        ActionType.SCROLL_TOP -> "⤒"
        ActionType.SCROLL_BOTTOM -> "⤓"
        ActionType.CLIPBOARD_COPY -> "⧉"
        ActionType.CLIPBOARD_PASTE -> "📋"
        ActionType.CLIPBOARD_CUT -> "✂"
        ActionType.CLIPBOARD_SELECT_ALL -> "☑"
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
        val rootZone = cfg.zoneFor(selectedEdge)
        val isMultiCapable = selectedEdge != EdgeSide.BOTTOM
        val isMulti = isMultiCapable && rootZone.multiZoneEnabled
        val activeSlot = if (isMulti) selectedSubSlot else EdgeSlot.MIDDLE
        val activeSubZone = rootZone.subZoneFor(activeSlot)
        val slotPrefix = if (isMulti) "${activeSlot.displayName} • " else ""

        body.addView(buildEdgeSegmentedSwitcher())

        // Edge & Zone Card
        val configCard = buildCard()
        val hdrRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = rootZone.side.displayName
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        })
        titleCol.addView(TextView(this).apply {
            text = "${activeSubZone.thicknessDp}dp · ${if (isMulti) "3-Zone Active" else "Single Zone"}"
            textSize = 12f
            setTextColor(colorMuted)
        })
        hdrRow.addView(titleCol)

        if (isMultiCapable) {
            hdrRow.addView(TextView(this).apply {
                text = "3-Zone Split"
                textSize = 12.5f
                setTextColor(Color.WHITE)
                setPadding(0, 0, dp(8), 0)
            })
            hdrRow.addView(createHighContrastSwitch(rootZone.multiZoneEnabled) { multi ->
                repository.updateConfig { c ->
                    val z = c.zoneFor(selectedEdge)
                    val updated = if (multi && z.topSubZone == null && z.bottomSubZone == null) {
                        z.autoFitThreeZones()
                    } else {
                        z.copy(multiZoneEnabled = multi)
                    }
                    c.withZone(updated)
                }
                if (!multi) selectedSubSlot = EdgeSlot.MIDDLE
                renderTab()
            })
        }
        configCard.addView(hdrRow)

        if (isMulti) {
            val colRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, dp(12))
            }
            EdgeSlot.entries.forEachIndexed { idx, slot ->
                val selected = slot == activeSlot
                val sub = rootZone.subZoneFor(slot)
                val cardBg = if (selected) Color.rgb(14, 34, 46) else colorPill
                val strokeColor = if (selected) Color.rgb(34, 211, 238) else colorBorder
                val strokeW = if (selected) 2 else 1

                val mini = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    minimumHeight = dp(52)
                    background = roundedBg(cardBg, 14, strokeColor, strokeW)
                    setPadding(dp(8), dp(10), dp(8), dp(10))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx > 0) leftMargin = dp(8)
                    }
                    setOnClickListener {
                        selectedSubSlot = slot
                        renderTab()
                    }
                }
                val dotColor = when {
                    !sub.enabled -> colorMuted
                    selected -> Color.rgb(34, 211, 238)
                    else -> Color.rgb(34, 197, 94)
                }
                mini.addView(View(this).apply {
                    background = roundedBg(dotColor, 50)
                    layoutParams = LinearLayout.LayoutParams(dp(7), dp(7)).apply { bottomMargin = dp(6) }
                })
                mini.addView(TextView(this).apply {
                    text = slot.displayName
                    textSize = 13.5f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                })
                mini.addView(TextView(this).apply {
                    text = if (sub.enabled) "${sub.lengthPercent}%" else "Off"
                    textSize = 12f
                    setTextColor(if (selected) Color.rgb(34, 211, 238) else colorMuted)
                    setPadding(0, dp(2), 0, 0)
                })
                colRow.addView(mini)
            }
            configCard.addView(colRow)
        }

        configCard.addView(TextView(this).apply {
            text = "Edge Track"
            textSize = 12f
            setTextColor(colorMuted)
            setPadding(0, 0, 0, dp(4))
        })
        val edgeTrack = HorizontalEdgeTrackView(this, rootZone, activeSlot).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(42)
            ).apply { bottomMargin = dp(10) }
        }
        configCard.addView(edgeTrack)

        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
        }
        bottomRow.addView(createHighContrastSwitch(activeSubZone.enabled) { en ->
            repository.updateConfig { c ->
                val z = c.zoneFor(selectedEdge)
                val updated = z.withSubZone(activeSlot, z.subZoneFor(activeSlot).copy(enabled = en))
                edgeTrack.updateZone(updated, activeSlot)
                c.withZone(updated)
            }
            renderTab()
        })
        bottomRow.addView(TextView(this).apply {
            text = if (isMulti) "Enable ${activeSlot.displayName}" else "Enable Edge"
            textSize = 14f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(8)
            }
        })
        if (isMulti) {
            bottomRow.addView(TextView(this).apply {
                text = "Auto-Space"
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minimumHeight = dp(40)
                setTextColor(Color.WHITE)
                background = roundedBg(colorPill, 50, colorBorder, 1)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener {
                    repository.updateConfig { c ->
                        c.withZone(c.zoneFor(selectedEdge).autoFitThreeZones())
                    }
                    renderTab()
                }
            })
        }
        configCard.addView(bottomRow)
        body.addView(configCard)

        if (activeSubZone.gestures.values.any { it.type == ActionType.OPEN_PIE_MENU }) {
            val managePieBtn = TextView(this).apply {
                text = "Manage Pie Menu Items"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minimumHeight = dp(48)
                setTextColor(colorBlue)
                background = roundedBg(colorCard, 16, colorBlue, 1)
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

        body.addView(buildCollapsibleCard(
            sectionKey = "edges_zone",
            title = "${slotPrefix}Geometry & Feedback",
            summary = "${activeSubZone.thicknessDp}dp · ${activeSubZone.lengthPercent}%"
        ) { zoneCard ->
            val zoneEnabled = activeSubZone.enabled
            addSeekRow(zoneCard, "Thickness", 10, 48, activeSubZone.thicknessDp, " dp", enabled = zoneEnabled) { v ->
                repository.updateConfigInMemory { c ->
                    val z = c.zoneFor(selectedEdge)
                    val updated = z.withSubZone(activeSlot, z.subZoneFor(activeSlot).copy(thicknessDp = v))
                    edgeTrack.updateZone(updated, activeSlot)
                    c.withZone(updated)
                }
            }
            addSeekRow(zoneCard, "Length", 15, 100, activeSubZone.lengthPercent, "%", enabled = zoneEnabled) { v ->
                repository.updateConfigInMemory { c ->
                    val z = c.zoneFor(selectedEdge)
                    val updated = z.withSubZone(activeSlot, z.subZoneFor(activeSlot).copy(lengthPercent = v))
                    edgeTrack.updateZone(updated, activeSlot)
                    c.withZone(updated)
                }
            }
            addSeekRow(zoneCard, "Position", 0, 100, activeSubZone.offsetPercent, "%", enabled = zoneEnabled) { v ->
                repository.updateConfigInMemory { c ->
                    val z = c.zoneFor(selectedEdge)
                    val updated = z.withSubZone(activeSlot, z.subZoneFor(activeSlot).copy(offsetPercent = v))
                    edgeTrack.updateZone(updated, activeSlot)
                    c.withZone(updated)
                }
            }
            addSeekRow(
                zoneCard,
                "Handle Opacity",
                0,
                75,
                (activeSubZone.indicatorOpacity * 100).roundToInt(),
                "%",
                subtitle = if (cfg.hideTriggerZones) "Overridden while Hide Trigger Zones is active in Settings" else null,
                enabled = zoneEnabled && !cfg.hideTriggerZones
            ) { v ->
                repository.updateConfigInMemory { c ->
                    val z = c.zoneFor(selectedEdge)
                    val updated = z.withSubZone(activeSlot, z.subZoneFor(activeSlot).copy(indicatorOpacity = v / 100f))
                    edgeTrack.updateZone(updated, activeSlot)
                    c.withZone(updated)
                }
            }
            addDivider(zoneCard)
            addSwitchRow(zoneCard, "Haptic Feedback", activeSubZone.hapticEnabled, enabled = zoneEnabled) { haptic ->
                repository.updateConfig { c ->
                    val z = c.zoneFor(selectedEdge)
                    c.withZone(z.withSubZone(activeSlot, z.subZoneFor(activeSlot).copy(hapticEnabled = haptic)))
                }
            }
        })

        val activeGesturesCount = activeSubZone.gestures.values.count { it.type != ActionType.NONE }
        body.addView(buildCollapsibleCard(
            sectionKey = "edges_gestures",
            title = "${slotPrefix}Swipe & Gestures",
            summary = "$activeGesturesCount active"
        ) { gesturesCard ->
            val swipeGestures = orderedGestures.take(8)
            val tapGestures = orderedGestures.drop(8)

            fun addGestureGroup(groupTitle: String, items: List<GestureType>) {
                gesturesCard.addView(sectionOverline(groupTitle))
                items.forEach { gesture ->
                    val action = activeSubZone.gestures[gesture] ?: GestureAction(ActionType.NONE)
                    val pill = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = dp(50)
                        background = roundedBg(colorPill, 14, colorBorder, 1)
                        setPadding(dp(14), dp(10), dp(14), dp(10))
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = dp(8) }
                        setOnClickListener {
                            showActionPickerDialog("${rootZone.side.displayName} ${slotPrefix}• ${gestureLabelFor(rootZone.side, gesture)}") { chosen ->
                                repository.updateConfig { c ->
                                    val z = c.zoneFor(selectedEdge)
                                    val sub = z.subZoneFor(activeSlot)
                                    val updatedMap = sub.gestures.toMutableMap().apply { put(gesture, chosen) }
                                    c.withZone(z.withSubZone(activeSlot, sub.copy(gestures = updatedMap)))
                                }
                                renderTab()
                            }
                        }
                    }
                    val gLabel = TextView(this).apply {
                        text = gestureLabelFor(rootZone.side, gesture)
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
                    val chevron = TextView(this).apply {
                        text = "›"
                        textSize = 17f
                        setTextColor(colorMuted)
                        setPadding(dp(8), 0, 0, 0)
                    }
                    pill.addView(gLabel)
                    pill.addView(aLabel)
                    pill.addView(chevron)
                    gesturesCard.addView(pill)
                }
            }

            addGestureGroup("Swipes", swipeGestures)
            addGestureGroup("Taps & Holds", tapGestures)
        })

        // Absorbed Edge Slide Control
        body.addView(buildCollapsibleCard(
            sectionKey = "edges_slider",
            title = "${rootZone.side.displayName} Slide Control",
            summary = rootZone.sliderMode.displayName
        ) { sliderCard ->
            if (!Settings.System.canWrite(this)) {
                val permRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = roundedBg(Color.parseColor("#1D2636"), 12, colorBorder, 1)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(10) }
                }
                permRow.addView(TextView(this).apply {
                    text = "Brightness slider needs Modify System Settings permission."
                    textSize = 12.5f
                    setTextColor(Color.WHITE)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        rightMargin = dp(8)
                    }
                })
                permRow.addView(TextView(this).apply {
                    text = "Grant"
                    textSize = 12.5f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    minimumHeight = dp(36)
                    setTextColor(colorBlack)
                    background = roundedBg(colorBlue, 50)
                    setPadding(dp(14), dp(6), dp(14), dp(6))
                    setOnClickListener {
                        startActivity(
                            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
                        )
                    }
                })
                sliderCard.addView(permRow)
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            SliderMode.entries.forEachIndexed { idx, mode ->
                val sel = rootZone.sliderMode == mode
                row.addView(TextView(this).apply {
                    text = mode.displayName
                    textSize = 12f
                    gravity = Gravity.CENTER
                    minimumHeight = dp(44)
                    setTextColor(if (sel) colorBlue else colorMuted)
                    typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    background = roundedBg(if (sel) colorBlueDim else colorPill, 12, if (sel) colorBlue else colorBorder, 1)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx > 0) leftMargin = dp(6)
                    }
                    setOnClickListener {
                        repository.updateConfig { c -> c.withZone(c.zoneFor(selectedEdge).copy(sliderMode = mode)) }
                        renderTab()
                    }
                })
            }
            sliderCard.addView(row)
            sliderCard.addView(TextView(this).apply {
                text = "Slide along the ${rootZone.side.displayName.lowercase()} after swiping to adjust ${rootZone.sliderMode.displayName.lowercase()}. Sensitivity is in Settings."
                textSize = 12f
                setTextColor(colorMuted)
                setPadding(0, dp(8), 0, 0)
            })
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

    private fun updateActivePieSlices(
        slot: EdgeSlot,
        persist: Boolean = true,
        transform: (List<PieSliceItem>, Int) -> Pair<List<PieSliceItem>, Int>
    ) {
        val mutate: (AppConfig) -> AppConfig = { c ->
            val appPkg = editingPieAppPkg
            if (appPkg != null) {
                val ov = c.perAppOverrides[appPkg]
                if (ov != null) {
                    val curSlices = ov.pieSlices ?: c.zoneFor(selectedEdge).subZoneFor(slot).pieSlices.ifEmpty { EdgeZoneConfig.defaultPieSlices() }
                    val curInner = (ov.innerArcCount ?: c.zoneFor(selectedEdge).subZoneFor(slot).innerArcCount).coerceIn(1, curSlices.size.coerceAtLeast(1))
                    val (nextSlices, nextInner) = transform(curSlices, curInner)
                    c.copy(perAppOverrides = c.perAppOverrides + (appPkg to ov.copy(
                        pieSlices = nextSlices,
                        innerArcCount = nextInner.coerceIn(1, nextSlices.size.coerceAtLeast(1))
                    )))
                } else c
            } else {
                val z = c.zoneFor(selectedEdge)
                val sub = z.subZoneFor(slot)
                val curSlices = sub.pieSlices.ifEmpty { EdgeZoneConfig.defaultPieSlices() }
                val curInner = sub.innerArcCount.coerceIn(1, curSlices.size.coerceAtLeast(1))
                val (nextSlices, nextInner) = transform(curSlices, curInner)
                c.withZone(z.withSubZone(slot, sub.copy(
                    pieSlices = nextSlices,
                    innerArcCount = nextInner.coerceIn(1, nextSlices.size.coerceAtLeast(1))
                )))
            }
        }
        if (persist) repository.updateConfig(mutate) else repository.updateConfigInMemory(mutate)
    }

    private fun updateActivePieAppearance(
        slot: EdgeSlot,
        persist: Boolean = true,
        pieScale: Float? = null,
        iconSizeScale: Float? = null,
        arcSpread: Float? = null,
        ringGapScale: Float? = null,
        touchPaddingDp: Int? = null,
        folderOpenDelayMs: Int? = null,
        showLabels: Boolean? = null
    ) {
        val mutate: (AppConfig) -> AppConfig = { c ->
            val appPkg = editingPieAppPkg
            if (appPkg != null) {
                val ov = c.perAppOverrides[appPkg]
                if (ov != null) {
                    c.copy(perAppOverrides = c.perAppOverrides + (appPkg to ov.copy(
                        pieScale = pieScale ?: ov.pieScale,
                        pieIconSizeScale = iconSizeScale ?: ov.pieIconSizeScale,
                        pieArcSpread = arcSpread ?: ov.pieArcSpread,
                        pieRingGapScale = ringGapScale ?: ov.pieRingGapScale,
                        pieTouchPaddingDp = touchPaddingDp ?: ov.pieTouchPaddingDp,
                        folderOpenDelayMs = folderOpenDelayMs ?: ov.folderOpenDelayMs,
                        pieShowLabels = showLabels ?: ov.pieShowLabels
                    )))
                } else c
            } else {
                val z = c.zoneFor(selectedEdge)
                val sub = z.subZoneFor(slot)
                c.withZone(z.withSubZone(slot, sub.copy(
                    pieScale = pieScale ?: sub.pieScale,
                    pieIconSizeScale = iconSizeScale ?: sub.pieIconSizeScale,
                    pieArcSpread = arcSpread ?: sub.pieArcSpread,
                    pieRingGapScale = ringGapScale ?: sub.pieRingGapScale,
                    pieTouchPaddingDp = touchPaddingDp ?: sub.pieTouchPaddingDp,
                    folderOpenDelayMs = folderOpenDelayMs ?: sub.folderOpenDelayMs,
                    pieShowLabels = showLabels ?: sub.pieShowLabels
                )))
            }
        }
        if (persist) repository.updateConfig(mutate) else repository.updateConfigInMemory(mutate)
    }

    private fun buildPieTab(stickyHeader: LinearLayout, body: LinearLayout, pieOverlaySlot: FrameLayout? = null) {
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        modeRow.addView(TextView(this).apply {
            text = "Pie Editor"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorMuted)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val pillGroup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(colorPill, 12, colorBorder, 1)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        listOf(true to "Direct (B1-C)", false to "Classic").forEach { (isDirect, label) ->
            val active = useDirectPieEditor == isDirect
            pillGroup.addView(TextView(this).apply {
                text = label
                textSize = 11.5f
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                gravity = Gravity.CENTER
                minimumHeight = dp(32)
                setTextColor(if (active) Color.BLACK else colorMuted)
                background = if (active) roundedBg(Color.rgb(34, 211, 238), 9) else null
                setPadding(dp(10), dp(4), dp(10), dp(4))
                setOnClickListener {
                    if (useDirectPieEditor != isDirect) {
                        useDirectPieEditor = isDirect
                        selectedPieSliceIndex = -1
                        renderTab()
                    }
                }
            })
        }
        modeRow.addView(pillGroup)
        stickyHeader.addView(modeRow)

        if (useDirectPieEditor) {
            buildDirectPieTab(stickyHeader, body, pieOverlaySlot)
        } else {
            buildClassicPieTab(stickyHeader, body)
        }
    }

    private fun buildDirectPieTab(stickyHeader: LinearLayout, body: LinearLayout, pieOverlaySlot: FrameLayout? = null) {
        val cfg = repository.getConfig()
        val appOv = editingPieAppPkg?.let { cfg.perAppOverrides[it] }
        if (editingPieAppPkg != null && appOv == null) {
            editingPieAppPkg = null
        }

        val rootZone = cfg.zoneFor(selectedEdge)
        val isMulti = appOv == null && selectedEdge != EdgeSide.BOTTOM && rootZone.multiZoneEnabled
        val activeSlot = if (isMulti) selectedSubSlot else EdgeSlot.MIDDLE
        val activeSubZone = rootZone.subZoneFor(activeSlot)
        val slices = (appOv?.pieSlices ?: activeSubZone.pieSlices).ifEmpty { EdgeZoneConfig.defaultPieSlices() }
        val rawInnerCount = appOv?.innerArcCount ?: activeSubZone.innerArcCount
        var curPieScale = (appOv?.pieScale ?: activeSubZone.pieScale).coerceIn(0.75f, 1.35f)
        var curIconSizeScale = (appOv?.pieIconSizeScale ?: activeSubZone.pieIconSizeScale).coerceIn(0.60f, 1.40f)
        var curArcSpread = (appOv?.pieArcSpread ?: activeSubZone.pieArcSpread).coerceIn(0.45f, 1.25f)
        var curRingGapScale = (appOv?.pieRingGapScale ?: activeSubZone.pieRingGapScale).coerceIn(0.50f, 1.60f)
        var curTouchPaddingDp = (appOv?.pieTouchPaddingDp ?: activeSubZone.pieTouchPaddingDp).coerceIn(0, 24)
        var curFolderOpenDelayMs = (appOv?.folderOpenDelayMs ?: activeSubZone.folderOpenDelayMs).coerceIn(50, 600)
        var curShowLabels = appOv?.pieShowLabels ?: activeSubZone.pieShowLabels
        val slotPrefix = if (isMulti) "${activeSlot.displayName} • " else ""

        if (selectedPieSliceIndex >= slices.size) selectedPieSliceIndex = -1

        if (appOv != null) {
            val appName = appOv.appLabel ?: appOv.packageName
            val banner = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBg(Color.parseColor("#0E222E"), 16, Color.parseColor("#22D3EE"), 1)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            getAppIconDrawable(appOv.packageName)?.let { d ->
                banner.addView(ImageView(this).apply {
                    setImageDrawable(d)
                    layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply { rightMargin = dp(10) }
                })
            }
            val bCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) }
            }
            bCol.addView(TextView(this).apply {
                text = "Editing Pie for $appName (Beta)"
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
            })
            bCol.addView(TextView(this).apply {
                text = "Drag slices directly on the pie"
                textSize = 11f
                setTextColor(colorMuted)
            })
            banner.addView(bCol)
            banner.addView(TextView(this).apply {
                text = "Done"
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minimumHeight = dp(34)
                setTextColor(colorBlack)
                background = roundedBg(Color.parseColor("#22D3EE"), 50)
                setPadding(dp(12), dp(5), dp(12), dp(5))
                setOnClickListener {
                    editingPieAppPkg = null
                    navTab = 3
                    showingPerAppActions = true
                    renderTab()
                }
            })
            stickyHeader.addView(banner)
        } else {
            val edgeRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                background = roundedBg(colorPill, 12, colorBorder, 1)
                setPadding(dp(3), dp(3), dp(3), dp(3))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            EdgeSide.entries.forEach { side ->
                val sel = selectedEdge == side
                edgeRow.addView(TextView(this).apply {
                    text = side.displayName
                    textSize = 12f
                    gravity = Gravity.CENTER
                    minimumHeight = dp(34)
                    setTextColor(if (sel) Color.BLACK else colorMuted)
                    typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    background = if (sel) roundedBg(Color.rgb(34, 211, 238), 9) else null
                    setPadding(dp(6), dp(5), dp(6), dp(5))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        selectedEdge = side
                        selectedPieSliceIndex = -1
                        renderTab()
                    }
                })
            }
            stickyHeader.addView(edgeRow)

            if (isMulti) {
                val slotRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    background = roundedBg(colorPill, 12, colorBorder, 1)
                    setPadding(dp(3), dp(3), dp(3), dp(3))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                }
                EdgeSlot.entries.forEach { slot ->
                    val active = slot == activeSlot
                    slotRow.addView(TextView(this).apply {
                        text = "${slot.displayName} Pie"
                        textSize = 12f
                        gravity = Gravity.CENTER
                        minimumHeight = dp(34)
                        setTextColor(if (active) Color.BLACK else Color.WHITE)
                        typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                        background = if (active) roundedBg(Color.rgb(34, 211, 238), 9) else null
                        setPadding(0, dp(5), 0, dp(5))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        setOnClickListener {
                            selectedSubSlot = slot
                            selectedPieSliceIndex = -1
                            renderTab()
                        }
                    })
                }
                stickyHeader.addView(slotRow)
            }
        }

        val innerCount = rawInnerCount.coerceIn(1, slices.size.coerceAtLeast(1))
        val outerCount = (slices.size - innerCount).coerceAtLeast(0)

        // Full-Canvas Direct Pie Editor Container with Floating Corner Steppers
        val canvasFrame = FrameLayout(this).apply {
            background = roundedBg(Color.parseColor("#090C11"), 20, colorBorder, 1)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(340)
            ).apply { bottomMargin = dp(10) }
        }

        val liveStatsTv = TextView(this).apply {
            text = "Scale ${(curPieScale * 100).roundToInt()}% · Gap ${(curRingGapScale * 100).roundToInt()}%"
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(34, 211, 238))
        }

        val directView = DirectPieEditorView(
            context = this,
            edgeSide = selectedEdge,
            slices = slices,
            innerArcCount = innerCount,
            pieScale = curPieScale,
            iconSizeScale = curIconSizeScale,
            arcSpread = curArcSpread,
            ringGapScale = curRingGapScale,
            showLabels = curShowLabels,
            selectedIdx = selectedPieSliceIndex,
            iconLoader = { slice -> getAppIconDrawable(slice.action.packageName) },
            symbolProvider = { actionType -> symbolForAction(actionType) },
            onSelectSlice = { idx ->
                selectedPieSliceIndex = idx
                renderTab()
            },
            onSwapSlices = { fromIdx, toIdx ->
                updateActivePieSlices(activeSlot) { curSlices, curInner ->
                    val list = curSlices.toMutableList()
                    if (fromIdx in list.indices && toIdx in list.indices) {
                        val tmp = list[fromIdx]
                        list[fromIdx] = list[toIdx]
                        list[toIdx] = tmp
                    }
                    list to curInner
                }
                selectedPieSliceIndex = toIdx
                renderTab()
            },
            onMoveToRing = { fromIdx, moveToInner ->
                updateActivePieSlices(activeSlot) { curSlices, curInner ->
                    val list = curSlices.toMutableList()
                    if (fromIdx !in list.indices) return@updateActivePieSlices curSlices to curInner
                    if (moveToInner && fromIdx >= curInner && curInner < 10) {
                        val item = list.removeAt(fromIdx)
                        list.add(curInner, item)
                        selectedPieSliceIndex = curInner
                        list to (curInner + 1)
                    } else if (!moveToInner && fromIdx < curInner && curInner > 1) {
                        val item = list.removeAt(fromIdx)
                        val newInner = (curInner - 1).coerceAtLeast(1)
                        list.add(newInner, item)
                        selectedPieSliceIndex = newInner
                        list to newInner
                    } else {
                        curSlices to curInner
                    }
                }
                renderTab()
            },
            onRemoveSlice = { idx ->
                if (slices.size > 1 && idx in slices.indices) {
                    updateActivePieSlices(activeSlot) { curSlices, curInner ->
                        val list = curSlices.toMutableList()
                        list.removeAt(idx)
                        val nextInner = if (idx < curInner) (curInner - 1).coerceAtLeast(1) else curInner.coerceAtMost(list.size)
                        list to nextInner
                    }
                    selectedPieSliceIndex = -1
                    renderTab()
                }
            },
            onAddAtRing = { addToInner ->
                val title = if (addToInner) "Add to Inner Arc" else "Add to Outer Arc"
                showActionPickerDialog(title) { action ->
                    if (action.type != ActionType.NONE) {
                        updateActivePieSlices(activeSlot) { curSlices, curInner ->
                            val item = PieSliceItem(UUID.randomUUID().toString(), action)
                            if (addToInner && curInner < 10 && curSlices.size < 22) {
                                val list = curSlices.toMutableList()
                                list.add(curInner, item)
                                list to (curInner + 1)
                            } else if (curSlices.size < 22) {
                                (curSlices + item) to curInner
                            } else {
                                curSlices to curInner
                            }
                        }
                        renderTab()
                    }
                }
            },
            onAppearanceDrag = { newScale, newGap ->
                curPieScale = newScale
                curRingGapScale = newGap
                liveStatsTv.text = "Scale ${(newScale * 100).roundToInt()}% · Gap ${(newGap * 100).roundToInt()}%"
                updateActivePieAppearance(activeSlot, persist = false, pieScale = newScale, ringGapScale = newGap)
            },
            onAppearanceCommit = { newScale, newGap ->
                curPieScale = newScale
                curRingGapScale = newGap
                updateActivePieAppearance(activeSlot, persist = true, pieScale = newScale, ringGapScale = newGap)
                renderTab()
            }
        )
        canvasFrame.addView(directView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        // Corner Arc Steppers (opposite side of active edge)
        val cornerBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        fun stepperPill(label: String, count: Int, canDec: Boolean, canInc: Boolean, onDec: () -> Unit, onInc: () -> Unit): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBg(Color.argb(225, 16, 22, 34), 12, colorBorder, 1)
                setPadding(dp(8), dp(4), dp(6), dp(4))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
                addView(TextView(this@MainActivity).apply {
                    text = label
                    textSize = 11f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(colorMuted)
                    setPadding(0, 0, dp(6), 0)
                })
                addView(TextView(this@MainActivity).apply {
                    text = "−"
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(if (canDec) Color.WHITE else colorMuted)
                    background = roundedBg(colorPill, 8)
                    isEnabled = canDec
                    layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
                    setOnClickListener { onDec() }
                })
                addView(TextView(this@MainActivity).apply {
                    text = "$count"
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(Color.rgb(34, 211, 238))
                    layoutParams = LinearLayout.LayoutParams(dp(24), ViewGroup.LayoutParams.WRAP_CONTENT)
                })
                addView(TextView(this@MainActivity).apply {
                    text = "+"
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(if (canInc) Color.BLACK else colorMuted)
                    background = roundedBg(if (canInc) Color.rgb(34, 211, 238) else colorPill, 8)
                    isEnabled = canInc
                    layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
                    setOnClickListener { onInc() }
                })
            }
        }
        cornerBox.addView(stepperPill(
            "Inner",
            innerCount,
            canDec = innerCount > 1,
            canInc = innerCount < 10 && slices.size < 22,
            onDec = {
                updateActivePieSlices(activeSlot) { curSlices, curInner ->
                    val list = curSlices.toMutableList()
                    if (curInner > 1) {
                        list.removeAt(curInner - 1)
                        list to (curInner - 1)
                    } else curSlices to curInner
                }
                selectedPieSliceIndex = -1
                renderTab()
            },
            onInc = {
                updateActivePieSlices(activeSlot) { curSlices, curInner ->
                    if (curInner < 10 && curSlices.size < 22) {
                        val updated = resizePieSlices(curSlices, curSlices.size + 1)
                        val list = updated.toMutableList()
                        val added = list.removeAt(list.lastIndex)
                        list.add(curInner, added)
                        list to (curInner + 1)
                    } else curSlices to curInner
                }
                renderTab()
            }
        ))
        cornerBox.addView(stepperPill(
            "Outer",
            outerCount,
            canDec = outerCount > 0,
            canInc = slices.size < 22,
            onDec = {
                updateActivePieSlices(activeSlot) { curSlices, curInner ->
                    if (curSlices.size > curInner) curSlices.dropLast(1) to curInner else curSlices to curInner
                }
                selectedPieSliceIndex = -1
                renderTab()
            },
            onInc = {
                updateActivePieSlices(activeSlot) { curSlices, curInner ->
                    if (curSlices.size < 22) resizePieSlices(curSlices, curSlices.size + 1) to curInner else curSlices to curInner
                }
                renderTab()
            }
        ))
        val cornerGravity = if (selectedEdge == EdgeSide.LEFT) (Gravity.TOP or Gravity.END) else (Gravity.TOP or Gravity.START)
        canvasFrame.addView(cornerBox, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            cornerGravity
        ))

        if (pieOverlaySlot != null) {
            canvasFrame.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(340)
            ).apply { bottomMargin = dp(4) }
            pieOverlaySlot.addView(canvasFrame)
        } else {
            body.addView(canvasFrame)
        }

        // Selected Slice Quick Bar (if a slice is tapped)
        if (selectedPieSliceIndex in slices.indices) {
            val selIdx = selectedPieSliceIndex
            val selSlice = slices[selIdx]
            val selCard = buildCard()
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(TextView(this).apply {
                text = "${selSlice.displayLabel()} (#${selIdx + 1})"
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            fun miniAction(label: String, destructive: Boolean = false, onClick: () -> Unit) {
                row.addView(TextView(this).apply {
                    text = label
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    minimumHeight = dp(34)
                    setTextColor(if (destructive) colorRed else colorBlue)
                    background = roundedBg(colorPill, 10, colorBorder, 1)
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { leftMargin = dp(6) }
                    setOnClickListener { onClick() }
                })
            }
            miniAction("Edit") {
                if (selSlice.action.type == ActionType.FOLDER) {
                    showFolderEditorDialog(selSlice.action) { updatedFolder ->
                        updateActivePieSlices(activeSlot) { curSlices, curInner ->
                            curSlices.map { if (it.id == selSlice.id) it.copy(action = updatedFolder) else it } to curInner
                        }
                        renderTab()
                    }
                } else {
                    showActionPickerDialog("Replace #${selIdx + 1}") { chosen ->
                        updateActivePieSlices(activeSlot) { curSlices, curInner ->
                            curSlices.map { if (it.id == selSlice.id) it.copy(action = chosen, customLabel = null) else it } to curInner
                        }
                        renderTab()
                    }
                }
            }
            if (selSlice.action.type != ActionType.FOLDER) {
                miniAction("Name") { showRenameDialog(selSlice, activeSlot) }
            }
            if (slices.size > 1) {
                miniAction("✕", destructive = true) { showConfirmRemovePieSliceDialog(selSlice, activeSlot) }
            }
            selCard.addView(row)
            body.addView(selCard)
        }

        // Quick Presets Card
        val presetCard = buildCard()
        val pHdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
        }
        pHdr.addView(TextView(this).apply {
            text = "Quick Presets"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        pHdr.addView(liveStatsTv)
        presetCard.addView(pHdr)

        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            Triple("Compact", 0.85f, 0.85f),
            Triple("Balanced", 1.00f, 1.00f),
            Triple("Large", 1.20f, 1.15f)
        ).forEachIndexed { idx, (label, pScale, pIconAndGap) ->
            val isMatch = kotlin.math.abs(curPieScale - pScale) < 0.03f &&
                kotlin.math.abs(curIconSizeScale - pIconAndGap) < 0.03f
            presetRow.addView(TextView(this).apply {
                text = label
                textSize = 12.5f
                gravity = Gravity.CENTER
                minimumHeight = dp(38)
                setTextColor(if (isMatch) Color.BLACK else Color.WHITE)
                typeface = if (isMatch) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                background = roundedBg(
                    if (isMatch) Color.rgb(34, 211, 238) else colorPill,
                    12,
                    if (isMatch) Color.rgb(34, 211, 238) else colorBorder,
                    1
                )
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = dp(8)
                }
                setOnClickListener {
                    updateActivePieAppearance(
                        activeSlot,
                        persist = true,
                        pieScale = pScale,
                        iconSizeScale = pIconAndGap,
                        ringGapScale = pIconAndGap
                    )
                    renderTab()
                }
            })
        }
        presetCard.addView(presetRow)
        body.addView(presetCard)

        // Fine-Tune Layout & Behavior
        body.addView(buildCollapsibleCard(
            sectionKey = "pie_global",
            title = "Fine-Tune Layout & Behavior",
            summary = "${(curPieScale * 100).roundToInt()}% · ${if (curShowLabels) "Labels On" else "Labels Off"}"
        ) { sizeCard ->
            addSeekRow(sizeCard, "Overall Scale", 75, 135, (curPieScale * 100).roundToInt(), "%", onStop = { repository.updateConfig { it } }) { pct ->
                curPieScale = pct / 100f
                directView.updateAppearance(curPieScale, curIconSizeScale, curArcSpread, curRingGapScale)
                liveStatsTv.text = "Scale $pct% · Gap ${(curRingGapScale * 100).roundToInt()}%"
                updateActivePieAppearance(activeSlot, persist = false, pieScale = curPieScale)
            }
            addSeekRow(sizeCard, "Icon Size", 60, 140, (curIconSizeScale * 100).roundToInt(), "%", onStop = { repository.updateConfig { it } }) { pct ->
                curIconSizeScale = pct / 100f
                directView.updateAppearance(curPieScale, curIconSizeScale, curArcSpread, curRingGapScale)
                updateActivePieAppearance(activeSlot, persist = false, iconSizeScale = curIconSizeScale)
            }
            addSeekRow(sizeCard, "Icon Closeness in Arc", 45, 125, (curArcSpread * 100).roundToInt(), "%", onStop = { repository.updateConfig { it } }) { pct ->
                curArcSpread = pct / 100f
                directView.updateAppearance(curPieScale, curIconSizeScale, curArcSpread, curRingGapScale)
                updateActivePieAppearance(activeSlot, persist = false, arcSpread = curArcSpread)
            }
            addSeekRow(sizeCard, "Arc-to-Arc Distance", 50, 160, (curRingGapScale * 100).roundToInt(), "%", onStop = { repository.updateConfig { it } }) { pct ->
                curRingGapScale = pct / 100f
                directView.updateAppearance(curPieScale, curIconSizeScale, curArcSpread, curRingGapScale)
                liveStatsTv.text = "Scale ${(curPieScale * 100).roundToInt()}% · Gap $pct%"
                updateActivePieAppearance(activeSlot, persist = false, ringGapScale = curRingGapScale)
            }
            addSeekRow(sizeCard, "Icon Touch Padding", 0, 20, curTouchPaddingDp, " dp", onStop = { repository.updateConfig { it } }) { pad ->
                curTouchPaddingDp = pad
                updateActivePieAppearance(activeSlot, persist = false, touchPaddingDp = curTouchPaddingDp)
            }
            addSeekRow(sizeCard, "Folder Open Delay", 50, 600, curFolderOpenDelayMs, " ms", onStop = { repository.updateConfig { it } }) { delayMs ->
                curFolderOpenDelayMs = delayMs
                updateActivePieAppearance(activeSlot, persist = false, folderOpenDelayMs = curFolderOpenDelayMs)
            }
            addDivider(sizeCard)
            addSwitchRow(
                sizeCard,
                "Show Hover Label Pill",
                curShowLabels,
                subtitle = "Display action name pill while hovering over slices"
            ) { show ->
                curShowLabels = show
                updateActivePieAppearance(activeSlot, persist = true, showLabels = show)
                renderTab()
            }
        })
    }

    private fun buildClassicPieTab(stickyHeader: LinearLayout, body: LinearLayout) {
        val cfg = repository.getConfig()
        val appOv = editingPieAppPkg?.let { cfg.perAppOverrides[it] }
        if (editingPieAppPkg != null && appOv == null) {
            editingPieAppPkg = null
        }

        val rootZone = cfg.zoneFor(selectedEdge)
        val isMulti = appOv == null && selectedEdge != EdgeSide.BOTTOM && rootZone.multiZoneEnabled
        val activeSlot = if (isMulti) selectedSubSlot else EdgeSlot.MIDDLE
        val activeSubZone = rootZone.subZoneFor(activeSlot)
        val slices = (appOv?.pieSlices ?: activeSubZone.pieSlices).ifEmpty { EdgeZoneConfig.defaultPieSlices() }
        val rawInnerCount = appOv?.innerArcCount ?: activeSubZone.innerArcCount
        var curPieScale = (appOv?.pieScale ?: activeSubZone.pieScale).coerceIn(0.75f, 1.35f)
        var curIconSizeScale = (appOv?.pieIconSizeScale ?: activeSubZone.pieIconSizeScale).coerceIn(0.65f, 1.50f)
        var curArcSpread = (appOv?.pieArcSpread ?: activeSubZone.pieArcSpread).coerceIn(0.45f, 1.25f)
        var curRingGapScale = (appOv?.pieRingGapScale ?: activeSubZone.pieRingGapScale).coerceIn(0.50f, 1.60f)
        var curTouchPaddingDp = (appOv?.pieTouchPaddingDp ?: activeSubZone.pieTouchPaddingDp).coerceIn(0, 24)
        var curFolderOpenDelayMs = (appOv?.folderOpenDelayMs ?: activeSubZone.folderOpenDelayMs).coerceIn(50, 600)
        var curShowLabels = appOv?.pieShowLabels ?: activeSubZone.pieShowLabels
        val slotPrefix = if (isMulti) "${activeSlot.displayName} • " else ""

        if (selectedPieSliceIndex >= slices.size) selectedPieSliceIndex = -1

        if (appOv != null) {
            val appName = appOv.appLabel ?: appOv.packageName
            val banner = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBg(Color.parseColor("#0E222E"), 16, Color.parseColor("#22D3EE"), 1)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            getAppIconDrawable(appOv.packageName)?.let { d ->
                banner.addView(ImageView(this).apply {
                    setImageDrawable(d)
                    layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(10) }
                })
            }
            val bCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = dp(8)
                }
            }
            bCol.addView(TextView(this).apply {
                text = "Editing Pie for $appName (Beta)"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
            })
            bCol.addView(TextView(this).apply {
                text = "Active whenever $appName is open"
                textSize = 11.5f
                setTextColor(colorMuted)
            })
            banner.addView(bCol)
            banner.addView(TextView(this).apply {
                text = "Done"
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minimumHeight = dp(36)
                setTextColor(colorBlack)
                background = roundedBg(Color.parseColor("#22D3EE"), 50)
                setPadding(dp(14), dp(6), dp(14), dp(6))
                setOnClickListener {
                    editingPieAppPkg = null
                    navTab = 3
                    showingPerAppActions = true
                    renderTab()
                }
            })
            stickyHeader.addView(banner)
        } else {
            val topBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            val edgeRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                background = roundedBg(colorPill, 12, colorBorder, 1)
                setPadding(dp(3), dp(3), dp(3), dp(3))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = dp(8)
                }
            }
            EdgeSide.entries.forEach { side ->
                val sel = selectedEdge == side
                edgeRow.addView(TextView(this).apply {
                    text = side.displayName
                    textSize = 12f
                    gravity = Gravity.CENTER
                    minimumHeight = dp(36)
                    setTextColor(if (sel) Color.BLACK else colorMuted)
                    typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    background = if (sel) roundedBg(Color.rgb(34, 211, 238), 9) else null
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        selectedEdge = side
                        selectedPieSliceIndex = -1
                        renderTab()
                    }
                })
            }
            topBar.addView(edgeRow)
            topBar.addView(TextView(this).apply {
                text = if (piePreviewVisible) "Hide Preview" else "Show Preview"
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minimumHeight = dp(38)
                setTextColor(colorBlue)
                background = roundedBg(colorPill, 12, colorBorder, 1)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                setOnClickListener {
                    piePreviewVisible = !piePreviewVisible
                    renderTab()
                }
            })
            stickyHeader.addView(topBar)

            if (isMulti) {
                val slotRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    background = roundedBg(colorPill, 12, colorBorder, 1)
                    setPadding(dp(3), dp(3), dp(3), dp(3))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                }
                EdgeSlot.entries.forEach { slot ->
                    val active = slot == activeSlot
                    slotRow.addView(TextView(this).apply {
                        text = "${slot.displayName} Pie"
                        textSize = 12f
                        gravity = Gravity.CENTER
                        minimumHeight = dp(36)
                        setTextColor(if (active) Color.BLACK else Color.WHITE)
                        typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                        background = if (active) roundedBg(Color.rgb(34, 211, 238), 9) else null
                        setPadding(0, dp(6), 0, dp(6))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        setOnClickListener {
                            selectedSubSlot = slot
                            selectedPieSliceIndex = -1
                            renderTab()
                        }
                    })
                }
                stickyHeader.addView(slotRow)
            }
        }

        val innerCount = rawInnerCount.coerceIn(1, slices.size.coerceAtLeast(1))
        val piePreview = InteractivePiePreviewView(this, selectedEdge, slices, innerCount, curPieScale, curIconSizeScale, curArcSpread, curRingGapScale) { idx ->
            if (idx in slices.indices) {
                if (selectedPieSliceIndex == idx) {
                    val target = slices[idx]
                    val pickerTitle = if (appOv != null) "${appOv.appLabel ?: appOv.packageName} • Edit Icon" else "${rootZone.side.displayName} ${slotPrefix}• Edit Icon"
                    showActionPickerDialog(pickerTitle) { action ->
                        updateActivePieSlices(activeSlot) { curSlices, curInner ->
                            curSlices.map { if (it.id == target.id) it.copy(action = action, customLabel = null) else it } to curInner
                        }
                        renderTab()
                    }
                } else {
                    selectedPieSliceIndex = idx
                    renderTab()
                }
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(186)
            )
        }

        if (piePreviewVisible) {
            val previewCard = buildCard().apply {
                setPadding(dp(12), dp(10), dp(12), dp(8))
                (layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = dp(6)
            }
            val previewTitle = if (appOv != null) {
                "${appOv.appLabel ?: appOv.packageName} Pie • Tap slice to select"
            } else {
                "${rootZone.side.displayName} ${slotPrefix}Pie • Tap slice to select"
            }
            previewCard.addView(TextView(this).apply {
                text = previewTitle
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(colorMuted)
                setPadding(0, 0, 0, dp(4))
            })
            previewCard.addView(piePreview)
            stickyHeader.addView(previewCard)
        }

        val innerSlices = slices.take(innerCount)
        val outerSlices = slices.drop(innerCount)

        fun buildArcTrayCard(
            title: String,
            arcSlices: List<PieSliceItem>,
            offset: Int,
            isInnerArc: Boolean
        ): LinearLayout {
            val card = buildCard()
            val hdr = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(10))
            }
            hdr.addView(TextView(this).apply {
                text = "$title (${arcSlices.size})"
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })

            val canDec = if (isInnerArc) innerCount > 1 else outerSlices.isNotEmpty()
            val canInc = if (isInnerArc) (innerCount < 10 && slices.size < 22) else slices.size < 22

            hdr.addView(TextView(this).apply {
                text = "−"
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minWidth = dp(34)
                minimumHeight = dp(34)
                setTextColor(if (canDec) Color.WHITE else colorMuted)
                background = roundedBg(colorPill, 10, colorBorder, 1)
                isEnabled = canDec
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(6) }
                setOnClickListener {
                    updateActivePieSlices(activeSlot) { curSlices, curInner ->
                        if (isInnerArc && curInner > 1) {
                            val list = curSlices.toMutableList()
                            list.removeAt(curInner - 1)
                            list to (curInner - 1)
                        } else if (!isInnerArc && curSlices.size > curInner) {
                            curSlices.dropLast(1) to curInner
                        } else {
                            curSlices to curInner
                        }
                    }
                    selectedPieSliceIndex = -1
                    renderTab()
                }
            })

            hdr.addView(TextView(this).apply {
                text = "+"
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minWidth = dp(34)
                minimumHeight = dp(34)
                setTextColor(if (canInc) colorBlack else colorMuted)
                background = roundedBg(if (canInc) Color.rgb(34, 211, 238) else colorPill, 10, colorBorder, if (canInc) 0 else 1)
                isEnabled = canInc
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                setOnClickListener {
                    val addTitle = if (appOv != null) "${appOv.appLabel ?: appOv.packageName} • Add to $title" else "${rootZone.side.displayName} ${slotPrefix}• Add to $title"
                    showActionPickerDialog(addTitle) { action ->
                        if (action.type != ActionType.NONE) {
                            updateActivePieSlices(activeSlot) { curSlices, curInner ->
                                val nextItem = PieSliceItem(UUID.randomUUID().toString(), action)
                                if (isInnerArc && curInner < 10 && curSlices.size < 22) {
                                    val list = curSlices.toMutableList()
                                    list.add(curInner, nextItem)
                                    list to (curInner + 1)
                                } else if (!isInnerArc && curSlices.size < 22) {
                                    (curSlices + nextItem) to curInner
                                } else {
                                    curSlices to curInner
                                }
                            }
                            renderTab()
                        }
                    }
                }
            })
            card.addView(hdr)

            if (arcSlices.isEmpty()) {
                card.addView(TextView(this).apply {
                    text = "No outer icons yet. Tap + to add one."
                    textSize = 12.5f
                    setTextColor(colorMuted)
                    setPadding(0, dp(2), 0, dp(4))
                })
            } else {
                val cols = 4
                var rowLayout: LinearLayout? = null
                arcSlices.forEachIndexed { localIdx, slice ->
                    if (localIdx % cols == 0) {
                        rowLayout = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = dp(8) }
                        }
                        card.addView(rowLayout)
                    }
                    val globalIdx = offset + localIdx
                    val isSel = selectedPieSliceIndex == globalIdx
                    val tile = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        minimumHeight = dp(64)
                        background = roundedBg(
                            if (isSel) Color.parseColor("#0E2A38") else colorPill,
                            12,
                            if (isSel) Color.rgb(34, 211, 238) else colorBorder,
                            if (isSel) 2 else 1
                        )
                        setPadding(dp(4), dp(8), dp(4), dp(8))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (localIdx % cols > 0) leftMargin = dp(6)
                        }
                        setOnClickListener {
                            if (selectedPieSliceIndex == globalIdx) {
                                if (slice.action.type == ActionType.FOLDER) {
                                    showFolderEditorDialog(slice.action) { updatedFolder ->
                                        updateActivePieSlices(activeSlot) { curSlices, curInner ->
                                            curSlices.map { if (it.id == slice.id) it.copy(action = updatedFolder) else it } to curInner
                                        }
                                        renderTab()
                                    }
                                } else {
                                    showActionPickerDialog("Replace #${globalIdx + 1}") { chosen ->
                                        updateActivePieSlices(activeSlot) { curSlices, curInner ->
                                            curSlices.map { if (it.id == slice.id) it.copy(action = chosen, customLabel = null) else it } to curInner
                                        }
                                        renderTab()
                                    }
                                }
                            } else {
                                selectedPieSliceIndex = globalIdx
                                renderTab()
                            }
                        }
                    }

                    val appIcon = getAppIconDrawable(slice.action.packageName)
                    if (appIcon != null) {
                        tile.addView(ImageView(this).apply {
                            setImageDrawable(appIcon)
                            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { bottomMargin = dp(4) }
                        })
                    } else {
                        tile.addView(TextView(this).apply {
                            text = symbolForAction(slice.action.type)
                            textSize = 15f
                            gravity = Gravity.CENTER
                            setTextColor(if (isSel) Color.rgb(34, 211, 238) else colorBlue)
                            setPadding(0, 0, 0, dp(3))
                        })
                    }
                    tile.addView(TextView(this).apply {
                        text = slice.displayLabel()
                        textSize = 10.5f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        gravity = Gravity.CENTER
                        setTextColor(if (isSel) Color.WHITE else Color.rgb(210, 220, 232))
                    })
                    rowLayout?.addView(tile)
                }
                val rem = arcSlices.size % cols
                if (rem != 0) {
                    repeat(cols - rem) {
                        rowLayout?.addView(View(this).apply {
                            layoutParams = LinearLayout.LayoutParams(0, dp(1), 1f).apply { leftMargin = dp(6) }
                        })
                    }
                }
            }

            if (selectedPieSliceIndex in offset until (offset + arcSlices.size)) {
                val selIdx = selectedPieSliceIndex
                val selSlice = slices[selIdx]
                addDivider(card)
                card.addView(TextView(this).apply {
                    text = "Selected: ${selSlice.displayLabel()} (#${selIdx + 1})"
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.rgb(34, 211, 238))
                    setPadding(0, dp(2), 0, dp(6))
                })
                val bar = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                fun barBtn(txt: String, enabled: Boolean = true, destructive: Boolean = false, weight: Float = 1f, onClick: () -> Unit): TextView {
                    return TextView(this).apply {
                        text = txt
                        textSize = 11.5f
                        typeface = Typeface.DEFAULT_BOLD
                        gravity = Gravity.CENTER
                        minimumHeight = dp(36)
                        setTextColor(
                            when {
                                !enabled -> colorMuted
                                destructive -> colorRed
                                else -> Color.WHITE
                            }
                        )
                        background = roundedBg(colorPill, 10, colorBorder, 1)
                        isEnabled = enabled
                        setPadding(dp(4), dp(6), dp(4), dp(6))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight).apply {
                            rightMargin = dp(5)
                        }
                        setOnClickListener { onClick() }
                    }
                }
                bar.addView(barBtn("◀", enabled = selIdx > 0, weight = 0.8f) {
                    updateActivePieSlices(activeSlot) { curSlices, curInner ->
                        val list = curSlices.toMutableList()
                        val tmp = list[selIdx - 1]
                        list[selIdx - 1] = list[selIdx]
                        list[selIdx] = tmp
                        list to curInner
                    }
                    selectedPieSliceIndex = selIdx - 1
                    renderTab()
                })
                bar.addView(barBtn("▶", enabled = selIdx < slices.size - 1, weight = 0.8f) {
                    updateActivePieSlices(activeSlot) { curSlices, curInner ->
                        val list = curSlices.toMutableList()
                        val tmp = list[selIdx + 1]
                        list[selIdx + 1] = list[selIdx]
                        list[selIdx] = tmp
                        list to curInner
                    }
                    selectedPieSliceIndex = selIdx + 1
                    renderTab()
                })
                val canSwapArc = if (isInnerArc) innerCount > 1 else innerCount < 10
                bar.addView(barBtn(if (isInnerArc) "→ Outer" else "→ Inner", enabled = canSwapArc, weight = 1.25f) {
                    updateActivePieSlices(activeSlot) { curSlices, curInner ->
                        val list = curSlices.toMutableList()
                        val moved = list.removeAt(selIdx)
                        if (isInnerArc) {
                            val newInner = (curInner - 1).coerceAtLeast(1)
                            list.add(newInner, moved)
                            selectedPieSliceIndex = newInner
                            list to newInner
                        } else {
                            list.add(curInner, moved)
                            selectedPieSliceIndex = curInner
                            list to (curInner + 1)
                        }
                    }
                    renderTab()
                })
                bar.addView(barBtn("Edit", weight = 1f) {
                    if (selSlice.action.type == ActionType.FOLDER) {
                        showFolderEditorDialog(selSlice.action) { updatedFolder ->
                            updateActivePieSlices(activeSlot) { curSlices, curInner ->
                                curSlices.map { if (it.id == selSlice.id) it.copy(action = updatedFolder) else it } to curInner
                            }
                            renderTab()
                        }
                    } else {
                        showActionPickerDialog("Replace #${selIdx + 1}") { chosen ->
                            updateActivePieSlices(activeSlot) { curSlices, curInner ->
                                curSlices.map { if (it.id == selSlice.id) it.copy(action = chosen, customLabel = null) else it } to curInner
                            }
                            renderTab()
                        }
                    }
                })
                if (selSlice.action.type != ActionType.FOLDER) {
                    bar.addView(barBtn("Name", weight = 1f) {
                        showRenameDialog(selSlice, activeSlot)
                    })
                }
                bar.addView(barBtn("✕", enabled = slices.size > 1, destructive = true, weight = 0.7f) {
                    showConfirmRemovePieSliceDialog(selSlice, activeSlot)
                }.apply {
                    (layoutParams as LinearLayout.LayoutParams).rightMargin = 0
                })
                card.addView(bar)
            }
            return card
        }

        body.addView(buildArcTrayCard("Inner Arc", innerSlices, 0, isInnerArc = true))
        body.addView(buildArcTrayCard("Outer Arc", outerSlices, innerSlices.size, isInnerArc = false))

        // Quick Size Presets
        val presetCard = buildCard()
        presetCard.addView(sectionTitle("Quick Size Preset"))
        val presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, 0)
        }
        val presets = listOf(
            Triple("Compact", 0.85f, 0.85f),
            Triple("Balanced", 1.00f, 1.00f),
            Triple("Large", 1.20f, 1.15f)
        )
        presets.forEachIndexed { idx, (label, pScale, pIconAndGap) ->
            val isMatch = kotlin.math.abs(curPieScale - pScale) < 0.03f &&
                kotlin.math.abs(curIconSizeScale - pIconAndGap) < 0.03f
            presetRow.addView(TextView(this).apply {
                text = label
                textSize = 12.5f
                gravity = Gravity.CENTER
                minimumHeight = dp(40)
                setTextColor(if (isMatch) Color.BLACK else Color.WHITE)
                typeface = if (isMatch) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                background = roundedBg(
                    if (isMatch) Color.rgb(34, 211, 238) else colorPill,
                    12,
                    if (isMatch) Color.rgb(34, 211, 238) else colorBorder,
                    1
                )
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = dp(8)
                }
                setOnClickListener {
                    curPieScale = pScale
                    curIconSizeScale = pIconAndGap
                    curRingGapScale = pIconAndGap
                    updateActivePieAppearance(
                        activeSlot,
                        persist = true,
                        pieScale = pScale,
                        iconSizeScale = pIconAndGap,
                        ringGapScale = pIconAndGap
                    )
                    renderTab()
                }
            })
        }
        presetCard.addView(presetRow)
        body.addView(presetCard)

        // Fine-Tune Layout & Behavior
        body.addView(buildCollapsibleCard(
            sectionKey = "pie_global",
            title = "Fine-Tune Layout & Behavior",
            summary = "${(curPieScale * 100).roundToInt()}% · ${if (curShowLabels) "Labels On" else "Labels Off"}"
        ) { sizeCard ->
            addSeekRow(sizeCard, "Overall Scale", 75, 135, (curPieScale * 100).roundToInt(), "%", onStop = { repository.updateConfig { it } }) { pct ->
                curPieScale = pct / 100f
                piePreview.updateAppearance(curPieScale, curIconSizeScale, curArcSpread, curRingGapScale)
                updateActivePieAppearance(activeSlot, persist = false, pieScale = curPieScale)
            }
            addSeekRow(sizeCard, "Icon Size", 60, 140, (curIconSizeScale * 100).roundToInt(), "%", onStop = { repository.updateConfig { it } }) { pct ->
                curIconSizeScale = pct / 100f
                piePreview.updateAppearance(curPieScale, curIconSizeScale, curArcSpread, curRingGapScale)
                updateActivePieAppearance(activeSlot, persist = false, iconSizeScale = curIconSizeScale)
            }
            addSeekRow(sizeCard, "Icon Closeness in Arc", 45, 125, (curArcSpread * 100).roundToInt(), "%", onStop = { repository.updateConfig { it } }) { pct ->
                curArcSpread = pct / 100f
                piePreview.updateAppearance(curPieScale, curIconSizeScale, curArcSpread, curRingGapScale)
                updateActivePieAppearance(activeSlot, persist = false, arcSpread = curArcSpread)
            }
            addSeekRow(sizeCard, "Arc-to-Arc Distance", 50, 160, (curRingGapScale * 100).roundToInt(), "%", onStop = { repository.updateConfig { it } }) { pct ->
                curRingGapScale = pct / 100f
                piePreview.updateAppearance(curPieScale, curIconSizeScale, curArcSpread, curRingGapScale)
                updateActivePieAppearance(activeSlot, persist = false, ringGapScale = curRingGapScale)
            }
            addSeekRow(sizeCard, "Icon Touch Padding", 0, 20, curTouchPaddingDp, " dp", onStop = { repository.updateConfig { it } }) { pad ->
                curTouchPaddingDp = pad
                updateActivePieAppearance(activeSlot, persist = false, touchPaddingDp = curTouchPaddingDp)
            }
            addSeekRow(sizeCard, "Folder Open Delay", 50, 600, curFolderOpenDelayMs, " ms", onStop = { repository.updateConfig { it } }) { delayMs ->
                curFolderOpenDelayMs = delayMs
                updateActivePieAppearance(activeSlot, persist = false, folderOpenDelayMs = curFolderOpenDelayMs)
            }
            addDivider(sizeCard)
            addSwitchRow(
                sizeCard,
                "Show Hover Label Pill",
                curShowLabels,
                subtitle = "Display action name pill while hovering over slices"
            ) { show ->
                curShowLabels = show
                updateActivePieAppearance(activeSlot, persist = true, showLabels = show)
            }
        })
    }

    private fun buildPiePillRow(slice: PieSliceItem, index: Int, total: Int, slot: EdgeSlot = EdgeSlot.MIDDLE): View {
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(50)
            background = roundedBg(colorPill, 14, colorBorder, 1)
            setPadding(dp(12), dp(6), dp(8), dp(6))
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
                        updateActivePieSlices(slot) { curSlices, curInner ->
                            curSlices.map { if (it.id == slice.id) it.copy(action = updatedFolder) else it } to curInner
                        }
                        renderTab()
                    }
                } else {
                    showRenameDialog(slice, slot)
                }
            }
        }
        pill.addView(labelView)

        val moveUp = TextView(this).apply {
            text = "↑"
            textSize = 15f
            gravity = Gravity.CENTER
            minWidth = dp(40)
            minimumHeight = dp(44)
            contentDescription = "Move up"
            setTextColor(if (index > 0) colorBlue else colorMuted)
            isEnabled = index > 0
            setOnClickListener {
                updateActivePieSlices(slot) { curSlices, curInner ->
                    val list = curSlices.toMutableList()
                    if (index > 0 && index < list.size) {
                        val tmp = list[index - 1]
                        list[index - 1] = list[index]
                        list[index] = tmp
                    }
                    list to curInner
                }
                renderTab()
            }
        }
        pill.addView(moveUp)

        val editBtn = TextView(this).apply {
            text = "Edit"
            textSize = 12.5f
            gravity = Gravity.CENTER
            minWidth = dp(44)
            minimumHeight = dp(44)
            setTextColor(colorBlue)
            setOnClickListener {
                showActionPickerDialog("Replace Pie Icon #${index + 1}") { chosen ->
                    updateActivePieSlices(slot) { curSlices, curInner ->
                        curSlices.map { if (it.id == slice.id) it.copy(action = chosen, customLabel = null) else it } to curInner
                    }
                    renderTab()
                }
            }
        }
        pill.addView(editBtn)

        val delBtn = TextView(this).apply {
            text = "✕"
            textSize = 14f
            gravity = Gravity.CENTER
            minWidth = dp(40)
            minimumHeight = dp(44)
            contentDescription = "Remove item"
            setTextColor(if (total > 1) colorRed else colorMuted)
            isEnabled = total > 1
            setOnClickListener {
                showConfirmRemovePieSliceDialog(slice, slot)
            }
        }
        pill.addView(delBtn)
        return pill
    }

    private fun buildPointerTab(body: LinearLayout) {
        val cfg = repository.getConfig()

        body.addView(sectionOverline("Activation & Mode"))
        val modeCard = buildCard()
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(8))
        }
        val modeButtons = mutableListOf<Pair<CursorMode, TextView>>()
        lateinit var modeDescView: TextView
        fun refreshModeUi(selectedMode: CursorMode) {
            modeButtons.forEach { (m, btn) ->
                val sel = m == selectedMode
                btn.setTextColor(if (sel) colorBlue else colorMuted)
                btn.typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                btn.background = roundedBg(if (sel) colorBlueDim else colorPill, 12, if (sel) colorBlue else colorBorder, 1)
            }
            modeDescView.text = if (selectedMode == CursorMode.RELEASE_TAP) {
                "Mode 1: Drag the pad to aim the cursor, then release your finger to click."
            } else {
                "Mode 2: Drag to aim and lift your finger without clicking; tap the pad circle when ready to click."
            }
        }
        CursorMode.entries.forEachIndexed { idx, cMode ->
            val btn = TextView(this).apply {
                text = cMode.displayName
                textSize = 12f
                gravity = Gravity.CENTER
                minimumHeight = dp(44)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = dp(6)
                }
                setOnClickListener {
                    refreshModeUi(cMode)
                    repository.updateConfig { it.copy(cursorMode = cMode) }
                }
            }
            modeButtons.add(cMode to btn)
            modeRow.addView(btn)
        }
        modeCard.addView(modeRow)
        modeDescView = TextView(this).apply {
            textSize = 12f
            setTextColor(colorMuted)
        }
        modeCard.addView(modeDescView)
        refreshModeUi(cfg.cursorMode)
        body.addView(modeCard)

        body.addView(sectionOverline("Spawn Offset"))
        val offsetCard = buildCard()
        populateCursorOffsetContent(offsetCard, cfg)
        body.addView(offsetCard)

        body.addView(sectionOverline("Cursor Tuning"))
        val tuningCard = buildCard()
        addSeekRow(tuningCard, "Circle Timer", 10, 80, cfg.cursorTimeoutMs / 100, "00 ms", onStop = { repository.updateConfig { it } }) { tenths ->
            repository.updateConfigInMemory { it.copy(cursorTimeoutMs = tenths * 100) }
        }
        addSeekRow(tuningCard, "Cursor Size", 65, 180, (cfg.cursorSizeScale * 100).roundToInt(), "%", onStop = { repository.updateConfig { it } }) { pct ->
            repository.updateConfigInMemory { it.copy(cursorSizeScale = pct / 100f) }
        }
        addSeekRow(tuningCard, "Cursor Opacity", 30, 100, (cfg.cursorOpacity * 100).roundToInt(), "%", onStop = { repository.updateConfig { it } }) { pct ->
            repository.updateConfigInMemory { it.copy(cursorOpacity = pct / 100f) }
        }
        addSeekRow(tuningCard, "Cursor Speed", 10, 45, (cfg.cursorSpeed * 10).roundToInt(), "x/10", onStop = { repository.updateConfig { it } }) { v ->
            repository.updateConfigInMemory { it.copy(cursorSpeed = v / 10f) }
        }
        body.addView(tuningCard)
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
            minimumHeight = dp(44)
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
            setPadding(0, dp(10), 0, 0)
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

    private fun buildSettingsTab(body: LinearLayout) {
        val cfg = repository.getConfig()

        body.addView(sectionOverline("Appearance & Icons"))
        body.addView(buildCollapsibleCard(
            sectionKey = "icon_style",
            title = "Icon Style & Visuals",
            summary = buildString {
                append(if (cfg.pieUse8BitIcons) "8-Bit" else "Vector")
                if (cfg.hideTriggerZones) append(" · Hidden Handles")
            }
        ) { c ->
            addSwitchRow(
                c,
                "8-Bit System Icons",
                cfg.pieUse8BitIcons,
                subtitle = "Use pixel-art cyan sprites instead of vector icons"
            ) { use8Bit ->
                repository.updateConfig { it.copy(pieUse8BitIcons = use8Bit) }
                renderTab()
            }
            addDivider(c)
            addSwitchRow(
                c,
                "8-Bit App Icons (Cyan Duotone)",
                cfg.piePixelateAppIcons,
                subtitle = if (cfg.pieUse8BitIcons) {
                    "Render app icons in a matching monochrome cyan style"
                } else {
                    "Enable 8-Bit System Icons above to apply duotone app icons"
                },
                enabled = cfg.pieUse8BitIcons
            ) { pix ->
                repository.updateConfig { it.copy(piePixelateAppIcons = pix) }
            }
            addDivider(c)
            addSwitchRow(
                c,
                "Hide Trigger Zones",
                cfg.hideTriggerZones,
                subtitle = "Keep edge handles completely invisible regardless of opacity"
            ) { hide ->
                repository.updateConfig { it.copy(hideTriggerZones = hide) }
                renderTab()
            }
        })

        body.addView(sectionOverline("Gestures & Sensitivity"))
        body.addView(buildCollapsibleCard(
            sectionKey = "sensitivity",
            title = "Thresholds & Slider Speed",
            summary = "${cfg.swipeThresholdDp}dp · ${cfg.longPressMs}ms · ${(cfg.sliderSensitivity * 100).roundToInt()}%"
        ) { c ->
            addSeekRow(c, "Swipe Distance Threshold", 16, 64, cfg.swipeThresholdDp, " dp", onStop = { repository.updateConfig { it } }) { v ->
                repository.updateConfigInMemory { it.copy(swipeThresholdDp = v) }
            }
            addSeekRow(c, "Long Press Delay", 200, 700, cfg.longPressMs, " ms", onStop = { repository.updateConfig { it } }) { v ->
                repository.updateConfigInMemory { it.copy(longPressMs = v) }
            }
            addSeekRow(c, "Edge Slider Sensitivity", 50, 200, (cfg.sliderSensitivity * 100).roundToInt(), "%", onStop = { repository.updateConfig { it } }) { v ->
                repository.updateConfigInMemory { it.copy(sliderSensitivity = v / 100f) }
            }
        })

        body.addView(sectionOverline("Per-App Rules"))
        val perAppCard = buildCard()
        addSwitchRow(
            perAppCard,
            "Per-App Actions",
            cfg.perAppActionsEnabled,
            subtitle = "Override gestures, custom pies, or pause EdgeFlow per app"
        ) { enabled ->
            repository.updateConfig { it.copy(perAppActionsEnabled = enabled) }
            renderTab()
        }
        val perAppRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            alpha = if (cfg.perAppActionsEnabled) 1f else 0.55f
            background = roundedBg(colorPill, 12, colorBorder, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            setOnClickListener {
                showingPerAppActions = true
                renderTab()
            }
        }
        perAppRow.addView(TextView(this).apply {
            text = "Manage Per-App Actions"
            textSize = 14f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        perAppRow.addView(TextView(this).apply {
            text = "${cfg.perAppOverrides.size} apps"
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorBlue)
        })
        perAppRow.addView(TextView(this).apply {
            text = "›"
            textSize = 17f
            setTextColor(colorMuted)
            setPadding(dp(8), 0, 0, 0)
        })
        perAppCard.addView(perAppRow)
        body.addView(perAppCard)

        body.addView(sectionOverline("Features & Service"))
        body.addView(buildCollapsibleCard(
            sectionKey = "behavior",
            title = "Search, Recents & Service",
            summary = buildString {
                append(if (cfg.fuzzyAppSearch) "Fuzzy On" else "Fuzzy Off")
                if (cfg.keepAliveNotification) append(" · Keep Alive")
            }
        ) { c ->
            addSwitchRow(
                c,
                "Fuzzy App Search",
                cfg.fuzzyAppSearch,
                subtitle = "Match partial or out-of-order characters in App Search"
            ) { fuzzy ->
                repository.updateConfig { it.copy(fuzzyAppSearch = fuzzy) }
                renderTab()
            }
            addDivider(c)
            addSwitchRow(
                c,
                "Flow Recents (Popup Box)",
                cfg.flowRecentsEnabled,
                subtitle = "Compact floating recent-apps switcher"
            ) { flow ->
                repository.updateConfig { it.copy(flowRecentsEnabled = flow) }
            }
            addDivider(c)
            addSwitchRow(
                c,
                "Keep Alive Notification",
                cfg.keepAliveNotification,
                subtitle = "Silent foreground notification to prevent OS kill"
            ) { keepAlive ->
                if (keepAlive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 102)
                }
                repository.updateConfig { it.copy(keepAliveNotification = keepAlive) }
                renderTab()
            }
        })

        body.addView(sectionOverline("Backup & Reset"))
        val dataCard = buildCard()
        val backupRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        backupRow.addView(TextView(this).apply {
            text = "Export Backup"
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setTextColor(colorBlack)
            background = roundedBg(colorBlue, 14)
            setPadding(dp(12), dp(10), dp(12), dp(10))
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
            minimumHeight = dp(48)
            setTextColor(colorBlue)
            background = roundedBg(colorPill, 14, colorBlue, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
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
        dataCard.addView(backupRow)
        addDivider(dataCard)
        dataCard.addView(TextView(this).apply {
            text = "Reset All Settings to Defaults"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setTextColor(colorRed)
            background = roundedBg(Color.parseColor("#2A1215"), 14, Color.parseColor("#7F1D1D"), 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { showConfirmResetDialog() }
        })
        body.addView(dataCard)

        body.addView(TextView(this).apply {
            text = "EdgeFlow Pro $appVersionName"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(colorMuted)
            setPadding(0, dp(6), 0, dp(8))
        })
    }

    private fun buildPerAppActionsPage(body: LinearLayout) {
        val cfg = repository.getConfig()

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        topBar.addView(TextView(this).apply {
            text = "← Back to Settings"
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            setTextColor(colorBlue)
            setPadding(dp(4), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                showingPerAppActions = false
                renderTab()
            }
        })
        topBar.addView(TextView(this).apply {
            text = "+ Add App"
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minimumHeight = dp(40)
            setTextColor(colorBlack)
            background = roundedBg(colorBlue, 50)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnClickListener { showAddPerAppDialog() }
        })
        body.addView(topBar)

        if (!cfg.perAppActionsEnabled) {
            val disabledCard = buildCard()
            addSwitchRow(
                disabledCard,
                "Per-App Actions Disabled",
                false,
                subtitle = "Turn on to activate your per-app overrides below"
            ) { on ->
                repository.updateConfig { it.copy(perAppActionsEnabled = on) }
                renderTab()
            }
            body.addView(disabledCard)
        }

        val overrides = cfg.perAppOverrides.values.sortedBy { (it.appLabel ?: it.packageName).lowercase() }
        body.addView(sectionOverline("Overridden Apps (${overrides.size})"))

        if (overrides.isEmpty()) {
            val emptyCard = buildCard()
            emptyCard.addView(TextView(this).apply {
                text = "No per-app overrides yet."
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setPadding(0, 0, 0, dp(4))
            })
            emptyCard.addView(TextView(this).apply {
                text = "Tap + Add App to pause EdgeFlow in games or override specific gestures for individual apps with zero background polling."
                textSize = 13f
                setTextColor(colorMuted)
            })
            body.addView(emptyCard)
            return
        }

        overrides.forEach { ov ->
            val card = buildCard()
            val hdr = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
            }
            val icon = getAppIconDrawable(ov.packageName)
            if (icon != null) {
                hdr.addView(ImageView(this).apply {
                    setImageDrawable(icon)
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(12) }
                })
            }
            val titleCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = dp(8)
                }
            }
            titleCol.addView(TextView(this).apply {
                text = ov.appLabel ?: ov.packageName
                textSize = 15.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
            })
            val subText = when {
                !ov.enabled -> "Disabled"
                ov.pauseEdgeFlow -> "EdgeFlow Paused in App"
                ov.gestures.isEmpty() && ov.pieSlices == null -> "No overrides yet"
                else -> buildList {
                    if (ov.gestures.isNotEmpty()) add("${ov.gestures.size} gesture${if (ov.gestures.size == 1) "" else "s"}")
                    if (ov.pieSlices != null) add("Custom Pie (${ov.pieSlices.size})")
                }.joinToString(" · ")
            }
            titleCol.addView(TextView(this).apply {
                text = subText
                textSize = 12f
                setTextColor(if (ov.enabled && ov.pauseEdgeFlow) colorBlue else colorMuted)
            })
            hdr.addView(titleCol)
            hdr.addView(createHighContrastSwitch(ov.enabled) { en ->
                repository.updateConfig { c ->
                    val cur = c.perAppOverrides[ov.packageName] ?: return@updateConfig c
                    c.copy(perAppOverrides = c.perAppOverrides + (ov.packageName to cur.copy(enabled = en)))
                }
                renderTab()
            })
            card.addView(hdr)

            addDivider(card)
            addSwitchRow(
                card,
                "Pause EdgeFlow in this App",
                ov.pauseEdgeFlow,
                subtitle = "Hide trigger handles and pass all edge touches through",
                enabled = ov.enabled
            ) { pause ->
                repository.updateConfig { c ->
                    val cur = c.perAppOverrides[ov.packageName] ?: return@updateConfig c
                    c.copy(perAppOverrides = c.perAppOverrides + (ov.packageName to cur.copy(pauseEdgeFlow = pause)))
                }
                renderTab()
            }

            if (!ov.pauseEdgeFlow) {
                ov.gestures.entries.forEach { (gesture, action) ->
                    val pill = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = dp(48)
                        background = roundedBg(colorPill, 12, colorBorder, 1)
                        setPadding(dp(12), dp(8), dp(8), dp(8))
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(6) }
                        setOnClickListener {
                            showActionPickerDialog("${ov.appLabel ?: ov.packageName} • ${gesture.displayName}") { chosen ->
                                repository.updateConfig { c ->
                                    val cur = c.perAppOverrides[ov.packageName] ?: return@updateConfig c
                                    val nextMap = cur.gestures.toMutableMap().apply { put(gesture, chosen) }
                                    c.copy(perAppOverrides = c.perAppOverrides + (ov.packageName to cur.copy(gestures = nextMap)))
                                }
                                renderTab()
                            }
                        }
                    }
                    pill.addView(TextView(this).apply {
                        text = gesture.displayName
                        textSize = 13.5f
                        setTextColor(Color.WHITE)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    pill.addView(TextView(this).apply {
                        text = action.summary()
                        textSize = 12.5f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(colorBlue)
                        setPadding(0, 0, dp(6), 0)
                    })
                    pill.addView(TextView(this).apply {
                        text = "✕"
                        textSize = 14f
                        gravity = Gravity.CENTER
                        minWidth = dp(40)
                        minimumHeight = dp(40)
                        setTextColor(colorRed)
                        setOnClickListener {
                            repository.updateConfig { c ->
                                val cur = c.perAppOverrides[ov.packageName] ?: return@updateConfig c
                                val nextMap = cur.gestures.toMutableMap().apply { remove(gesture) }
                                c.copy(perAppOverrides = c.perAppOverrides + (ov.packageName to cur.copy(gestures = nextMap)))
                            }
                            renderTab()
                        }
                    })
                    card.addView(pill)
                }
            }

            val footer = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(10), 0, 0)
            }
            if (!ov.pauseEdgeFlow) {
                footer.addView(TextView(this).apply {
                    text = if (ov.pieSlices != null) "Edit Pie" else "+ Custom Pie"
                    textSize = 12.5f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    minimumHeight = dp(40)
                    setTextColor(Color.parseColor("#22D3EE"))
                    background = roundedBg(colorPill, 50, Color.parseColor("#22D3EE"), 1)
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = dp(8) }
                    setOnClickListener {
                        if (ov.pieSlices == null) {
                            repository.updateConfig { c ->
                                val cur = c.perAppOverrides[ov.packageName] ?: return@updateConfig c
                                val baseSub = c.zoneFor(selectedEdge).subZoneFor(EdgeSlot.MIDDLE)
                                val seedSlices = baseSub.pieSlices.ifEmpty { EdgeZoneConfig.defaultPieSlices() }
                                c.copy(perAppOverrides = c.perAppOverrides + (ov.packageName to cur.copy(
                                    pieSlices = seedSlices,
                                    innerArcCount = baseSub.innerArcCount.coerceIn(1, seedSlices.size.coerceAtLeast(1))
                                )))
                            }
                        }
                        editingPieAppPkg = ov.packageName
                        navTab = 1
                        renderTab()
                    }
                })
                if (ov.pieSlices != null) {
                    footer.addView(TextView(this).apply {
                        text = "Reset Pie"
                        textSize = 12.5f
                        typeface = Typeface.DEFAULT_BOLD
                        gravity = Gravity.CENTER
                        minimumHeight = dp(40)
                        setTextColor(colorMuted)
                        background = roundedBg(colorPill, 50, colorBorder, 1)
                        setPadding(dp(10), dp(6), dp(10), dp(6))
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { rightMargin = dp(8) }
                        setOnClickListener {
                            repository.updateConfig { c ->
                                val cur = c.perAppOverrides[ov.packageName] ?: return@updateConfig c
                                c.copy(perAppOverrides = c.perAppOverrides + (ov.packageName to cur.copy(
                                    pieSlices = null,
                                    innerArcCount = null
                                )))
                            }
                            renderTab()
                        }
                    })
                }
                footer.addView(TextView(this).apply {
                    text = "+ Gesture"
                    textSize = 12.5f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    minimumHeight = dp(40)
                    setTextColor(colorBlue)
                    background = roundedBg(colorPill, 50, colorBlue, 1)
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = dp(8) }
                    setOnClickListener { showPickGestureForOverrideDialog(ov.packageName, ov.appLabel ?: ov.packageName) }
                })
            }
            footer.addView(TextView(this).apply {
                text = "Remove"
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minimumHeight = dp(40)
                setTextColor(colorRed)
                background = roundedBg(Color.parseColor("#2A1215"), 50, Color.parseColor("#7F1D1D"), 1)
                setPadding(dp(12), dp(6), dp(12), dp(6))
                setOnClickListener {
                    repository.updateConfig { c ->
                        c.copy(perAppOverrides = c.perAppOverrides - ov.packageName)
                    }
                    renderTab()
                }
            })
            card.addView(footer)
            body.addView(card)
        }
    }

    private fun showAddPerAppDialog() {
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorCard, 20, colorBorder, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        hdr.addView(TextView(this).apply {
            text = "Choose App"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        hdr.addView(TextView(this).apply {
            text = "Close"
            textSize = 13.5f
            setTextColor(colorMuted)
            setOnClickListener { dialog.dismiss() }
        })
        card.addView(hdr)

        val searchBox = EditText(this).apply {
            hint = "Search installed apps..."
            setHintTextColor(colorMuted)
            setTextColor(Color.WHITE)
            textSize = 14f
            background = roundedBg(colorPill, 12, colorBorder, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        card.addView(searchBox)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(340))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        card.addView(scroll)

        fun renderApps(apps: List<InstalledApp>, q: String) {
            list.removeAllViews()
            val query = q.trim().lowercase()
            val existing = repository.getConfig().perAppOverrides.keys
            val matches = apps.filter {
                it.packageName != packageName &&
                    (query.isEmpty() || it.label.lowercase().contains(query) || it.packageName.lowercase().contains(query))
            }.take(60)
            matches.forEach { app ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(48)
                    background = roundedBg(colorPill, 12, colorBorder, 1)
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                    setOnClickListener {
                        dialog.dismiss()
                        repository.updateConfig { c ->
                            val cur = c.perAppOverrides[app.packageName]
                                ?: PerAppOverride(packageName = app.packageName, appLabel = app.label)
                            c.copy(perAppOverrides = c.perAppOverrides + (app.packageName to cur))
                        }
                        renderTab()
                    }
                }
                getAppIconDrawable(app.packageName)?.let { d ->
                    row.addView(ImageView(this).apply {
                        setImageDrawable(d)
                        layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(10) }
                    })
                }
                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                col.addView(TextView(this).apply {
                    text = app.label
                    textSize = 14f
                    setTextColor(Color.WHITE)
                })
                col.addView(TextView(this).apply {
                    text = if (app.packageName in existing) "${app.packageName} · Added" else app.packageName
                    textSize = 11.5f
                    setTextColor(if (app.packageName in existing) colorBlue else colorMuted)
                })
                row.addView(col)
                list.addView(row)
            }
        }

        if (cachedApps.isNotEmpty()) {
            renderApps(cachedApps, "")
        } else {
            list.addView(TextView(this).apply {
                text = "Loading installed apps..."
                textSize = 13f
                setTextColor(colorMuted)
                setPadding(dp(8), dp(16), dp(8), dp(16))
            })
            onAppsLoadedCallback = { loaded ->
                if (dialog.isShowing) renderApps(loaded, searchBox.text?.toString() ?: "")
            }
            preloadAppsAsync()
        }
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (cachedApps.isNotEmpty()) renderApps(cachedApps, s?.toString() ?: "")
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        dialog.setContentView(card)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.92f).roundToInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun showPickGestureForOverrideDialog(pkg: String, appLabel: String) {
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorCard, 20, colorBorder, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        card.addView(TextView(this).apply {
            text = "Override Gesture for $appLabel"
            textSize = 15.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(10))
        })
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        orderedGestures.forEach { gesture ->
            list.addView(TextView(this).apply {
                text = gesture.displayName
                textSize = 14f
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setTextColor(Color.WHITE)
                background = roundedBg(colorPill, 12, colorBorder, 1)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
                setOnClickListener {
                    dialog.dismiss()
                    showActionPickerDialog("$appLabel • ${gesture.displayName}") { chosen ->
                        repository.updateConfig { c ->
                            val cur = c.perAppOverrides[pkg] ?: PerAppOverride(pkg, appLabel)
                            val nextMap = cur.gestures.toMutableMap().apply { put(gesture, chosen) }
                            c.copy(perAppOverrides = c.perAppOverrides + (pkg to cur.copy(gestures = nextMap)))
                        }
                        renderTab()
                    }
                }
            })
        }
        scroll.addView(list)
        card.addView(scroll)
        dialog.setContentView(card)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.90f).roundToInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun showConfirmResetDialog() {
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorCard, 20, colorBorder, 1)
            setPadding(dp(18), dp(18), dp(18), dp(16))
        }
        card.addView(TextView(this).apply {
            text = "Reset all settings?"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(6))
        })
        card.addView(TextView(this).apply {
            text = "All edge zones, gestures, Pie items, and pointer preferences will return to defaults."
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
            gravity = Gravity.CENTER
            minimumHeight = dp(44)
            setTextColor(colorMuted)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { dialog.dismiss() }
        })
        btnRow.addView(TextView(this).apply {
            text = "Reset"
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minimumHeight = dp(44)
            setTextColor(Color.WHITE)
            background = roundedBg(Color.parseColor("#DC2626"), 50)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnClickListener {
                repository.resetToDefaults()
                dialog.dismiss()
                renderTab()
                Toast.makeText(this@MainActivity, "Settings reset to defaults", Toast.LENGTH_SHORT).show()
            }
        })
        card.addView(btnRow)
        dialog.setContentView(card)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.88f).roundToInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun showSettingsSearchDialog() {
        data class SearchItem(val title: String, val location: String, val tab: Int, val sectionKey: String?, val keywords: String)
        val index = listOf(
            SearchItem("3-Zone Split", "Edges • Edge & Zone", 0, null, "three zone split top middle bottom"),
            SearchItem("Enable Edge / Zone", "Edges • Edge & Zone", 0, null, "enable disable trigger"),
            SearchItem("Thickness, Length, Position, Opacity", "Edges • Geometry & Feedback", 0, "edges_zone", "size position handle opacity"),
            SearchItem("Haptic Feedback", "Edges • Geometry & Feedback", 0, "edges_zone", "vibration haptic"),
            SearchItem("Swipe & Gestures", "Edges • Swipe & Gestures", 0, "edges_gestures", "tap double long press swipe"),
            SearchItem("Edge Slide Control", "Edges • Slide Control", 0, "edges_slider", "volume brightness slider"),
            SearchItem("Pie Slice Preview & Inner/Outer Arc", "Pie • Per-Edge Slices", 1, "pie_inner", "pie items icons arc add edit"),
            SearchItem("Outer Arc Icons & Add Item", "Pie • Per-Edge Slices", 1, "pie_outer", "outer arc icons add"),
            SearchItem("Pie Scale, Icon Size & Spacing", "Pie • Pie Appearance & Behavior", 1, "pie_global", "closeness arc distance touch padding folder delay"),
            SearchItem("Show Hover Label Pill", "Pie • Pie Appearance & Behavior", 1, "pie_global", "hover label pill"),
            SearchItem("Pointer Mode (Mode 1 / Mode 2)", "Pointer • Activation & Mode", 2, null, "one handed pointer release tap pad"),
            SearchItem("Cursor Spawn Offset (Per-Pie)", "Pointer • Spawn Offset", 2, null, "cursor spawn offset left up-left above right"),
            SearchItem("Circle Timer, Size, Opacity & Speed", "Pointer • Cursor Tuning", 2, null, "cursor timer size opacity speed"),
            SearchItem("8-Bit System & App Icons", "Settings • Appearance & Icons", 3, "icon_style", "8bit pixel cyan duotone icons"),
            SearchItem("Hide Trigger Zones", "Settings • Appearance & Icons", 3, "icon_style", "invisible handle hide trigger"),
            SearchItem("Swipe Threshold & Long Press Delay", "Settings • Gestures & Sensitivity", 3, "sensitivity", "swipe distance long press ms"),
            SearchItem("Edge Slider Sensitivity", "Settings • Gestures & Sensitivity", 3, "sensitivity", "slider sensitivity speed"),
            SearchItem("Fuzzy App Search", "Settings • Features & Service", 3, "behavior", "search fuzzy"),
            SearchItem("Flow Recents (Popup Box)", "Settings • Features & Service", 3, "behavior", "recent apps popup"),
            SearchItem("Keep Alive Notification", "Settings • Features & Service", 3, "behavior", "foreground service notification kill"),
            SearchItem("Per-App Actions & Custom Pies", "Settings • Per-App Rules", 3, null, "per app override pause game youtube"),
            SearchItem("Backup, Restore & Reset", "Settings • Backup & Reset", 3, null, "export import json reset defaults")
        )

        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorCard, 20, colorBorder, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        hdr.addView(TextView(this).apply {
            text = "Search Settings"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        hdr.addView(TextView(this).apply {
            text = "Close"
            textSize = 13.5f
            setTextColor(colorMuted)
            setPadding(dp(8), dp(4), dp(4), dp(4))
            setOnClickListener { dialog.dismiss() }
        })
        card.addView(hdr)

        val searchBox = EditText(this).apply {
            hint = "Filter settings (e.g. slider, 8-bit, opacity)..."
            setHintTextColor(colorMuted)
            setTextColor(Color.WHITE)
            textSize = 14f
            background = roundedBg(colorPill, 12, colorBorder, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        card.addView(searchBox)

        val listScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(340)
            )
        }
        val listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listScroll.addView(listContainer)
        card.addView(listScroll)

        fun populateResults(query: String) {
            listContainer.removeAllViews()
            val q = query.trim().lowercase()
            val matches = if (q.isEmpty()) index else index.filter {
                it.title.lowercase().contains(q) ||
                    it.location.lowercase().contains(q) ||
                    it.keywords.lowercase().contains(q)
            }
            if (matches.isEmpty()) {
                listContainer.addView(TextView(this).apply {
                    text = "No matching settings."
                    textSize = 13f
                    setTextColor(colorMuted)
                    setPadding(dp(8), dp(16), dp(8), dp(16))
                })
                return
            }
            matches.forEach { item ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    minimumHeight = dp(48)
                    background = roundedBg(colorPill, 12, colorBorder, 1)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                    setOnClickListener {
                        dialog.dismiss()
                        navTab = item.tab
                        item.sectionKey?.let { expandedGlobalSections.add(it) }
                        renderTab()
                    }
                }
                row.addView(TextView(this).apply {
                    text = item.title
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                })
                row.addView(TextView(this).apply {
                    text = item.location
                    textSize = 12f
                    setTextColor(colorBlue)
                    setPadding(0, dp(2), 0, 0)
                })
                listContainer.addView(row)
            }
        }

        populateResults("")
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = populateResults(s?.toString() ?: "")
            override fun afterTextChanged(s: Editable?) = Unit
        })

        dialog.setContentView(card)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.92f).roundToInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun showConfirmRemovePieSliceDialog(slice: PieSliceItem, slot: EdgeSlot = EdgeSlot.MIDDLE) {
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
                updateActivePieSlices(slot) { curSlices, curInner ->
                    val nextList = curSlices.filterNot { it.id == slice.id }
                    nextList to curInner.coerceIn(1, nextList.size.coerceAtLeast(1))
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

    private fun showRenameDialog(slice: PieSliceItem, slot: EdgeSlot = EdgeSlot.MIDDLE) {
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
                updateActivePieSlices(slot) { curSlices, curInner ->
                    curSlices.map { if (it.id == slice.id) it.copy(customLabel = label) else it } to curInner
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

    private fun showActionsSubPickerDialog(title: String, onSelect: (GestureAction) -> Unit) {
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(colorCard, 20, colorBorder, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        hdr.addView(TextView(this).apply {
            text = "$title • Actions"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        hdr.addView(TextView(this).apply {
            text = "Back"
            textSize = 13.5f
            setTextColor(colorBlue)
            setPadding(dp(8), dp(4), dp(4), dp(4))
            setOnClickListener {
                dialog.dismiss()
                showActionPickerDialog(title, onSelect)
            }
        })
        card.addView(hdr)

        fun addGroup(label: String, items: List<ActionType>) {
            card.addView(sectionOverline(label))
            items.chunked(2).forEach { pair ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 0, 0, dp(8))
                }
                pair.forEachIndexed { idx, act ->
                    row.addView(TextView(this).apply {
                        text = "${symbolForAction(act)}  ${act.displayName}"
                        textSize = 13.5f
                        gravity = Gravity.CENTER
                        minimumHeight = dp(48)
                        setTextColor(Color.WHITE)
                        background = roundedBg(colorPill, 50, colorBlue, 1)
                        setPadding(dp(10), dp(10), dp(10), dp(10))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (idx > 0) leftMargin = dp(8)
                        }
                        setOnClickListener {
                            dialog.dismiss()
                            onSelect(GestureAction(act))
                        }
                    })
                }
                card.addView(row)
            }
        }

        addGroup("Scroll", listOf(
            ActionType.SCROLL_UP,
            ActionType.SCROLL_DOWN,
            ActionType.SCROLL_TOP,
            ActionType.SCROLL_BOTTOM
        ))
        addGroup("Clipboard & Text", listOf(
            ActionType.CLIPBOARD_COPY,
            ActionType.CLIPBOARD_PASTE,
            ActionType.CLIPBOARD_CUT,
            ActionType.CLIPBOARD_SELECT_ALL
        ))

        dialog.setContentView(card)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.90f).roundToInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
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
        modeBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(8), 1) })
        modeBar.addView(modePill("Actions") {
            dialog.dismiss()
            showActionsSubPickerDialog(title, onSelect)
        })
        root.addView(modeBar)

        val actionSubSet = setOf(
            ActionType.SCROLL_UP,
            ActionType.SCROLL_DOWN,
            ActionType.SCROLL_TOP,
            ActionType.SCROLL_BOTTOM,
            ActionType.CLIPBOARD_COPY,
            ActionType.CLIPBOARD_PASTE,
            ActionType.CLIPBOARD_CUT,
            ActionType.CLIPBOARD_SELECT_ALL
        )
        val quickActions = ActionType.entries.filter {
            it != ActionType.LAUNCH_APP &&
                it != ActionType.LAUNCH_ACTIVITY &&
                it != ActionType.LAUNCH_SHORTCUT &&
                it != ActionType.NONE &&
                it !in actionSubSet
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

    private class HorizontalEdgeTrackView(
        context: Context,
        private var zone: EdgeZoneConfig,
        private var activeSlot: EdgeSlot = EdgeSlot.MIDDLE
    ) : View(context) {
        private val d = resources.displayMetrics.density
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(22, 27, 38)
            style = Paint.Style.FILL
        }
        private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(34, 211, 238)
            style = Paint.Style.FILL
        }
        private val otherPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(34, 197, 94)
            style = Paint.Style.FILL
        }
        private val offPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(80, 100, 116, 139)
            style = Paint.Style.FILL
        }
        private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(138, 148, 166)
            textSize = 10.5f * d
        }
        private val rect = RectF()
        private val seg = RectF()

        fun updateZone(newZone: EdgeZoneConfig, slot: EdgeSlot = activeSlot) {
            zone = newZone
            activeSlot = slot
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat().coerceAtLeast(40f)
            val barH = 12f * d
            val barTop = 4f * d
            rect.set(0f, barTop, w, barTop + barH)
            canvas.drawRoundRect(rect, barH / 2f, barH / 2f, trackPaint)

            val slots = if (zone.side != EdgeSide.BOTTOM && zone.multiZoneEnabled) {
                EdgeSlot.entries
            } else {
                listOf(EdgeSlot.MIDDLE)
            }

            slots.forEach { slot ->
                val sub = zone.subZoneFor(slot)
                val segW = (w * (sub.lengthPercent / 100f)).coerceAtLeast(10f * d)
                val maxStart = (w - segW).coerceAtLeast(0f)
                val left = maxStart * (sub.offsetPercent / 100f)
                val paint = when {
                    !sub.enabled -> offPaint
                    slot == activeSlot -> activePaint
                    else -> otherPaint
                }
                seg.set(left, barTop, left + segW, barTop + barH)
                canvas.drawRoundRect(seg, barH / 2f, barH / 2f, paint)
            }

            val ty = barTop + barH + 16f * d
            tickPaint.textAlign = Paint.Align.LEFT
            canvas.drawText("0%", 0f, ty, tickPaint)
            tickPaint.textAlign = Paint.Align.CENTER
            canvas.drawText("50%", w / 2f, ty, tickPaint)
            tickPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText("100%", w, ty, tickPaint)
        }
    }

    private class InteractivePiePreviewView(
        context: Context,
        private val edgeSide: EdgeSide,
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
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10.5f, resources.displayMetrics)
        }
        private val textDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textAlign = Paint.Align.CENTER
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10.5f, resources.displayMetrics)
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

            val cx = when (edgeSide) {
                EdgeSide.RIGHT -> width - 24f
                EdgeSide.LEFT -> 24f
                EdgeSide.BOTTOM -> width / 2f
            }
            val cy = when (edgeSide) {
                EdgeSide.BOTTOM -> height - 24f
                else -> height / 2f
            }
            val startAngle = when (edgeSide) {
                EdgeSide.RIGHT -> 90f
                EdgeSide.LEFT -> -90f
                EdgeSide.BOTTOM -> 180f
            }
            val scale = pieScale.coerceIn(0.75f, 1.35f)
            val gap = ringGapScale.coerceIn(0.50f, 1.60f)
            val unit = height / 520f
            val innerR = 112f * unit * scale
            val maxOuter = if (edgeSide == EdgeSide.BOTTOM) height * 0.66f else height * 0.44f
            val outerR = (innerR + 74f * unit * scale * gap).coerceAtMost(maxOuter)

            val innerCount = innerArcCount.coerceIn(1, n)
            val outerCount = (n - innerCount).coerceAtLeast(0)

            fun fillArc(startIdx: Int, count: Int, radius: Float, minDeg: Float, maxDeg: Float) {
                if (count <= 0) return
                if (count == 1) {
                    val rad = Math.toRadians((startAngle + 90f).toDouble())
                    xs[startIdx] = cx + (cos(rad) * radius).toFloat()
                    ys[startIdx] = cy + (sin(rad) * radius).toFloat()
                    return
                }
                val span = maxDeg - minDeg
                for (k in 0 until count) {
                    val deg = startAngle + minDeg + (span * k / (count - 1).toFloat())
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
            when (edgeSide) {
                EdgeSide.RIGHT -> {
                    rect.set(width - 10f, height * 0.25f, width - 4f, height * 0.75f)
                    canvas.drawRoundRect(rect, 3f, 3f, strokePaint)
                }
                EdgeSide.LEFT -> {
                    rect.set(4f, height * 0.25f, 10f, height * 0.75f)
                    canvas.drawRoundRect(rect, 3f, 3f, strokePaint)
                }
                EdgeSide.BOTTOM -> {
                    rect.set(width * 0.28f, height - 10f, width * 0.72f, height - 4f)
                    canvas.drawRoundRect(rect, 3f, 3f, strokePaint)
                }
            }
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

    private class DirectPieEditorView(
        context: Context,
        private val edgeSide: EdgeSide,
        private var slices: List<PieSliceItem>,
        private var innerArcCount: Int,
        private var pieScale: Float,
        private var iconSizeScale: Float,
        private var arcSpread: Float,
        private var ringGapScale: Float,
        private var showLabels: Boolean,
        private var selectedIdx: Int,
        private val iconLoader: (PieSliceItem) -> Drawable?,
        private val symbolProvider: (ActionType) -> String,
        private val onSelectSlice: (Int) -> Unit,
        private val onSwapSlices: (Int, Int) -> Unit,
        private val onMoveToRing: (Int, Boolean) -> Unit,
        private val onRemoveSlice: (Int) -> Unit,
        private val onAddAtRing: (Boolean) -> Unit,
        private val onAppearanceDrag: (Float, Float) -> Unit,
        private val onAppearanceCommit: (Float, Float) -> Unit
    ) : View(context) {

        private val d = resources.displayMetrics.density
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#090C11") }
        private val ringGuidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#243044")
            style = Paint.Style.STROKE
            strokeWidth = 1.4f * d
        }
        private val ringHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(34, 211, 238)
            style = Paint.Style.STROKE
            strokeWidth = 2.6f * d
        }
        private val edgeBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(190, 34, 211, 238)
        }
        private val nodeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#131D2F") }
        private val nodeSelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0C2D3E") }
        private val nodeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            style = Paint.Style.STROKE
            strokeWidth = 1.4f * d
        }
        private val nodeCyanBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(34, 211, 238)
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * d
        }
        private val plusBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A") }
        private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(34, 211, 238) }
        private val handleDarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#083344")
            textAlign = Paint.Align.CENTER
            textSize = 10f * d
            isFakeBoldText = true
        }
        private val trashBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(220, 127, 29, 29) }
        private val trashBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(248, 113, 113)
            style = Paint.Style.STROKE
            strokeWidth = 1.6f * d
        }
        private val iconTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(34, 211, 238)
            textAlign = Paint.Align.CENTER
            textSize = 15f * d
            isFakeBoldText = true
        }
        private val plusTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = 14f * d
            isFakeBoldText = true
        }
        private val subLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textAlign = Paint.Align.CENTER
            textSize = 9.5f * d
        }
        private val rect = RectF()

        private var dragType = 0 // 0=none, 1=slice, 2=innerHandle, 3=outerHandle
        private var dragIdx = -1
        private var dragStartX = 0f
        private var dragStartY = 0f
        private var dragX = 0f
        private var dragY = 0f
        private var dragMoved = false
        private var dropTargetIdx = -1
        private var dropTargetInner: Boolean? = null
        private var overTrash = false

        fun updateAppearance(scale: Float, iconScale: Float, spread: Float, gap: Float) {
            pieScale = scale
            iconSizeScale = iconScale
            arcSpread = spread
            ringGapScale = gap
            invalidate()
        }

        private data class Geo(
            val cx: Float, val cy: Float,
            val innerR: Float, val outerR: Float,
            val badgeR: Float,
            val xs: FloatArray, val ys: FloatArray,
            val plusInX: Float, val plusInY: Float,
            val plusOutX: Float, val plusOutY: Float,
            val hInX: Float, val hInY: Float,
            val hOutX: Float, val hOutY: Float,
            val trashX: Float, val trashY: Float
        )

        private fun computeGeo(): Geo {
            val w = width.toFloat().coerceAtLeast(100f)
            val h = height.toFloat().coerceAtLeast(100f)
            val cx = when (edgeSide) {
                EdgeSide.RIGHT -> w - 18f * d
                EdgeSide.LEFT -> 18f * d
                EdgeSide.BOTTOM -> w / 2f
            }
            val cy = when (edgeSide) {
                EdgeSide.BOTTOM -> h - 18f * d
                else -> h * 0.52f
            }
            val startAngle = when (edgeSide) {
                EdgeSide.RIGHT -> 90f
                EdgeSide.LEFT -> -90f
                EdgeSide.BOTTOM -> 180f
            }
            val scale = pieScale.coerceIn(0.75f, 1.35f)
            val gap = ringGapScale.coerceIn(0.50f, 1.60f)
            val unit = h / 460f
            val innerR = 112f * unit * scale
            val maxOuter = if (edgeSide == EdgeSide.BOTTOM) h * 0.72f else h * 0.44f
            val outerR = (innerR + 74f * unit * scale * gap).coerceAtMost(maxOuter)
            val badgeR = (20f * unit * scale * iconSizeScale.coerceIn(0.60f, 1.40f)).coerceIn(13f * d, 30f * d)

            val n = slices.size
            val xs = FloatArray(n)
            val ys = FloatArray(n)
            val inCnt = innerArcCount.coerceIn(1, n.coerceAtLeast(1))
            val outCnt = (n - inCnt).coerceAtLeast(0)
            val innerHalf = 72f * arcSpread.coerceIn(0.45f, 1.25f)
            val outerHalf = (78f * arcSpread.coerceIn(0.45f, 1.25f)).coerceAtMost(85f)

            fun fillArc(startIdx: Int, count: Int, radius: Float, minDeg: Float, maxDeg: Float) {
                if (count <= 0) return
                if (count == 1) {
                    val rad = Math.toRadians((startAngle + 90f).toDouble())
                    xs[startIdx] = cx + (cos(rad) * radius).toFloat()
                    ys[startIdx] = cy + (sin(rad) * radius).toFloat()
                    return
                }
                val span = maxDeg - minDeg
                for (k in 0 until count) {
                    val deg = startAngle + minDeg + (span * k / (count - 1).toFloat())
                    val rad = Math.toRadians(deg.toDouble())
                    xs[startIdx + k] = cx + (cos(rad) * radius).toFloat()
                    ys[startIdx + k] = cy + (sin(rad) * radius).toFloat()
                }
            }
            fillArc(0, inCnt, innerR, 90f - innerHalf, 90f + innerHalf)
            fillArc(inCnt, outCnt, outerR, 90f - outerHalf, 90f + outerHalf)

            fun ptAt(radius: Float, degOffset: Float): Pair<Float, Float> {
                val rad = Math.toRadians((startAngle + 90f + degOffset).toDouble())
                return (cx + (cos(rad) * radius).toFloat()) to (cy + (sin(rad) * radius).toFloat())
            }
            val (pInX, pInY) = ptAt(innerR, innerHalf + 12f)
            val (pOutX, pOutY) = ptAt(outerR, outerHalf + 10f)
            val (hInX, hInY) = ptAt(innerR, -(innerHalf + 12f))
            val (hOutX, hOutY) = ptAt(outerR, -(outerHalf + 10f))
            val trashX = if (edgeSide == EdgeSide.LEFT) 44f * d else w - 44f * d
            val trashY = h - 30f * d

            return Geo(cx, cy, innerR, outerR, badgeR, xs, ys, pInX, pInY, pOutX, pOutY, hInX, hInY, hOutX, hOutY, trashX, trashY)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, 20f * d, 20f * d, bgPaint)
            if (w <= 0f || h <= 0f) return

            val g = computeGeo()
            when (edgeSide) {
                EdgeSide.RIGHT -> rect.set(w - 8f * d, h * 0.25f, w - 3f * d, h * 0.78f)
                EdgeSide.LEFT -> rect.set(3f * d, h * 0.25f, 8f * d, h * 0.78f)
                EdgeSide.BOTTOM -> rect.set(w * 0.25f, h - 8f * d, w * 0.75f, h - 3f * d)
            }
            canvas.drawRoundRect(rect, 3f * d, 3f * d, edgeBarPaint)

            canvas.drawCircle(g.cx, g.cy, g.innerR, if (dragType == 1 && dragMoved && dropTargetInner == true) ringHighlightPaint else ringGuidePaint)
            canvas.drawCircle(g.cx, g.cy, g.outerR, if (dragType == 1 && dragMoved && dropTargetInner == false) ringHighlightPaint else ringGuidePaint)

            // Ghost '+' nodes
            val plusR = (g.badgeR * 0.82f).coerceAtLeast(12f * d)
            if (innerArcCount < 10 && slices.size < 22) {
                canvas.drawCircle(g.plusInX, g.plusInY, plusR, plusBgPaint)
                canvas.drawCircle(g.plusInX, g.plusInY, plusR, nodeCyanBorder)
                val plusBase = g.plusInY - (plusTextPaint.descent() + plusTextPaint.ascent()) / 2f
                canvas.drawText("+", g.plusInX, plusBase, plusTextPaint)
            }
            if (slices.size < 22) {
                canvas.drawCircle(g.plusOutX, g.plusOutY, plusR, plusBgPaint)
                canvas.drawCircle(g.plusOutX, g.plusOutY, plusR, nodeCyanBorder)
                val plusBase = g.plusOutY - (plusTextPaint.descent() + plusTextPaint.ascent()) / 2f
                canvas.drawText("+", g.plusOutX, plusBase, plusTextPaint)
            }

            fun drawSliceIcon(slice: PieSliceItem, cxPos: Float, cyPos: Float, radius: Float) {
                val appIcon = iconLoader(slice)
                if (appIcon != null) {
                    val half = (radius * 0.62f).roundToInt().coerceAtLeast(8)
                    val l = cxPos.roundToInt() - half
                    val t = cyPos.roundToInt() - half
                    appIcon.setBounds(l, t, l + half * 2, t + half * 2)
                    appIcon.draw(canvas)
                } else {
                    val sym = symbolProvider(slice.action.type)
                    iconTextPaint.textSize = (radius * 0.85f).coerceIn(11f * d, 20f * d)
                    val baseY = cyPos - (iconTextPaint.descent() + iconTextPaint.ascent()) / 2f
                    canvas.drawText(sym, cxPos, baseY, iconTextPaint)
                }
            }

            // Slices
            for (i in slices.indices) {
                if (dragType == 1 && dragMoved && i == dragIdx) continue
                val isSel = (i == selectedIdx) || (dragType == 1 && dragMoved && i == dropTargetIdx)
                canvas.drawCircle(g.xs[i], g.ys[i], g.badgeR, if (isSel) nodeSelPaint else nodeBgPaint)
                canvas.drawCircle(g.xs[i], g.ys[i], g.badgeR, if (isSel) nodeCyanBorder else nodeBorderPaint)
                drawSliceIcon(slices[i], g.xs[i], g.ys[i], g.badgeR)
                if (showLabels) {
                    canvas.drawText(slices[i].displayLabel().take(9), g.xs[i], g.ys[i] + g.badgeR + 11f * d, subLabelPaint)
                }
            }

            // Direct Ring Handles
            val hr = 10f * d
            canvas.drawCircle(g.hInX, g.hInY, hr, handlePaint)
            canvas.drawText("⇄", g.hInX, g.hInY + 3.5f * d, handleDarkPaint)
            canvas.drawCircle(g.hOutX, g.hOutY, hr, handlePaint)
            canvas.drawText("⇄", g.hOutX, g.hOutY + 3.5f * d, handleDarkPaint)

            // Trash zone & dragged slice preview
            if (dragType == 1 && dragMoved && dragIdx in slices.indices) {
                val trR = 22f * d
                canvas.drawCircle(g.trashX, g.trashY, if (overTrash) trR * 1.15f else trR, trashBgPaint)
                canvas.drawCircle(g.trashX, g.trashY, if (overTrash) trR * 1.15f else trR, trashBorderPaint)
                canvas.drawText("✕", g.trashX, g.trashY + 4f * d, iconTextPaint)

                val fr = g.badgeR * 1.18f
                canvas.drawCircle(dragX, dragY, fr, nodeSelPaint)
                canvas.drawCircle(dragX, dragY, fr, nodeCyanBorder)
                drawSliceIcon(slices[dragIdx], dragX, dragY, fr)
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (width <= 0 || height <= 0) return false
            val g = computeGeo()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartX = event.x
                    dragStartY = event.y
                    dragX = event.x
                    dragY = event.y
                    dragMoved = false
                    dropTargetIdx = -1
                    dropTargetInner = null
                    overTrash = false

                    var best = -1
                    var bestD = g.badgeR + 8f * d
                    for (i in slices.indices) {
                        val dist = hypot(event.x - g.xs[i], event.y - g.ys[i])
                        if (dist < bestD) {
                            bestD = dist
                            best = i
                        }
                    }
                    if (best >= 0) {
                        dragType = 1
                        dragIdx = best
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                    if (hypot(event.x - g.hInX, event.y - g.hInY) <= 20f * d) {
                        dragType = 2
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                    if (hypot(event.x - g.hOutX, event.y - g.hOutY) <= 20f * d) {
                        dragType = 3
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                    if (innerArcCount < 10 && slices.size < 22 && hypot(event.x - g.plusInX, event.y - g.plusInY) <= g.badgeR + 10f * d) {
                        onAddAtRing(true)
                        return true
                    }
                    if (slices.size < 22 && hypot(event.x - g.plusOutX, event.y - g.plusOutY) <= g.badgeR + 10f * d) {
                        onAddAtRing(false)
                        return true
                    }
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragType == 0) return false
                    dragX = event.x
                    dragY = event.y
                    val unit = height.toFloat() / 460f
                    if (dragType == 2) {
                        val dist = hypot(event.x - g.cx, event.y - g.cy)
                        val newScale = (dist / (112f * unit)).coerceIn(0.75f, 1.35f)
                        pieScale = newScale
                        onAppearanceDrag(pieScale, ringGapScale)
                        invalidate()
                        return true
                    }
                    if (dragType == 3) {
                        val dist = hypot(event.x - g.cx, event.y - g.cy)
                        val newGap = ((dist - g.innerR) / (74f * unit * pieScale)).coerceIn(0.50f, 1.60f)
                        ringGapScale = newGap
                        onAppearanceDrag(pieScale, ringGapScale)
                        invalidate()
                        return true
                    }
                    if (!dragMoved && hypot(event.x - dragStartX, event.y - dragStartY) > 8f * d) {
                        dragMoved = true
                    }
                    if (dragMoved) {
                        overTrash = hypot(event.x - g.trashX, event.y - g.trashY) <= 30f * d
                        var best = -1
                        var bestD = g.badgeR * 1.85f
                        for (i in slices.indices) {
                            if (i == dragIdx) continue
                            val dist = hypot(event.x - g.xs[i], event.y - g.ys[i])
                            if (dist < bestD) {
                                bestD = dist
                                best = i
                            }
                        }
                        dropTargetIdx = best
                        val radial = hypot(event.x - g.cx, event.y - g.cy)
                        dropTargetInner = radial < (g.innerR + g.outerR) / 2f
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    val t = dragType
                    val idx = dragIdx
                    val moved = dragMoved
                    val target = dropTargetIdx
                    val targetIn = dropTargetInner
                    val trash = overTrash
                    dragType = 0
                    dragIdx = -1
                    dragMoved = false
                    invalidate()

                    if (t == 2 || t == 3) {
                        onAppearanceCommit(pieScale, ringGapScale)
                        return true
                    }
                    if (t == 1 && idx in slices.indices) {
                        if (!moved) {
                            onSelectSlice(idx)
                        } else if (trash) {
                            onRemoveSlice(idx)
                        } else if (target in slices.indices && target != idx) {
                            onSwapSlices(idx, target)
                        } else if (targetIn != null) {
                            val wasIn = idx < innerArcCount
                            if (wasIn != targetIn) {
                                onMoveToRing(idx, targetIn)
                            }
                        }
                    }
                    return true
                }
            }
            return false
        }
    }
}
