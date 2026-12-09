package com.music.bitchord

import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.ui.screens.musicPlaylists
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistPageItemsTest {
    private fun card(id: String) = ShelfItem(id, "", null, null, id)

    private fun ids(shelves: List<HomeShelf>) = musicPlaylists(shelves).map { it.browseId }

    @Test
    fun `the podcast lists of YouTube Music are left out`() {
        val shelves = listOf(
            HomeShelf("Playlists", listOf(card("VLLM"), card("VLRDPN"), card("VLSE"), card("VLPLmusic"))),
        )
        assertEquals(listOf("VLLM", "VLPLmusic"), ids(shelves))
    }

    @Test
    fun `a show is left out, as a show or as its playlist`() {
        val shelves = listOf(
            HomeShelf("Playlists", listOf(card("MPSPPLone"), card("VLPLtwo"), card("VLPLmusic"))),
            HomeShelf("Podcasts", listOf(card("MPSPPLtwo"))),
        )
        assertEquals(listOf("VLPLmusic"), ids(shelves))
    }

    @Test
    fun `no playlists shelf gives nothing`() {
        assertEquals(emptyList<String>(), ids(listOf(HomeShelf("Albums", listOf(card("MPREb_a"))))))
    }
}
