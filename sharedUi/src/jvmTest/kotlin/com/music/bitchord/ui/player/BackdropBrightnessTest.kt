package com.music.bitchord.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The brightness that picks the ink over a card-sized sleeve's blurred backdrop. */
class BackdropBrightnessTest {
    private val size = 40
    private val white = 0xFFFFFFFF.toInt()
    private val magenta = 0xFFA82A5C.toInt()
    private val black = 0xFF000000.toInt()

    private fun cover(colour: (x: Int, y: Int) -> Int) =
        IntArray(size * size) { colour(it % size, it / size) }

    private fun dark(pixels: IntArray, aspect: Float = 0.46f) =
        bandInkIsDark(blurredBackdropBrightness(pixels, size, size, aspect), wasDark = false)

    @Test
    fun theMeshKeepsLightInkUnderAFullScreenCover() {
        // Issue 239: in the Legacy style the controls are below the cover, on the mesh.
        assertEquals(0f, backdropVerdict(coverBehind = true, meshUnderControls = true, ofBlur = 0.9f))
    }

    @Test
    fun theCoverAnswersWhereItIsBehindTheControls() {
        assertEquals(null, backdropVerdict(coverBehind = true, meshUnderControls = false, ofBlur = 0.9f))
        assertEquals(0.9f, backdropVerdict(coverBehind = false, meshUnderControls = false, ofBlur = 0.9f))
    }

    @Test
    fun aWhiteBackdropTakesDarkInk() {
        assertTrue(dark(cover { _, _ -> white }))
    }

    @Test
    fun aMiddleToneBackdropKeepsLightInk() {
        assertFalse(dark(cover { _, _ -> magenta }))
    }

    @Test
    fun onlyWhatIsBehindTheControlsCounts() {
        // Upright, the window shows the middle strip, and the controls its lower half.
        assertFalse(dark(cover { x, y -> if (y >= size / 2 && x in 11..28) black else white }))
        assertTrue(dark(cover { x, y -> if (y >= size / 2 && x in 11..28) white else black }))
    }

    @Test
    fun onItsSideTheControlsAreOnTheRight() {
        assertTrue(dark(cover { x, _ -> if (x >= size / 2) white else black }, aspect = 2.2f))
        assertFalse(dark(cover { x, _ -> if (x >= size / 2) black else white }, aspect = 2.2f))
    }
}
