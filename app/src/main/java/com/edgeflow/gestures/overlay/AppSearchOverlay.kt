package com.edgeflow.gestures.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.LruCache
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class AppSearchOverlay(
    private val context: Context,
    private val windowManager: WindowManager
) {
    private data class AppEntry(
        val label: String,
        val labelLower: String,
        val packageName: String,
        val launchIntent: Intent
    )

    private val bgExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    private var allApps: List<AppEntry> = emptyList()
    private var filteredApps: List<AppEntry> = emptyList()
    private val iconCache = LruCache<String, Drawable>(48)
    private val rowBgColor = Color.parseColor("#1A202C")
    private var useFuzzy: Boolean = true
    @Volatile private var isLoading = false

    private var rootView: FrameLayout? = null
    private var searchInput: EditText? = null
    private var adapter: AppAdapter? = null
    private var isAdded = false
    private var isShowing = false

    private val layoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
    }

    private fun preloadAppsAsync() {
        if (isLoading) return
        isLoading = true
        bgExecutor.execute {
            val pm = context.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val list = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
                .mapNotNull { info ->
                    val pkg = info.activityInfo.packageName
                    val launch = pm.getLaunchIntentForPackage(pkg) ?: return@mapNotNull null
                    val label = info.loadLabel(pm).toString()
                    AppEntry(
                        label = label,
                        labelLower = label.lowercase(),
                        packageName = pkg,
                        launchIntent = launch
                    )
                }
                .distinctBy { it.packageName }
                .sortedBy { it.labelLower }
            mainHandler.post {
                isLoading = false
                allApps = list
                if (isShowing) applyFilter(searchInput?.text?.toString().orEmpty())
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show(fuzzy: Boolean) {
        useFuzzy = fuzzy
        if (allApps.isEmpty()) preloadAppsAsync()

        val root = rootView ?: buildView().also { rootView = it }
        searchInput?.apply {
            hint = if (useFuzzy) "Fuzzy search apps..." else "Search apps..."
            setText("")
        }
        applyFilter("")
        root.visibility = View.VISIBLE

        if (!isAdded) {
            runCatching {
                windowManager.addView(root, layoutParams)
                isAdded = true
            }
        }
        isShowing = true

        mainHandler.postDelayed({
            searchInput?.let { et ->
                et.requestFocus()
                imm.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
            }
        }, 60L)
    }

    fun dismiss() {
        if (isShowing) {
            searchInput?.let { imm.hideSoftInputFromWindow(it.windowToken, 0) }
            rootView?.visibility = View.GONE
            isShowing = false
        }
    }

    fun trimMemory() {
        if (!isShowing) {
            allApps = emptyList()
            filteredApps = emptyList()
            iconCache.evictAll()
        }
    }

    fun destroy() {
        mainHandler.removeCallbacksAndMessages(null)
        val view = rootView
        if (isAdded && view != null) {
            runCatching { windowManager.removeViewImmediate(view) }
        }
        isAdded = false
        isShowing = false
        rootView = null
        iconCache.evictAll()
        bgExecutor.shutdownNow()
    }

    private fun buildView(): FrameLayout {
        val root = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    dismiss()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setBackgroundColor(Color.argb(150, 0, 0, 0))
            setOnClickListener { dismiss() }
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EE12161E"))
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), Color.parseColor("#283142"))
            }
            setPadding(dp(16), dp(16), dp(16), dp(12))
            setOnClickListener { /* consume */ }
        }

        val et = EditText(context).apply {
            hint = "Search apps..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            textSize = 15f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1A202C"))
                cornerRadius = dp(50).toFloat()
                setStroke(dp(1), Color.parseColor("#56C2FF"))
            }
            setPadding(dp(18), dp(11), dp(18), dp(11))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    applyFilter(s?.toString().orEmpty())
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
            setOnEditorActionListener { _, actionId, event ->
                if (actionId == EditorInfo.IME_ACTION_GO ||
                    (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                ) {
                    filteredApps.firstOrNull()?.let { launchApp(it) }
                    true
                } else false
            }
        }
        searchInput = et
        card.addView(et)

        val listView = ListView(context).apply {
            divider = ColorDrawable(Color.TRANSPARENT)
            dividerHeight = dp(6)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (context.resources.displayMetrics.heightPixels * 0.36f).roundToInt()
            ).apply { topMargin = dp(10) }
        }
        val appAdapter = AppAdapter()
        adapter = appAdapter
        listView.adapter = appAdapter
        card.addView(listView)

        val cardParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            leftMargin = dp(18)
            rightMargin = dp(18)
            topMargin = dp(56)
        }
        root.addView(card, cardParams)
        return root
    }

    private fun applyFilter(rawQuery: String) {
        val q = rawQuery.trim().lowercase()
        filteredApps = if (q.isEmpty()) {
            allApps
        } else if (!useFuzzy) {
            allApps.filter { it.labelLower.contains(q) }
        } else {
            allApps.mapNotNull { app ->
                val score = fuzzyScore(app.labelLower, q)
                if (score > 0) app to score else null
            }.sortedByDescending { it.second }.map { it.first }
        }
        adapter?.notifyDataSetChanged()
    }

    private fun fuzzyScore(target: String, query: String): Int {
        if (target.startsWith(query)) return 1000 - target.length
        if (target.contains(query)) return 600 - target.indexOf(query)

        var qi = 0
        var ti = 0
        var consecutive = 0
        var score = 0
        while (qi < query.length && ti < target.length) {
            if (query[qi] == target[ti]) {
                score += 10 + consecutive * 5
                if (ti == 0 || target[ti - 1] == ' ') score += 15
                consecutive++
                qi++
            } else {
                consecutive = 0
            }
            ti++
        }
        return if (qi == query.length) score else 0
    }

    private fun launchApp(entry: AppEntry) {
        dismiss()
        entry.launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(entry.launchIntent) }
    }

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).roundToInt()

    private class RowHolder(
        val iconView: ImageView,
        val labelView: TextView,
        var boundEntry: AppEntry? = null
    )

    private inner class AppAdapter : BaseAdapter() {
        override fun getCount(): Int = filteredApps.size
        override fun getItem(position: Int): Any = filteredApps[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val app = filteredApps[position]
            val row: LinearLayout
            val holder: RowHolder
            if (convertView is LinearLayout && convertView.tag is RowHolder) {
                row = convertView
                holder = convertView.tag as RowHolder
            } else {
                val iconView = ImageView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(12) }
                }
                val labelView = TextView(context).apply {
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                }
                holder = RowHolder(iconView, labelView)
                row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = GradientDrawable().apply {
                        setColor(rowBgColor)
                        cornerRadius = dp(14).toFloat()
                    }
                    setPadding(dp(12), dp(9), dp(12), dp(9))
                    addView(iconView)
                    addView(labelView)
                    tag = holder
                    setOnClickListener { holder.boundEntry?.let { launchApp(it) } }
                }
            }
            holder.boundEntry = app
            holder.labelView.text = app.label
            val cachedIcon = iconCache.get(app.packageName) ?: runCatching {
                context.packageManager.getApplicationIcon(app.packageName).also {
                    iconCache.put(app.packageName, it)
                }
            }.getOrNull()
            if (cachedIcon != null) {
                holder.iconView.visibility = View.VISIBLE
                holder.iconView.setImageDrawable(cachedIcon)
            } else {
                holder.iconView.visibility = View.GONE
            }
            return row
        }
    }
}
