package com.music.bitchord.ui.player

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the player's one button does for a podcast episode. */
class EpisodeButtonTest {
    private fun comments(episode: Boolean = true, open: Boolean = false, captions: Boolean = false) =
        episodeButtonOpensComments(episode, lyricsOpen = open, captions = captions)

    @Test
    fun `captions take the button, and comments have it without them`() {
        assertEquals(true, comments())
        assertEquals(false, comments(captions = true))
    }

    @Test
    fun `with the captions up it closes them, and a song never has it`() {
        assertEquals(false, comments(open = true, captions = true))
        assertEquals(false, comments(episode = false))
    }

    @Test
    fun `the comments bubble fits beside the capsule, which stays in the middle`() {
        // The row's own inset where there is room for the bubble, and less where there is not.
        assertEquals(20.dp, actionRowInsetWithComments(420.dp, 20.dp))
        assertEquals(13.dp, actionRowInsetWithComments(360.dp, 19.5.dp))
        assertEquals(null, actionRowInsetWithComments(320.dp, 9.5.dp))
    }
}
