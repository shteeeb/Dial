package com.music.bitchord

import com.music.bitchord.data.spotify.SpotifyPlaylist
import com.music.bitchord.data.spotify.decodeSpotifyPins
import com.music.bitchord.data.spotify.encodeSpotifyPins
import com.music.bitchord.ui.screens.pinnedSpotifyCards
import com.music.bitchord.ui.screens.toShelfItem
import com.music.bitchord.ui.screens.toSpotifyPlaylist
import com.music.bitchord.data.model.ShelfItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpotifyPinsTest {
    private val mix = SpotifyPlaylist("a", "Road \"mix\", part 2 ✓", "Me", "https://x/a.png")
    private val bare = SpotifyPlaylist("b", "Bare", null, null)

    @Test
    fun `the saved pins come back as they were written`() {
        assertEquals(listOf(mix, bare), decodeSpotifyPins(encodeSpotifyPins(listOf(mix, bare))))
    }

    @Test
    fun `missing or damaged text gives no pins`() {
        assertEquals(emptyList<SpotifyPlaylist>(), decodeSpotifyPins(null))
        assertEquals(emptyList<SpotifyPlaylist>(), decodeSpotifyPins("[{\"id\":"))
        assertEquals(emptyList<SpotifyPlaylist>(), decodeSpotifyPins("{}"))
        assertEquals(emptyList<SpotifyPlaylist>(), decodeSpotifyPins("[{\"n\":\"no id\"}, 3]"))
    }

    @Test
    fun `the pinned cards come in pin order, without the other playlists`() {
        val cards = pinnedSpotifyCards(
            pinned = listOf("spotify:playlist:b", "VLPLyoutube", "spotify:playlist:a"),
            saved = listOf(mix, bare),
            latest = emptyList(),
            spotify = "Spotify",
        )
        assertEquals(listOf(bare.toShelfItem("Spotify"), mix.toShelfItem("Spotify")), cards)
    }

    @Test
    fun `a card takes the name Spotify has now, and an unpinned one is gone`() {
        val renamed = mix.copy(name = "New name")
        val cards = pinnedSpotifyCards(listOf("spotify:playlist:a"), listOf(mix, bare), listOf(renamed), "Spotify")
        assertEquals(listOf("New name"), cards.map { it.title })
    }

    @Test
    fun `only a Spotify card is a Spotify playlist`() {
        assertEquals(mix, mix.toShelfItem("Spotify").toSpotifyPlaylist())
        assertNull(ShelfItem("T", "", null, null, "VLPL1").toSpotifyPlaylist())
    }
}
