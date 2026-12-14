package com.music.bitchord.ui

import com.music.bitchord.data.ArtistPictures
import com.music.bitchord.ui.screens.dockedNameTop
import com.music.bitchord.ui.screens.pastDockStart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Settings page's name docking in the bar, and what an artist row shows. */
class SettingsDockAndArtistPictureTest {
    @Test
    fun aScrollPastTheStartSendsTheNameToTheBarHoweverShortThePage() {
        assertFalse(pastDockStart(scroll = 0f, startScroll = 50f))
        assertFalse(pastDockStart(scroll = 50f, startScroll = 50f))
        // A page with a single pixel more to give: the name still goes all the way.
        assertTrue(pastDockStart(scroll = 51f, startScroll = 50f))
        // A page that has not said where its name is: at rest.
        assertFalse(pastDockStart(scroll = 900f, startScroll = Float.MAX_VALUE))
    }

    @Test
    fun theNameEndsInTheBarAndNeverGoesAboveIt() {
        assertEquals(400f, dockedNameTop(natural = 400f, docked = 100f, progress = 0f), 0f)
        assertEquals(250f, dockedNameTop(natural = 400f, docked = 100f, progress = 0.5f), 0f)
        assertEquals(100f, dockedNameTop(natural = 400f, docked = 100f, progress = 1f), 0f)
        // Scrolled on past the bar while still on its way, or gone from the page altogether.
        assertEquals(100f, dockedNameTop(natural = -900f, docked = 100f, progress = 0.5f), 0f)
        assertEquals(100f, dockedNameTop(natural = -Float.MAX_VALUE, docked = 100f, progress = 1f), 0f)
    }

    @Test
    fun anArtistRowShowsTheArtistsOwnPictureElseOneOfTheirCovers() {
        assertEquals("artist.jpg", ArtistPictures.shown("artist.jpg", "cover.jpg"))
        // None on YouTube Music for that name, or not asked yet: the cover.
        assertEquals("cover.jpg", ArtistPictures.shown("", "cover.jpg"))
        assertEquals("cover.jpg", ArtistPictures.shown(null, "cover.jpg"))
    }
}
