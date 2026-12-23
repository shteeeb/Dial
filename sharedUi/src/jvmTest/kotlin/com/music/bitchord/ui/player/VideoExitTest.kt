package com.music.bitchord.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the exit button of the full-screen video goes. */
class VideoExitTest {
    @Test
    fun `a phone turns upright, as it always did`() {
        assertEquals(VideoExit.TURN, videoExit(screenTurns = true, grown = false))
    }

    @Test
    fun `a screen that does not turn is left for the pane, or else for the sideways layout`() {
        assertEquals(VideoExit.PANE, videoExit(screenTurns = false, grown = true))
        assertEquals(VideoExit.LAYOUT, videoExit(screenTurns = false, grown = false))
    }
}
