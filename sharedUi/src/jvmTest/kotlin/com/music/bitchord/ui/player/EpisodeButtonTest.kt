package com.music.bitchord.ui.player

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
}
