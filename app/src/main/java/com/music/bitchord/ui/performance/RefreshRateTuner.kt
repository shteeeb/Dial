package com.music.bitchord.ui.performance

import kotlin.math.abs
import kotlin.math.roundToInt

/** A request and the rate the display was seen to run at with it. [askHz] is 0 for no request at all. */
data class RefreshRateResult(val askHz: Int, val runningHz: Int)

/**
 * Finds the request that gives the fastest display, up to the rate chosen.
 *
 * A request for a rate can be what holds a display down. A 165Hz OnePlus ran
 * at 120Hz for as long as the app asked for 165, and at 165Hz when it asked
 * for nothing. Other phones do the opposite: they turn down 144Hz, and with
 * no request leave the app at 60. And a display's own word is no help, since
 * that OnePlus named its 165Hz mode as the one in use while it ran at 120.
 *
 * So each request is tried and what it gives is measured ([FrameRateSampler]):
 *  1. the rate chosen;
 *  2. no request;
 *  3. the display's lower rates, fastest first, down to the best that has
 *     been seen.
 *
 * The first to reach the rate chosen is kept; failing that, the best one. Of
 * two that give the same, a request the display meets goes first: an iQOO
 * with a 144Hz screen and no request gave 120 to one page and 60 to the next.
 * Then no request, and last one it answers with less.
 * What was found the last time ([remembered]) is tried before any of them,
 * and kept if it still gives what it gave.
 */
class RefreshRateTuner(
    val chosenHz: Int,
    private val supportedHz: List<Int>,
    private val remembered: RefreshRateResult? = null,
) {
    private val seen = mutableListOf<RefreshRateResult>()
    private var checkingRemembered = remembered != null

    /** The request that should stand now: a rate, or 0 for none. */
    var askHz: Int = remembered?.askHz ?: chosenHz
        private set

    /** What was settled on, or null while requests are still being tried. */
    var settled: RefreshRateResult? = null
        private set

    /** Takes the rate the display ran at with [askHz] standing, and picks the next request. */
    fun measured(hz: Float) {
        if (settled != null || hz <= 0f) return
        val result = RefreshRateResult(askHz, nearest(hz))
        if (result.runningHz.reaches(chosenHz)) return settle(result)
        if (checkingRemembered) {
            checkingRemembered = false
            if (result.runningHz.reaches(remembered!!.runningHz)) return settle(result)
            // The phone has changed its ways since: a new limit, or one gone.
            askHz = chosenHz
            if (result.askHz != chosenHz) return
        }
        seen += result
        val best = seen.maxOf { it.runningHz }
        val next = (listOf(0) + supportedHz.filter { it in (EVERYDAY_HZ + 1) until chosenHz && it + RATE_MARGIN_HZ >= best }.sortedDescending())
            .firstOrNull { ask -> seen.none { it.askHz == ask } }
        if (next != null) {
            askHz = next
            return
        }
        val ties = seen.filter { best - it.runningHz <= RATE_MARGIN_HZ }
        settle(ties.find { it.askHz > EVERYDAY_HZ && it.runningHz.reaches(it.askHz) } ?: ties.find { it.askHz == 0 } ?: ties.first())
    }

    private fun settle(result: RefreshRateResult) {
        askHz = result.askHz
        settled = result
    }

    /** Rates are measured, and are no round numbers to begin with (119.88): the mode's name is the one to say. */
    private fun nearest(hz: Float): Int =
        supportedHz.minByOrNull { abs(it - hz) }?.takeIf { abs(it - hz) <= it * MODE_TOLERANCE } ?: hz.roundToInt()

    private fun Int.reaches(hz: Int): Boolean = this + RATE_MARGIN_HZ >= hz

    private companion object {
        const val RATE_MARGIN_HZ = 2

        /** What a display gives anyway. To ask for it could only hold the app down. */
        const val EVERYDAY_HZ = 60
        const val MODE_TOLERANCE = 0.04f
    }
}

/**
 * The rate the app's frames are given at, from the times they are given.
 *
 * Only frames under a moving finger count: a display rests at 50 or 60Hz a
 * few seconds after the last touch, whatever was asked of it.
 */
class FrameRateSampler {
    private val gaps = ArrayList<Long>()
    private var last = 0L

    /** Takes a frame's time. True once there are enough to say a rate. */
    fun frame(nanos: Long): Boolean {
        val gap = nanos - last
        if (last != 0L && gap in 1 until MAX_GAP_NANOS) gaps += gap
        last = nanos
        return gaps.size >= NEEDED
    }

    /** The finger is up, or the display is busy changing: the next frame's gap is not a frame's. */
    fun pause() {
        last = 0L
    }

    fun reset() {
        gaps.clear()
        last = 0L
    }

    /**
     * Frames a second, or 0 with too few frames to say. From a gap shorter
     * than most: an app that misses frames has gaps of two and three, and it
     * is the display's rate that is asked for.
     */
    fun rate(): Float {
        if (gaps.size < NEEDED) return 0f
        return 1_000_000_000f / gaps.sorted()[gaps.size * 3 / 10]
    }

    private companion object {
        const val NEEDED = 30
        const val MAX_GAP_NANOS = 100_000_000L
    }
}
