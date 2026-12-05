package com.edgeflow.gestures.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.edgeflow.gestures.data.ConfigRepository
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class AppSearchActivity : Activity() {

    private data class AppEntry(
        val label: String,
        val packageName: String,
        val launchIntent: Intent
    )

    private val bgExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var allApps: List<AppEntry> = emptyList()
    private var filteredApps: List<AppEntry> = emptyList()
    private var useFuzzy: Boolean = true
    private lateinit var adapter: AppAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Color.argb(170, 0, 0, 0)))
        useFuzzy = ConfigRepository.getInstance(this).getConfig().fuzzyAppSearch

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(48), dp(18), dp(18))
            setOnClickListener { finish() }
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#12161E"))
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), Color.parseColor("#283142"))
            }
            setPadding(dp(16), dp(16), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { /* consume */ }
        }

        val searchBox = EditText(this).apply {
            hint = if (useFuzzy) "Fuzzy search apps..." else "Search apps..."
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
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        card.addView(searchBox)

        val listView = ListView(this).apply {
            divider = ColorDrawable(Color.TRANSPARENT)
            dividerHeight = dp(6)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.45f).roundToInt()
            ).apply { topMargin = dp(12) }
        }
        adapter = AppAdapter()
        listView.adapter = adapter
        card.addView(listView)
        root.addView(card)
        setContentView(root)

        searchBox.requestFocus()
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyFilter(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        searchBox.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                filteredApps.firstOrNull()?.let { launchApp(it) }
                true
            } else false
        }

        loadAppsAsync()
    }

    override fun onDestroy() {
        super.onDestroy()
        bgExecutor.shutdownNow()
    }

    private fun loadAppsAsync() {
        bgExecutor.execute {
            val pm = packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val list = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
                .mapNotNull { info ->
                    val pkg = info.activityInfo.packageName
                    val launch = pm.getLaunchIntentForPackage(pkg) ?: return@mapNotNull null
                    AppEntry(
                        label = info.loadLabel(pm).toString(),
                        packageName = pkg,
                        launchIntent = launch
                    )
                }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase() }
            mainHandler.post {
                allApps = list
                applyFilter("")
            }
        }
    }

    private fun applyFilter(rawQuery: String) {
        val q = rawQuery.trim().lowercase()
        filteredApps = if (q.isEmpty()) {
            allApps
        } else if (!useFuzzy) {
            allApps.filter { it.label.lowercase().contains(q) }
        } else {
            allApps.mapNotNull { app ->
                val score = fuzzyScore(app.label.lowercase(), q)
                if (score > 0) app to score else null
            }.sortedByDescending { it.second }.map { it.first }
        }
        adapter.notifyDataSetChanged()
    }

    private fun fuzzyScore(target: String, query: String): Int {
        if (target.startsWith(query)) return 1000 - target.length
        if (target.contains(query)) return 600 - target.indexOf(query)

        // Subsequence matching (e.g. "ytm" -> "YouTube Music")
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
        entry.launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(entry.launchIntent) }
        finish()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

    private val iconCache = mutableMapOf<String, android.graphics.drawable.Drawable?>()

    private class RowHolder(val iconView: ImageView, val labelView: TextView)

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
                val iv = ImageView(this@AppSearchActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply { rightMargin = dp(12) }
                }
                val tv = TextView(this@AppSearchActivity).apply {
                    textSize = 14.5f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                }
                row = LinearLayout(this@AppSearchActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#1A202C"))
                        cornerRadius = dp(14).toFloat()
                    }
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    addView(iv)
                    addView(tv)
                    tag = RowHolder(iv, tv)
                }
                holder = row.tag as RowHolder
            }
            val icon = iconCache.getOrPut(app.packageName) {
                runCatching { packageManager.getApplicationIcon(app.packageName) }.getOrNull()
            }
            if (icon != null) {
                holder.iconView.visibility = View.VISIBLE
                holder.iconView.setImageDrawable(icon)
            } else {
                holder.iconView.visibility = View.GONE
            }
            holder.labelView.text = app.label
            row.setOnClickListener { launchApp(app) }
            return row
        }
    }
}
