package com.music.bitchord

import com.music.bitchord.data.RetiredMonochrome
import com.music.bitchord.data.spotify.SpotifyLikesIn
import com.music.bitchord.data.stats.Backup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is left of the Monochrome account after the feature was removed. */
class RetiredMonochromeTest {

    @Test
    fun `the Spotify likes switch and what it had seen are carried over`() {
        val moved = RetiredMonochrome.carriedOver(
            mapOf(
                "spotify_likes_in" to false,
                "spotify_seen_ids" to setOf("a", "b"),
                "spotify_baseline_done" to true,
                "signed_in" to true,
                "email" to "someone@example.com",
                "like_sync" to true,
            ),
        )

        assertEquals(
            mapOf(
                SpotifyLikesIn.KEY_ENABLED to false,
                SpotifyLikesIn.KEY_SEEN to setOf("a", "b"),
                SpotifyLikesIn.KEY_BASELINE to true,
            ),
            moved,
        )
    }

    @Test
    fun `a state file with no Spotify keys carries nothing over`() {
        assertTrue(RetiredMonochrome.carriedOver(mapOf("signed_in" to true)).isEmpty())
    }

    @Test
    fun `a song Spotify lists under a longer name has the same echo key`() {
        assertEquals(
            SpotifyLikesIn.echoKey("Instant Crush", "Daft Punk"),
            SpotifyLikesIn.echoKey("Instant Crush (feat. Julian Casablancas)", "Daft Punk, Julian Casablancas"),
        )
    }

    @Test
    fun `a backup with keys this build does not know still reads`() {
        val file = Backup.parse(
            """
            {
              "app": "bitchord",
              "version": 1,
              "monochrome": {"token": "x"},
              "settings": {"monochrome_like_sync": {"type": "boolean", "value": "true", "extra": 1}},
              "songData": {"bitchord_monochrome_state": {}}
            }
            """.trimIndent(),
        )

        assertEquals(setOf("monochrome_like_sync"), file.settings.keys)
        assertEquals(setOf("bitchord_monochrome_state"), file.songData.keys)
    }
}
