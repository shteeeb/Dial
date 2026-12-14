package com.music.bitchord

import com.music.bitchord.ui.screens.headerStretchPx
import com.music.bitchord.ui.screens.stretchedArtScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeaderStretchTest {
    @Test
    fun `at rest the picture keeps its own size`() {
        assertEquals(1f, stretchedArtScale(1000f, headerStretchPx(0f, 0f, 144f)), 0f)
    }

    @Test
    fun `a bounce off the top stretches it as far as the list stands below its place`() {
        assertEquals(80f, headerStretchPx(80f, 0f, 144f), 0f)
        assertEquals(1.08f, stretchedArtScale(1000f, 80f), 0.0001f)
    }

    @Test
    fun `a bounce at the foot of the list leaves it`() {
        assertEquals(0f, headerStretchPx(-80f, 0f, 144f), 0f)
    }

    @Test
    fun `a pull to refresh stretches it, more slowly past the threshold`() {
        assertEquals(72f, headerStretchPx(0f, 0.5f, 144f), 0f)
        assertEquals(144f, headerStretchPx(0f, 1f, 144f), 0f)
        val past = headerStretchPx(0f, 2f, 144f)
        assertTrue(past > 144f && past < 216f)
    }

    @Test
    fun `no picture, no scale`() {
        assertEquals(1f, stretchedArtScale(0f, 80f), 0f)
    }
}
