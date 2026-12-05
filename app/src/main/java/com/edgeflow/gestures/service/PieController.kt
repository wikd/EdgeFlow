package com.edgeflow.gestures.service

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.ceil

interface PieTimerScheduler {
    fun nowMs(): Long
    fun postDelayed(delayMs: Long, runnable: Runnable)
    fun removeCallbacks(runnable: Runnable)
}

class MainHandlerScheduler(
    private val handler: Handler = Handler(Looper.getMainLooper())
) : PieTimerScheduler {
    override fun nowMs(): Long = SystemClock.uptimeMillis()
    override fun postDelayed(delayMs: Long, runnable: Runnable) {
        handler.postDelayed(runnable, delayMs)
    }
    override fun removeCallbacks(runnable: Runnable) {
        handler.removeCallbacks(runnable)
    }
}

class PieController(
    private val scheduler: PieTimerScheduler = MainHandlerScheduler(),
    private val onStateChanged: ((enabled: Boolean, remainingSeconds: Int) -> Unit)? = null
) {
    private var disabledUntilMs: Long = 0L

    private val reenableRunnable = Runnable {
        disabledUntilMs = 0L
        scheduler.removeCallbacks(countdownTickRunnable)
        onStateChanged?.invoke(true, 0)
    }

    private val countdownTickRunnable = object : Runnable {
        override fun run() {
            if (isEnabled()) return
            val rem = remainingSeconds()
            onStateChanged?.invoke(false, rem)
            if (rem > 0) {
                scheduler.postDelayed(1000L, this)
            }
        }
    }

    fun isEnabled(): Boolean = scheduler.nowMs() >= disabledUntilMs

    fun remainingSeconds(): Int {
        val remMs = (disabledUntilMs - scheduler.nowMs()).coerceAtLeast(0L)
        return ceil(remMs / 1000.0).toInt()
    }

    fun disableTemporarily(durationMs: Long = DEFAULT_DISABLE_MS) {
        scheduler.removeCallbacks(reenableRunnable)
        scheduler.removeCallbacks(countdownTickRunnable)
        val safeDuration = durationMs.coerceAtLeast(0L)
        if (safeDuration == 0L) {
            disabledUntilMs = 0L
            onStateChanged?.invoke(true, 0)
            return
        }
        disabledUntilMs = scheduler.nowMs() + safeDuration
        scheduler.postDelayed(safeDuration, reenableRunnable)
        onStateChanged?.invoke(false, remainingSeconds())
        if (safeDuration > 1000L) {
            scheduler.postDelayed(1000L, countdownTickRunnable)
        }
    }

    fun destroy() {
        scheduler.removeCallbacks(reenableRunnable)
        scheduler.removeCallbacks(countdownTickRunnable)
        disabledUntilMs = 0L
    }

    companion object {
        const val DEFAULT_DISABLE_MS = 5000L
    }
}
