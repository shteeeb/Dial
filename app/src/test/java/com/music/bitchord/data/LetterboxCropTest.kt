package com.music.bitchord.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [LetterboxCrop.letterboxBounds] reads whole rows and columns now. It must
 * find the same bounds as the getPixel version it replaced: that version is
 * kept here as [reference].
 */
class LetterboxCropTest {

    private class Frame(val w: Int, val h: Int, val px: IntArray) {
        fun at(x: Int, y: Int) = px[y * w + x]
        fun row(y: Int) = IntArray(w) { at(it, y) }
        fun column(x: Int) = IntArray(h) { at(x, it) }
        fun bounds() = LetterboxCrop.letterboxBounds(w, h, ::row, ::column)
    }

    private fun gray(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v

    /** A [w] by [h] frame of [fill], with black bars of [barTop]/[barBottom] rows and [barSide] columns. */
    private fun frame(w: Int, h: Int, fill: (Int, Int) -> Int, barTop: Int = 0, barBottom: Int = 0, barSide: Int = 0) =
        Frame(w, h, IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            if (y < barTop || y >= h - barBottom || x < barSide || x >= w - barSide) gray(3) else fill(x, y)
        })

    @Test
    fun `a 4-3 frame with 16-9 bars is cut to the picture`() {
        val f = frame(480, 360, { _, _ -> gray(120) }, barTop = 45, barBottom = 45)
        assertArrayEquals(intArrayOf(0, 45, 480, 270), f.bounds())
        assertArrayEquals(reference(f), f.bounds())
    }

    @Test
    fun `side bars too`() {
        val f = frame(480, 360, { _, _ -> gray(200) }, barSide = 60)
        assertArrayEquals(intArrayOf(60, 0, 360, 360), f.bounds())
    }

    @Test
    fun `an ordinary album cover is left as it is`() {
        val f = frame(544, 544, { x, y -> gray((x * 7 + y * 3) % 256) })
        assertNull(f.bounds())
        assertNull(reference(f))
    }

    @Test
    fun `dark content is not taken for a bar`() {
        // A night scene: dark, with a few lit pixels on each line at the sampled places.
        val f = frame(480, 360, { x, y -> if (x % 20 == 0 || y % 15 == 0) gray(40) else gray(5) })
        assertNull(f.bounds())
        assertNull(reference(f))
        // An all-black frame is trimmed to its middle third, as before.
        val black = frame(480, 360, { _, _ -> gray(0) })
        assertArrayEquals(reference(black), black.bounds())
    }

    @Test
    fun `small images are left alone`() {
        assertNull(frame(15, 15, { _, _ -> gray(0) }).bounds())
        val tiny = frame(16, 16, { _, _ -> gray(100) }, barTop = 3, barBottom = 3)
        assertArrayEquals(reference(tiny), tiny.bounds())
    }

    @Test
    fun `random frames give the same bounds as the getPixel version`() {
        val r = kotlin.random.Random(5)
        repeat(300) {
            val w = r.nextInt(16, 200); val h = r.nextInt(16, 200)
            val noise = r.nextInt(0, 30)
            val f = frame(
                w, h, { _, _ -> gray(r.nextInt(0, 40 + noise)) },
                barTop = r.nextInt(0, h / 3 + 2), barBottom = r.nextInt(0, h / 3 + 2), barSide = r.nextInt(0, w / 3 + 2),
            )
            val expected = reference(f)
            val actual = f.bounds()
            if (expected == null) assertNull(actual) else assertArrayEquals(expected, actual)
        }
        assertEquals(0, 0)
    }

    /** The bounds as LetterboxCrop found them with one getPixel call for each sample. */
    private fun reference(f: Frame): IntArray? {
        val w = f.w; val h = f.h
        if (w < 16 || h < 16) return null
        fun isBar(row: Int, horizontal: Boolean): Boolean {
            val length = if (horizontal) w else h
            val step = (length / 24).coerceAtLeast(1)
            var i = 0
            while (i < length) {
                val p = if (horizontal) f.at(i, row) else f.at(row, i)
                if (((p shr 16) and 0xFF) > 18 || ((p shr 8) and 0xFF) > 18 || (p and 0xFF) > 18) return false
                i += step
            }
            return true
        }
        var top = 0
        while (top < h / 3 && isBar(top, true)) top++
        var bottom = h - 1
        while (bottom > h * 2 / 3 && isBar(bottom, true)) bottom--
        var left = 0
        while (left < w / 3 && isBar(left, false)) left++
        var right = w - 1
        while (right > w * 2 / 3 && isBar(right, false)) right--
        val cropW = right - left + 1
        val cropH = bottom - top + 1
        if (cropW >= w - 4 && cropH >= h - 4) return null
        return intArrayOf(left, top, cropW, cropH)
    }
}
