package com.edgeflow.gestures.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

class FlowRecentsOverlay(
    private val context: Context,
    private val windowManager: WindowManager
) {
    private var backdrop: FrameLayout? = null
    private var isAdded = false
    private var isShowing = false

    private val layoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show(
        recentPackages: List<String>,
        anchorX: Float,
        anchorY: Float,
        screenWidth: Int,
        screenHeight: Int
    ) {
        val pm = context.packageManager
        val items = recentPackages.mapNotNull { pkg ->
            val launch = pm.getLaunchIntentForPackage(pkg) ?: return@mapNotNull null
            val label = runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
            val icon = runCatching { pm.getApplicationIcon(pkg) }.getOrNull()
            Triple(pkg, label, icon to launch)
        }.take(6)

        val root = backdrop ?: FrameLayout(context).apply {
            setBackgroundColor(Color.argb(90, 0, 0, 0))
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    dismiss()
                    true
                } else false
            }
        }.also { backdrop = it }

        root.removeAllViews()

        val boxWidth = dp(230)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EE12161E"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#56C2FF"))
            }
            setPadding(dp(12), dp(12), dp(12), dp(10))
            setOnTouchListener { _, _ -> true }
        }

        card.addView(TextView(context).apply {
            text = "Flow Recents"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#56C2FF"))
            setPadding(dp(4), 0, dp(4), dp(8))
        })

        if (items.isEmpty()) {
            card.addView(TextView(context).apply {
                text = "No recent apps yet"
                textSize = 13f
                setTextColor(Color.parseColor("#94A3B8"))
                setPadding(dp(6), dp(8), dp(6), dp(8))
            })
        } else {
            items.forEach { (_, label, pair) ->
                val (icon, launchIntent) = pair
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#1A202C"))
                        cornerRadius = dp(12).toFloat()
                    }
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                    setOnClickListener {
                        dismiss()
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(launchIntent) }
                    }
                }
                if (icon != null) {
                    row.addView(ImageView(context).apply {
                        setImageDrawable(icon)
                        layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply {
                            rightMargin = dp(10)
                        }
                    })
                }
                row.addView(TextView(context).apply {
                    text = label
                    textSize = 13.5f
                    setTextColor(Color.WHITE)
                    maxLines = 1
                })
                card.addView(row)
            }
        }

        val estimatedH = dp(44) + (items.size.coerceAtLeast(1) * dp(46))
        val margin = dp(14)
        val left = (anchorX - boxWidth / 2f).roundToInt()
            .coerceIn(margin, (screenWidth - boxWidth - margin).coerceAtLeast(margin))
        val top = (anchorY - estimatedH / 2f).roundToInt()
            .coerceIn(dp(36), (screenHeight - estimatedH - margin).coerceAtLeast(dp(36)))

        val cardParams = FrameLayout.LayoutParams(boxWidth, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = left
            topMargin = top
        }
        root.addView(card, cardParams)
        root.visibility = View.VISIBLE

        if (!isAdded) {
            runCatching {
                windowManager.addView(root, layoutParams)
                isAdded = true
            }
        }
        isShowing = true
    }

    fun dismiss() {
        if (isShowing) {
            backdrop?.visibility = View.GONE
            backdrop?.removeAllViews()
            isShowing = false
        }
    }

    fun trimMemory() {
        if (!isShowing) {
            backdrop?.removeAllViews()
        }
    }

    fun destroy() {
        val view = backdrop
        if (isAdded && view != null) {
            runCatching { windowManager.removeViewImmediate(view) }
        }
        isAdded = false
        isShowing = false
        backdrop = null
    }

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).roundToInt()
}
