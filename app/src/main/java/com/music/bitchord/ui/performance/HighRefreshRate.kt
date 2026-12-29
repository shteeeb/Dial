package com.music.bitchord.ui.performance

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The High Refresh Rate setting at work on [activity]'s window: makes the
 * request [RefreshRateTuner] picks, counts frames while a finger scrolls, and
 * goes on to the next request until one is settled on. After that nothing is
 * counted until the app is next brought to the front.
 */
class HighRefreshRate(private val activity: Activity) {
    private var view: View? = null
    private var tuner: RefreshRateTuner? = null
    private val sampler = FrameRateSampler()
    private var counting = false
    private var countFrom = 0L
    private var countUntil = 0L

    private val onFrame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val now = System.nanoTime()
            if (now > countUntil || tuner?.settled != null || tuner == null) {
                counting = false
                sampler.pause()
                return
            }
            if (now >= countFrom && sampler.frame(frameTimeNanos)) {
                measured(sampler.rate())
                sampler.reset()
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    /** Applies the setting. Called again when it changes. */
    fun apply(enabled: Boolean, chosen: Int, composeView: View) {
        view = composeView
        sampler.reset()
        if (!enabled) {
            tuner = null
            _running.value = null
            request(0)
            return
        }
        val display = composeView.display
        val hz = display.resolvePerformanceRefreshRate(chosen)
        val remembered = AppSettings.refreshRateFound(hz)
        tuner = RefreshRateTuner(hz, display.supportedPerformanceRefreshRates(), remembered)
        _running.value = null
        request(tuner!!.askHz)
    }

    /** The app is back in front: a phone's limits can have changed meanwhile, so what was found is checked once more. */
    fun checkAgain() {
        val before = tuner ?: return
        val settled = before.settled ?: return
        val display = view?.display ?: return
        sampler.reset()
        tuner = RefreshRateTuner(before.chosenHz, display.supportedPerformanceRefreshRates(), settled)
    }

    /** Every touch on the window. Only a finger that moves has the display at its full rate. */
    fun touch(event: MotionEvent) {
        val tuner = tuner ?: return
        if (tuner.settled != null) return
        val now = System.nanoTime()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> countFrom = maxOf(countFrom, now + RISE_NANOS)
            MotionEvent.ACTION_MOVE -> {
                if (!counting) {
                    // Saving power, or hot: what the display does now is not what it can do.
                    if (!activity.hasWindowFocus() || heldDown()) return
                    counting = true
                    Choreographer.getInstance().postFrameCallback(onFrame)
                }
                countUntil = now + AFTER_MOVE_NANOS
            }
        }
    }

    private fun measured(hz: Float) {
        val tuner = tuner ?: return
        val asked = tuner.askHz
        tuner.measured(hz)
        TrackLog.i(TAG, "asked ${name(asked)}, frames came at ${"%.1f".format(java.util.Locale.ROOT, hz)}Hz; " +
            (tuner.settled?.let { "settled on ${name(it.askHz)} at ${it.runningHz}Hz" } ?: "next: ${name(tuner.askHz)}"))
        if (tuner.askHz != asked) {
            request(tuner.askHz)
            countFrom = System.nanoTime() + SWITCH_NANOS
        }
        tuner.settled?.let {
            _running.value = it.runningHz
            AppSettings.setRefreshRateFound(tuner.chosenHz, it)
        }
    }

    private fun name(askHz: Int) = if (askHz == 0) "for nothing" else "for ${askHz}Hz"

    private fun heldDown(): Boolean {
        val power = activity.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return power.isPowerSaveMode ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE)
    }

    /**
     * Asks the window for [askHz], or takes every request back with 0. The
     * resolution is never changed: the mode named has the one in use.
     */
    private fun request(askHz: Int) {
        val view = view ?: return
        val window = activity.window
        window.attributes = window.attributes.apply {
            preferredRefreshRate = askHz.toFloat()
            // The mode as well as the rate. A preferred rate is only a vote,
            // and several phones answer it with their everyday ceiling.
            preferredDisplayModeId = if (askHz > 0) view.display.performanceModeId(askHz) else 0
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            window.setFrameRatePowerSavingsBalanced(askHz == 0)
            view.requestedFrameRate = if (askHz > 0) askHz.toFloat() else View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT
        }
    }

    companion object {
        private const val TAG = "Display"

        /** From a finger coming down to the display being at its full rate. */
        private const val RISE_NANOS = 150_000_000L

        /** How long a display is given to answer a new request. */
        private const val SWITCH_NANOS = 700_000_000L

        /** A list let go of runs on, and the display with it. */
        private const val AFTER_MOVE_NANOS = 300_000_000L

        private val _running = MutableStateFlow<Int?>(null)

        /** The rate the display was measured at with the setting on, or null until it has been. */
        val running: StateFlow<Int?> = _running.asStateFlow()
    }
}
