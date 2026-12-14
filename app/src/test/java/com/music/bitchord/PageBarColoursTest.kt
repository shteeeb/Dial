package com.music.bitchord

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.music.bitchord.ui.components.BAR_ACCENT_CONTRAST
import com.music.bitchord.ui.components.PageColours
import com.music.bitchord.ui.components.barAccentTone
import com.music.bitchord.ui.player.inkContrast
import com.music.bitchord.ui.player.panelRestFill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bars over a page in its own colours: their accent, and the player panel's fill. */
class PageBarColoursTest {
    // A yellow page: the bars filled with its accent darkened, its wash darker still.
    private val page = PageColours(fill = Color(0xFF6E5A00), line = Color(0xFFB89500), wash = Color(0xFF2B2300))

    @Test
    fun `the accent shows on the bar's own fill`() {
        val tone = barAccentTone(page, filled = true)
        assertTrue(inkContrast(tone, page.fill) >= BAR_ACCENT_CONTRAST)
        // Still the page's yellow, not white or another hue.
        assertTrue(tone.red > tone.blue && tone.green > tone.blue)
    }

    @Test
    fun `the accent of a see-through bar is the page's own where it already shows`() {
        assertEquals(page.line, barAccentTone(page, filled = false))
    }

    @Test
    fun `the accent is never flipped to a dark shade`() {
        // A fill that white words only just read on, as a bright page's can be.
        val edge = Color(0xFF767676)
        val tone = barAccentTone(page.copy(fill = edge), filled = true)
        assertTrue(tone.luminance() > page.line.luminance())
        assertTrue(inkContrast(tone, edge) >= BAR_ACCENT_CONTRAST)
        // A light wash behind a see-through bar: the page's colour as it is.
        assertEquals(page.line, barAccentTone(page.copy(wash = Color(0xFFF2EBC8)), filled = false))
    }

    @Test
    fun `the panel rests in the pill's colour`() {
        assertEquals(page.fill, panelRestFill(page.fill, page.wash, glass = false))
        assertEquals(page.wash, panelRestFill(Color.DarkGray, page.wash, glass = true))
        assertEquals(Color.DarkGray, panelRestFill(Color.DarkGray, null, glass = true))
    }
}
