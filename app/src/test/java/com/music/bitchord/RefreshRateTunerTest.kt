package com.music.bitchord

import com.music.bitchord.ui.performance.FrameRateSampler
import com.music.bitchord.ui.performance.RefreshRateResult
import com.music.bitchord.ui.performance.RefreshRateTuner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshRateTunerTest {
    private val rates = listOf(60, 90, 120, 144, 165)

    /** Runs [tuner] on a phone that answers a request with [display], and gives the requests it made. */
    private fun run(tuner: RefreshRateTuner, display: (Int) -> Float): List<Int> {
        val asked = mutableListOf<Int>()
        while (tuner.settled == null) {
            asked += tuner.askHz
            tuner.measured(display(tuner.askHz))
            check(asked.size < 20) { "never settles: $asked" }
        }
        return asked
    }

    @Test
    fun `a request that is met is kept`() {
        val tuner = RefreshRateTuner(120, rates)
        assertEquals(listOf(120), run(tuner) { 119.88f })
        assertEquals(RefreshRateResult(120, 120), tuner.settled)
    }

    @Test
    fun `a phone that gives its top rate only to an app that asks for nothing`() {
        val tuner = RefreshRateTuner(165, rates)
        assertEquals(listOf(165, 0), run(tuner) { if (it == 0) 165f else 120f })
        assertEquals(RefreshRateResult(0, 165), tuner.settled)
        assertEquals(0, tuner.askHz)
    }

    @Test
    fun `a phone that turns down its top rate and rests at 60 is asked for the next rate`() {
        val tuner = RefreshRateTuner(144, rates)
        assertEquals(listOf(144, 0, 120), run(tuner) { if (it == 120) 120f else 60f })
        assertEquals(RefreshRateResult(120, 120), tuner.settled)
    }

    @Test
    fun `a request that is met in part is kept when nothing beats it`() {
        val tuner = RefreshRateTuner(144, rates)
        assertEquals(listOf(144, 0, 120), run(tuner) { if (it == 144) 120f else 60f })
        assertEquals(RefreshRateResult(144, 120), tuner.settled)
    }

    @Test
    fun `with a ceiling whatever is asked, the ceiling is asked for`() {
        val tuner = RefreshRateTuner(144, rates)
        assertEquals(listOf(144, 0, 120), run(tuner) { 120f })
        assertEquals(RefreshRateResult(120, 120), tuner.settled)
    }

    @Test
    fun `a phone held at 60 is asked for each rate once`() {
        val tuner = RefreshRateTuner(144, rates)
        assertEquals(listOf(144, 0, 120, 90), run(tuner) { 60f })
        assertEquals(RefreshRateResult(0, 60), tuner.settled)
    }

    @Test
    fun `what was found before is asked for first`() {
        val tuner = RefreshRateTuner(165, rates, RefreshRateResult(0, 165))
        assertEquals(listOf(0), run(tuner) { 165f })
        val lower = RefreshRateTuner(144, rates, RefreshRateResult(120, 120))
        assertEquals(listOf(120), run(lower) { 120f })
    }

    @Test
    fun `what was found before is looked for again when it no longer holds`() {
        val tuner = RefreshRateTuner(165, rates, RefreshRateResult(0, 165))
        assertEquals(listOf(0, 165, 0, 144, 120), run(tuner) { 120f })
        assertEquals(RefreshRateResult(120, 120), tuner.settled)
        val same = RefreshRateTuner(165, rates, RefreshRateResult(165, 165))
        assertEquals(listOf(165, 0), run(same) { if (it == 0) 165f else 120f })
    }

    @Test
    fun `no rate is no answer`() {
        val tuner = RefreshRateTuner(120, rates)
        tuner.measured(0f)
        assertNull(tuner.settled)
        assertEquals(120, tuner.askHz)
    }

    @Test
    fun `the display's rate is read through frames the app missed`() {
        val sampler = FrameRateSampler()
        var time = 1L
        var ready = false
        repeat(40) { i ->
            time += 6_060_606L * if (i % 3 == 0) 2 else 1
            ready = sampler.frame(time)
        }
        assertTrue(ready)
        assertEquals(165f, sampler.rate(), 0.5f)
    }

    @Test
    fun `the time between two touches is not a frame`() {
        val sampler = FrameRateSampler()
        assertFalse(sampler.frame(1_000_000L))
        sampler.pause()
        var time = 60_000_000L
        while (!sampler.frame(time)) time += 8_333_333L
        assertEquals(120f, sampler.rate(), 0.5f)
        sampler.reset()
        assertEquals(0f, sampler.rate(), 0f)
    }
}
