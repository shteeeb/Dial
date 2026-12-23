package com.music.bitchord

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.music.bitchord.ui.components.accentMenuColors
import com.music.bitchord.ui.components.googleMenuFill
import com.music.bitchord.ui.components.googleWordButtonFill
import com.music.bitchord.ui.components.menuRowTone
import com.music.bitchord.ui.components.whiteReads
import com.music.bitchord.ui.player.MIN_INK_CONTRAST
import com.music.bitchord.ui.player.inkContrast
import com.music.bitchord.ui.player.lightInkFill
import com.music.bitchord.ui.player.tonalInk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Google theme's words are light on every fill it paints in a page's or a song's colour. */
class GoogleInkTest {

    /** The gold of the playlist page whose menu came up in black words. */
    private val gold = Color(150, 112, 48)
    private val accent = Color(0xFF2E4A7A)

    /** Colours across the whole cube, and each as a detail page tones it. */
    private val colours: List<Color> = buildList {
        for (r in 0..255 step 15) for (g in 0..255 step 15) for (b in 0..255 step 15) {
            add(Color(r, g, b))
            add(whiteReads(Color(r, g, b)))
        }
    }

    private fun assertLightWordsRead(what: String, fill: Color) {
        val ink = tonalInk(fill)
        assertTrue("dark ink on $what", ink.luminance() > fill.luminance())
        assertTrue("faint ink on $what", inkContrast(ink, fill) >= MIN_INK_CONTRAST)
    }

    @Test
    fun aToneForLightWordsNeverTakesDarkInk() {
        colours.forEach { assertLightWordsRead("$it", lightInkFill(it)) }
    }

    @Test
    fun theGoldPagesMenuHasLightWordsOnItsPanelAndItsRows() {
        val panel = googleMenuFill(gold, accent)
        val label = accentMenuColors(panel).label
        assertTrue(label.luminance() > panel.luminance())
        assertTrue(inkContrast(label, panel) >= MIN_INK_CONTRAST)
        assertTrue(inkContrast(label, menuRowTone(panel)) >= MIN_INK_CONTRAST)
    }

    @Test
    fun everyGoogleMenuPanelAndWordButtonHasLightWords() {
        colours.forEach {
            assertLightWordsRead("menu of $it", googleMenuFill(it, accent))
            assertLightWordsRead("button of $it", googleWordButtonFill(it))
        }
    }

    @Test
    fun aColourAlreadyDeepEnoughIsLeftAsItIs() {
        val deep = Color(0xFF7A2E3B)
        assertEquals(deep, lightInkFill(deep))
    }
}
