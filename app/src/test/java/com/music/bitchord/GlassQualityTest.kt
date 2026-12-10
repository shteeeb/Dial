package com.music.bitchord

import com.music.bitchord.data.settings.GlassQuality
import org.junit.Assert.assertEquals
import org.junit.Test

class GlassQualityTest {

    @Test
    fun `new style glass is drawn at the quality's own resolution`() {
        assertEquals(0.5f, GlassQuality.LOW.scaleFor(1f))
        assertEquals(0.75f, GlassQuality.MEDIUM.scaleFor(1f))
        assertEquals(1f, GlassQuality.HIGH.scaleFor(1f))
    }

    @Test
    fun `glass that is drawn coarser already is left as it is`() {
        GlassQuality.entries.forEach { assertEquals(0.33f, it.scaleFor(0.33f)) }
    }

    @Test
    fun `nothing saved means high, which is how the glass was before the setting`() {
        assertEquals(GlassQuality.HIGH, GlassQuality.fromSaved(null))
        assertEquals(GlassQuality.HIGH, GlassQuality.fromSaved("ULTRA"))
        assertEquals(GlassQuality.LOW, GlassQuality.fromSaved("LOW"))
    }
}
