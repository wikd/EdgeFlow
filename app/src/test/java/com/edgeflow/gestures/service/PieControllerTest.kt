package com.edgeflow.gestures.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PieControllerTest {

    private class FakeTimerScheduler : PieTimerScheduler {
        private var currentMs = 1000L
        private val tasks = mutableListOf<Pair<Long, Runnable>>()

        override fun nowMs(): Long = currentMs

        override fun postDelayed(delayMs: Long, runnable: Runnable) {
            tasks.add((currentMs + delayMs) to runnable)
        }

        override fun removeCallbacks(runnable: Runnable) {
            tasks.removeAll { it.second === runnable }
        }

        fun advanceTimeBy(deltaMs: Long) {
            val target = currentMs + deltaMs
            while (true) {
                val next = tasks.filter { it.first <= target }.minByOrNull { it.first } ?: break
                tasks.remove(next)
                currentMs = next.first
                next.second.run()
            }
            currentMs = target
        }
    }

    @Test
    fun disableTemporarily_blocksAndAutoReenablesAfter5Seconds() {
        val scheduler = FakeTimerScheduler()
        val states = mutableListOf<Pair<Boolean, Int>>()
        val controller = PieController(scheduler) { enabled, rem -> states.add(enabled to rem) }

        assertTrue(controller.isEnabled())

        controller.disableTemporarily(5000L)
        assertFalse(controller.isEnabled())
        assertEquals(5, controller.remainingSeconds())

        scheduler.advanceTimeBy(4999L)
        assertFalse(controller.isEnabled())

        scheduler.advanceTimeBy(1L)
        assertTrue(controller.isEnabled())
        assertEquals(0, controller.remainingSeconds())
        assertTrue(states.last().first)
    }

    @Test
    fun repeatedDoubleTap_resetsFiveSecondTimer() {
        val scheduler = FakeTimerScheduler()
        val controller = PieController(scheduler)

        controller.disableTemporarily(5000L)
        scheduler.advanceTimeBy(3000L)
        assertFalse(controller.isEnabled())

        // Second double-tap at t+3000ms resets window to t+8000ms
        controller.disableTemporarily(5000L)
        scheduler.advanceTimeBy(2000L) // t+5000ms
        assertFalse(controller.isEnabled())

        scheduler.advanceTimeBy(2999L) // t+7999ms
        assertFalse(controller.isEnabled())

        scheduler.advanceTimeBy(1L) // t+8000ms
        assertTrue(controller.isEnabled())
    }

    @Test
    fun destroy_cancelsPendingTimer() {
        val scheduler = FakeTimerScheduler()
        val controller = PieController(scheduler)

        controller.disableTemporarily(5000L)
        assertFalse(controller.isEnabled())

        controller.destroy()
        assertTrue(controller.isEnabled())
    }
}
